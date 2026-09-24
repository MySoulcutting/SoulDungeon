package com.whitesoul.souldungeon.dungeon.service

import com.whitesoul.souldungeon.config.SoulDungeonSettings
import com.whitesoul.souldungeon.dungeon.model.DungeonDefinition
import com.whitesoul.souldungeon.dungeon.model.DungeonMapMode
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
    private val definitionVersions = hashMapOf<String, Int>()
    private val idleInstances = linkedMapOf<String, ArrayDeque<DungeonWorldInstance>>()
    private val pendingBuilds = ArrayDeque<String>()
    private val buildRetries = hashMapOf<String, Int>()
    private var buildTask: PlatformExecutor.PlatformTask? = null
    private var currentBuildKey: String? = null
    private var currentBuildGeneration: Int? = null
    private var currentBuildVersion: Int? = null
    private var generation = 0

    fun reload(definitions: Collection<DungeonDefinition>) {
        val staleInstances = synchronized(this) {
            generation++
            cancelBuildTaskLocked()
            this.definitions.clear()
            definitionVersions.clear()
            buildRetries.clear()
            definitions.filter { it.mapMode == DungeonMapMode.INSTANCE }.forEach { definition ->
                val key = keyOf(definition)
                this.definitions[key] = definition
                definitionVersions[key] = 0
            }
            val stale = drainIdleInstancesLocked()
            if (SoulDungeonSettings.instancePoolEnabled && SoulDungeonSettings.INSTANCE_POOL_AUTO_PREPARE_ON_RELOAD) {
                this.definitions.values.forEach { definition -> enqueueMissingLocked(definition) }
                startBuildTaskLocked(delay = 0L)
            }
            stale
        }
        staleInstances.forEach { instance -> destroyQuietly(instance) }
    }

    /** 只使一个副本的预制实例失效，在线编辑保存时不重建其他副本的实例池。 */
    fun reloadDefinition(definition: DungeonDefinition) {
        val staleInstances = synchronized(this) {
            val key = keyOf(definition)
            pendingBuilds.removeAll { it == key }
            buildRetries.remove(key)
            definitionVersions[key] = (definitionVersions[key] ?: 0) + 1
            if (definition.mapMode == DungeonMapMode.INSTANCE) {
                definitions[key] = definition
            } else {
                definitions.remove(key)
            }
            val stale = idleInstances.remove(key)?.toList().orEmpty()
            if (SoulDungeonSettings.instancePoolEnabled && definition.mapMode == DungeonMapMode.INSTANCE) {
                enqueueMissingLocked(definition)
                startBuildTaskLocked(delay = 0L)
            }
            stale
        }
        staleInstances.forEach { instance -> destroyQuietly(instance) }
    }

    fun borrow(definition: DungeonDefinition): DungeonWorldInstance? {
        if (!SoulDungeonSettings.instancePoolEnabled || definition.mapMode != DungeonMapMode.INSTANCE) {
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
            requestRefill(definition, SoulDungeonSettings.INSTANCE_POOL_REFILL_DELAY_TICKS)
        } else if (staleInstances.isNotEmpty()) {
            requestRefill(definition, SoulDungeonSettings.INSTANCE_POOL_REFILL_DELAY_TICKS)
        }
        return borrowed
    }

    /**
     * 仅回收从未被玩家进入的预制世界。运行过的世界可能已修改方块、容器和实体，必须销毁重建。
     */
    fun releasePristine(definition: DungeonDefinition, instance: DungeonWorldInstance): Boolean {
        if (!SoulDungeonSettings.instancePoolEnabled || !SoulDungeonSettings.INSTANCE_POOL_REUSE_CLOSED_WORLDS) {
            return false
        }
        if (!isEligibleForReturn(definition)) {
            return false
        }
        if (!instance.folder.exists() || Bukkit.getWorld(instance.worldName) == null) {
            return false
        }

        val shouldKeep = synchronized(this) {
            val key = keyOf(definition)
            val currentDefinition = definitions[key]
            val queue = idleInstances.getOrPut(key) { ArrayDeque() }
            if (SoulDungeonSettings.instancePoolEnabled && SoulDungeonSettings.INSTANCE_POOL_REUSE_CLOSED_WORLDS && currentDefinition != null && queue.size < SoulDungeonSettings.instancePoolMaxIdle) {
                queue.addLast(instance)
                true
            } else {
                false
            }
        }
        if (shouldKeep) {
            debug("副本 ${definition.id} 的未使用实例世界已归还实例池：${instance.worldName}")
        }
        return shouldKeep
    }

    fun requestRefill(definition: DungeonDefinition, delay: Long = SoulDungeonSettings.INSTANCE_POOL_REFILL_DELAY_TICKS) {
        synchronized(this) {
            if (!SoulDungeonSettings.instancePoolEnabled || definition.mapMode != DungeonMapMode.INSTANCE) {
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
            generation++
            cancelBuildTaskLocked()
            definitions.clear()
            definitionVersions.clear()
            buildRetries.clear()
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
        val pending = pendingBuilds.count { it == key } +
            if (currentBuildKey == key && currentBuildGeneration == generation) 1 else 0
        val missing = targetIdle - currentIdle - pending
        val room = maxIdle - currentIdle - pending
        val amount = missing.coerceAtMost(room).coerceAtLeast(0)
        repeat(amount) {
            pendingBuilds.addLast(key)
        }
    }

    private fun startBuildTaskLocked(delay: Long) {
        if (buildTask != null || (pendingBuilds.isEmpty() && currentBuildKey == null)) {
            return
        }
        val interval = SoulDungeonSettings.INSTANCE_POOL_BUILD_INTERVAL_TICKS.coerceAtLeast(1L)
        buildTask = submit(delay = delay, period = interval) {
            if (isBuildInProgress()) {
                return@submit
            }
            val buildRequest = pollNextBuildDefinition()
            if (buildRequest == null) {
                synchronized(this@DungeonInstancePool) {
                    if (buildTask === this) {
                        buildTask = null
                    }
                }
                cancel()
                return@submit
            }
            buildOne(buildRequest.definition, buildRequest.generation, buildRequest.definitionVersion)
        }
    }

    private fun isBuildInProgress(): Boolean {
        return synchronized(this) { currentBuildKey != null }
    }

    private fun pollNextBuildDefinition(): BuildRequest? {
        return synchronized(this) {
            while (pendingBuilds.isNotEmpty()) {
                val key = pendingBuilds.removeFirst()
                val definition = definitions[key] ?: continue
                val currentIdle = idleInstances[key]?.size ?: 0
                if (currentIdle < SoulDungeonSettings.instancePoolMaxIdle) {
                    currentBuildKey = key
                    currentBuildGeneration = generation
                    currentBuildVersion = definitionVersions[key] ?: 0
                    return@synchronized BuildRequest(definition, generation, currentBuildVersion ?: 0)
                }
            }
            null
        }
    }

    private fun buildOne(definition: DungeonDefinition, buildGeneration: Int, buildVersion: Int) {
        val pooledId = createPooledInstanceId(definition.id)
        DungeonMapService.createInstanceWorldAsync(definition, pooledId).thenAccept { result ->
            synchronized(this) {
                if (currentBuildKey == keyOf(definition) && currentBuildGeneration == buildGeneration) {
                    currentBuildKey = null
                    currentBuildGeneration = null
                    currentBuildVersion = null
                }
            }
            result.onSuccess { instance ->
                val shouldKeep = synchronized(this) {
                    val key = keyOf(definition)
                    val queue = idleInstances.getOrPut(key) { ArrayDeque() }
                    val currentDefinition = definitions[key]
                    if (generation == buildGeneration && definitionVersions[key] == buildVersion && SoulDungeonSettings.instancePoolEnabled && currentDefinition != null && queue.size < SoulDungeonSettings.instancePoolMaxIdle) {
                        queue.addLast(instance)
                        buildRetries.remove(key)
                        true
                    } else {
                        false
                    }
                }
                if (shouldKeep) {
                    debug("已异步预创建副本 ${definition.id} 的实例世界：${instance.worldName}（copy=${instance.createStats.copyMillis.formatMs()} load=${instance.createStats.loadMillis.formatMs()} preload=${instance.createStats.preloadMillis.formatMs()}）")
                } else {
                    destroyQuietly(instance)
                }
            }.onFailure { throwable ->
                val error = throwable.message ?: throwable.javaClass.simpleName
                val retry = synchronized(this) {
                    val key = keyOf(definition)
                    if (generation != buildGeneration || definitionVersions[key] != buildVersion || definitions[key] == null) {
                        false
                    } else {
                        val attempts = (buildRetries[key] ?: 0) + 1
                        buildRetries[key] = attempts
                        if (attempts <= MAX_BUILD_RETRIES) {
                            pendingBuilds.addLast(key)
                            true
                        } else {
                            false
                        }
                    }
                }
                Bukkit.getLogger().warning(
                    "[SoulDungeon] 预创建副本 ${definition.id} 的实例世界失败：$error" +
                        if (retry) "，将自动重试。" else "，已达到最大重试次数。",
                )
            }
        }
    }

    private fun isEligibleForReturn(definition: DungeonDefinition): Boolean {
        return synchronized(this) {
            val key = keyOf(definition)
            val queue = idleInstances[key]
                SoulDungeonSettings.instancePoolEnabled &&
                SoulDungeonSettings.INSTANCE_POOL_REUSE_CLOSED_WORLDS &&
                definition.mapMode == DungeonMapMode.INSTANCE &&
                definitions[key] != null &&
                (queue?.size ?: 0) < SoulDungeonSettings.instancePoolMaxIdle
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

    private fun Double.formatMs(): String {
        return "%.2fms".format(this)
    }

    private data class BuildRequest(
        val definition: DungeonDefinition,
        val generation: Int,
        val definitionVersion: Int,
    )

    private const val MAX_BUILD_RETRIES = 3
}
