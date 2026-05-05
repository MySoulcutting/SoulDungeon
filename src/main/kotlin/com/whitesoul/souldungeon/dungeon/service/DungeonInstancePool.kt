package com.whitesoul.souldungeon.dungeon.service

import com.whitesoul.souldungeon.config.SoulDungeonSettings
import com.whitesoul.souldungeon.dungeon.model.DungeonDefinition
import com.whitesoul.souldungeon.dungeon.model.DungeonWorldInstance
import com.whitesoul.souldungeon.util.Message
import org.bukkit.Bukkit
import taboolib.common.platform.function.submit
import taboolib.common.platform.service.PlatformExecutor
import java.util.ArrayDeque
import java.util.Locale
import java.util.UUID

object DungeonInstancePool {

    private val definitions = linkedMapOf<String, DungeonDefinition>()
    private val idleInstances = linkedMapOf<String, ArrayDeque<DungeonWorldInstance>>()
    private val pendingBuilds = ArrayDeque<String>()
    private var buildTask: PlatformExecutor.PlatformTask? = null

    fun reload(definitions: Collection<DungeonDefinition>) {
        val staleInstances = synchronized(this) {
            cancelBuildTaskLocked()
            this.definitions.clear()
            definitions.forEach { definition ->
                this.definitions[keyOf(definition)] = definition
            }
            val stale = drainIdleInstancesLocked()
            if (SoulDungeonSettings.instancePoolEnabled && SoulDungeonSettings.instancePoolAutoPrepareOnReload) {
                definitions.forEach { definition -> enqueueMissingLocked(definition) }
                startBuildTaskLocked(delay = 0L)
            }
            stale
        }
        staleInstances.forEach { instance -> destroyQuietly(instance) }
    }

    fun borrow(definition: DungeonDefinition): DungeonWorldInstance? {
        if (!SoulDungeonSettings.instancePoolEnabled) {
            return null
        }

        val staleInstances = arrayListOf<DungeonWorldInstance>()
        val borrowed = synchronized(this) {
            val queue = idleInstances[keyOf(definition)] ?: return@synchronized null
            var selected: DungeonWorldInstance? = null
            while (queue.isNotEmpty() && selected == null) {
                val instance = queue.removeFirst()
                if (instance.folder.exists() && Bukkit.getWorld(instance.worldName) != null) {
                    selected = instance
                } else {
                    staleInstances += instance
                }
            }
            selected
        }

        staleInstances.forEach { instance -> destroyQuietly(instance) }
        if (borrowed != null) {
            debug("从实例池取出副本 ${definition.id} 的空闲世界：${borrowed.worldName}")
            requestRefill(definition, SoulDungeonSettings.instancePoolRefillDelayTicks)
        } else if (staleInstances.isNotEmpty()) {
            requestRefill(definition, SoulDungeonSettings.instancePoolRefillDelayTicks)
        }
        return borrowed
    }

    fun requestRefill(definition: DungeonDefinition, delay: Long = SoulDungeonSettings.instancePoolRefillDelayTicks) {
        synchronized(this) {
            if (!SoulDungeonSettings.instancePoolEnabled) {
                return
            }
            val key = keyOf(definition)
            val currentDefinition = definitions[key] ?: return
            enqueueMissingLocked(currentDefinition)
            startBuildTaskLocked(delay.coerceAtLeast(0L))
        }
    }

    fun shutdown(asyncDelete: Boolean = true) {
        val staleInstances = synchronized(this) {
            cancelBuildTaskLocked()
            definitions.clear()
            drainIdleInstancesLocked()
        }
        staleInstances.forEach { instance -> destroyQuietly(instance, asyncDelete) }
    }

    private fun enqueueMissingLocked(definition: DungeonDefinition) {
        val key = keyOf(definition)
        val maxIdle = SoulDungeonSettings.instancePoolMaxIdle
        if (maxIdle <= 0) {
            return
        }
        val targetIdle = SoulDungeonSettings.instancePoolMinIdle.coerceAtMost(maxIdle)
        val currentIdle = idleInstances[key]?.size ?: 0
        val pending = pendingBuilds.count { it == key }
        val missing = targetIdle - currentIdle - pending
        val room = maxIdle - currentIdle - pending
        val amount = missing.coerceAtMost(room).coerceAtLeast(0)
        repeat(amount) {
            pendingBuilds.addLast(key)
        }
    }

    private fun startBuildTaskLocked(delay: Long) {
        if (buildTask != null || pendingBuilds.isEmpty()) {
            return
        }
        val interval = SoulDungeonSettings.instancePoolBuildIntervalTicks.coerceAtLeast(1L)
        buildTask = submit(delay = delay, period = interval) {
            val definition = pollNextBuildDefinition()
            if (definition == null) {
                synchronized(this@DungeonInstancePool) {
                    if (buildTask === this) {
                        buildTask = null
                    }
                }
                cancel()
                return@submit
            }
            buildOne(definition)
        }
    }

    private fun pollNextBuildDefinition(): DungeonDefinition? {
        return synchronized(this) {
            while (pendingBuilds.isNotEmpty()) {
                val key = pendingBuilds.removeFirst()
                val definition = definitions[key] ?: continue
                val currentIdle = idleInstances[key]?.size ?: 0
                if (currentIdle < SoulDungeonSettings.instancePoolMaxIdle) {
                    return@synchronized definition
                }
            }
            null
        }
    }

    private fun buildOne(definition: DungeonDefinition) {
        val pooledId = createPooledInstanceId(definition.id)
        val result = DungeonMapService.createInstanceWorld(definition, pooledId)
        result.onSuccess { instance ->
            val shouldKeep = synchronized(this) {
                val key = keyOf(definition)
                val queue = idleInstances.getOrPut(key) { ArrayDeque() }
                val currentDefinition = definitions[key]
                if (SoulDungeonSettings.instancePoolEnabled && currentDefinition != null && queue.size < SoulDungeonSettings.instancePoolMaxIdle) {
                    queue.addLast(instance)
                    true
                } else {
                    false
                }
            }
            if (shouldKeep) {
                debug("已预创建副本 ${definition.id} 的实例世界：${instance.worldName}")
            } else {
                destroyQuietly(instance)
            }
        }.onFailure { throwable ->
            debug("预创建副本 ${definition.id} 的实例世界失败：${throwable.message ?: throwable.javaClass.simpleName}")
        }
    }

    private fun cancelBuildTaskLocked() {
        buildTask?.cancel()
        buildTask = null
        pendingBuilds.clear()
    }

    private fun drainIdleInstancesLocked(): List<DungeonWorldInstance> {
        val stale = idleInstances.values.flatMap { it.toList() }
        idleInstances.clear()
        return stale
    }

    private fun destroyQuietly(instance: DungeonWorldInstance, asyncDelete: Boolean = true) {
        runCatching {
            DungeonMapService.destroyInstanceWorld(instance.worldName, instance.folder, asyncDelete)
        }.onFailure { throwable ->
            debug("销毁实例池世界 ${instance.worldName} 失败：${throwable.message ?: throwable.javaClass.simpleName}")
        }
    }

    private fun debug(message: String) {
        if (SoulDungeonSettings.debug) {
            Bukkit.getConsoleSender().sendMessage(Message.prefixed("&7[Pool] $message"))
        }
    }

    private fun createPooledInstanceId(dungeonId: String): String {
        val suffix = UUID.randomUUID().toString().substring(0, 8)
        return "${dungeonId.lowercase(Locale.ROOT)}-pool-$suffix"
    }

    private fun keyOf(definition: DungeonDefinition): String {
        return definition.id.lowercase(Locale.ROOT)
    }
}
