package com.whitesoul.souldungeon.dungeon.service

import com.whitesoul.souldungeon.config.SoulDungeonSettings
import com.whitesoul.souldungeon.dungeon.model.DungeonDefinition
import com.whitesoul.souldungeon.dungeon.model.DungeonEndReason
import com.whitesoul.souldungeon.dungeon.model.DungeonInstance
import com.whitesoul.souldungeon.dungeon.model.DungeonLocation
import com.whitesoul.souldungeon.dungeon.model.DungeonOperationResult
import com.whitesoul.souldungeon.dungeon.model.DungeonState
import com.whitesoul.souldungeon.dungeon.model.DungeonWorldInstance
import com.whitesoul.souldungeon.util.Message
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import java.util.Locale
import java.util.UUID

object DungeonRuntime {

    private val instances = linkedMapOf<String, DungeonInstance>()
    private val playerIndex = hashMapOf<UUID, String>()
    private val pendingStarts = hashMapOf<UUID, PendingDungeonStart>()

    val runningInstances: List<DungeonInstance>
        get() = instances.values.toList()

    val trackedPlayers: Int
        get() = playerIndex.size + pendingStarts.size

    fun getInstance(id: String): DungeonInstance? {
        return instances[id] ?: instances.values.firstOrNull { it.id.equals(id, ignoreCase = true) }
    }

    fun getInstance(player: Player): DungeonInstance? {
        val instanceId = playerIndex[player.uniqueId] ?: return null
        return instances[instanceId]
    }

    @Synchronized
    fun start(player: Player, definition: DungeonDefinition): DungeonOperationResult {
        if (player.uniqueId in playerIndex) {
            return DungeonOperationResult.failure("你已经在副本中，请先使用 /sd leave 离开。")
        }
        if (player.uniqueId in pendingStarts) {
            return DungeonOperationResult.failure("你的副本实例世界正在准备中，请稍候。")
        }

        val instanceId = createInstanceId(definition.id)
        val returnLocation = DungeonLocation.fromBukkit(player.location)
        val pooledWorld = DungeonInstancePool.borrow(definition)
        if (pooledWorld != null) {
            return enterInstance(player, definition, instanceId, pooledWorld, returnLocation)
        }

        val pending = PendingDungeonStart(
            playerId = player.uniqueId,
            instanceId = instanceId,
            definition = definition,
            returnLocation = returnLocation,
        )
        pendingStarts[player.uniqueId] = pending
        Message.send(player, "&e正在准备副本实例世界，完成后将自动传送进入。")
        DungeonMapService.createInstanceWorldAsync(definition, instanceId).thenAccept { result ->
            handlePreparedStart(pending, result)
        }
        return DungeonOperationResult.success("正在准备副本实例世界。")
    }

    @Synchronized
    fun leave(player: Player, reason: DungeonEndReason = DungeonEndReason.LEAVE): DungeonOperationResult {
        val pending = pendingStarts.remove(player.uniqueId)
        if (pending != null) {
            Message.send(player, "&7已取消副本 &f${pending.definition.displayName} &7的实例准备。")
            return DungeonOperationResult.success("已取消副本准备。")
        }

        val instance = getInstance(player) ?: return DungeonOperationResult.failure("你当前不在副本中。")
        instance.players -= player.uniqueId
        playerIndex -= player.uniqueId
        teleportToExit(player, instance)
        Message.send(player, "&7你已离开副本 &f${instance.definition.displayName}&7。")
        if (instance.players.isEmpty()) {
            closeInstance(instance, reason)
        }
        return DungeonOperationResult.success("已离开副本。", instance)
    }

    @Synchronized
    fun handleQuit(player: Player) {
        if (pendingStarts.remove(player.uniqueId) != null) {
            return
        }
        val instance = getInstance(player) ?: return
        instance.players -= player.uniqueId
        playerIndex -= player.uniqueId
        if (instance.players.isEmpty()) {
            closeInstance(instance, DungeonEndReason.PLAYER_QUIT)
        }
    }

    @Synchronized
    fun complete(player: Player): DungeonOperationResult {
        val instance = getInstance(player) ?: return DungeonOperationResult.failure("你当前不在副本中。")
        endInstance(instance, DungeonEndReason.COMPLETE)
        return DungeonOperationResult.success("副本已通关。", instance)
    }

    @Synchronized
    fun fail(player: Player): DungeonOperationResult {
        val instance = getInstance(player) ?: return DungeonOperationResult.failure("你当前不在副本中。")
        endInstance(instance, DungeonEndReason.FAILURE)
        return DungeonOperationResult.success("副本已判定失败。", instance)
    }

    @Synchronized
    fun stop(instanceId: String): DungeonOperationResult {
        val instance = getInstance(instanceId) ?: return DungeonOperationResult.failure("找不到运行实例：$instanceId")
        endInstance(instance, DungeonEndReason.ADMIN_STOP)
        return DungeonOperationResult.success("实例 ${instance.id} 已停止。", instance)
    }

    @Synchronized
    fun end(instance: DungeonInstance, reason: DungeonEndReason): DungeonOperationResult {
        if (instances[instance.id] !== instance) {
            return DungeonOperationResult.failure("实例 ${instance.id} 已不在运行列表中。")
        }
        if (instance.state != DungeonState.RUNNING) {
            return DungeonOperationResult.failure("实例 ${instance.id} 当前状态不可结束：${instance.state.name}")
        }
        endInstance(instance, reason)
        return DungeonOperationResult.success("实例 ${instance.id} 已结束。", instance)
    }

    @Synchronized
    fun shutdownAll() {
        pendingStarts.clear()
        instances.values.toList().forEach { instance ->
            endInstance(instance, DungeonEndReason.PLUGIN_DISABLE)
        }
        DungeonInstancePool.shutdown(asyncDelete = false)
    }

    private fun handlePreparedStart(pending: PendingDungeonStart, result: Result<DungeonWorldInstance>) {
        val player = Bukkit.getPlayer(pending.playerId)
        val worldInstance = result.getOrElse { throwable ->
            val shouldNotify = synchronized(this) {
                val current = pendingStarts[pending.playerId]
                if (current?.instanceId == pending.instanceId) {
                    pendingStarts.remove(pending.playerId)
                    true
                } else {
                    false
                }
            }
            if (shouldNotify && player != null && player.isOnline) {
                Message.send(player, "&c副本实例世界准备失败：${throwable.message ?: throwable.javaClass.simpleName}")
            }
            return
        }

        val canEnter = synchronized(this) {
            val current = pendingStarts[pending.playerId]
            if (current?.instanceId == pending.instanceId && player != null && player.isOnline && pending.playerId !in playerIndex) {
                pendingStarts.remove(pending.playerId)
                true
            } else {
                pendingStarts.remove(pending.playerId)
                false
            }
        }

        if (!canEnter || player == null || !player.isOnline) {
            recycleOrDestroy(pending.definition, worldInstance)
            return
        }

        val enterResult = synchronized(this) {
            if (pending.playerId in playerIndex) {
                DungeonOperationResult.failure("你已经在副本中，请先使用 /sd leave 离开。")
            } else {
                enterInstance(player, pending.definition, pending.instanceId, worldInstance, pending.returnLocation)
            }
        }
        if (!enterResult.success) {
            Message.send(player, "&c${enterResult.message}")
        }
    }

    private fun enterInstance(
        player: Player,
        definition: DungeonDefinition,
        instanceId: String,
        worldInstance: DungeonWorldInstance,
        returnLocation: DungeonLocation,
    ): DungeonOperationResult {
        val spawnLocation = definition.spawn.withWorld(worldInstance.worldName)
        val spawn = spawnLocation.toBukkitLocation()
            ?: run {
                DungeonMapService.destroyInstanceWorld(worldInstance.worldName, worldInstance.folder)
                return DungeonOperationResult.failure("副本 ${definition.id} 的出生点世界 ${spawnLocation.world} 未加载。")
            }
        val instance = DungeonInstance(
            id = instanceId,
            definition = definition,
            players = linkedSetOf(player.uniqueId),
            returnLocations = linkedMapOf(player.uniqueId to returnLocation),
            worldName = worldInstance.worldName,
            worldFolder = worldInstance.folder,
        )
        instances[instance.id] = instance
        playerIndex[player.uniqueId] = instance.id

        player.teleport(spawn)
        Message.send(player, "&a已进入副本 &f${definition.displayName} &7(实例：${instance.id}，世界：${worldInstance.worldName})")
        DungeonMonsterService.startAutoGroups(instance)
        return DungeonOperationResult.success("副本启动成功。", instance)
    }

    private fun endInstance(instance: DungeonInstance, reason: DungeonEndReason) {
        instance.state = when (reason) {
            DungeonEndReason.COMPLETE -> DungeonState.COMPLETED
            DungeonEndReason.FAILURE -> DungeonState.FAILED
            else -> DungeonState.CLEANING
        }
        val players = instance.players.toList()
        players.forEach { uuid ->
            val player = Bukkit.getPlayer(uuid)
            playerIndex -= uuid
            if (player != null) {
                Message.send(player, "&7副本 &f${instance.definition.displayName} &7已结束，原因：&f${reason.displayName}&7。")
                teleportToExit(player, instance)
                player.gameMode = SoulDungeonSettings.defaultGameMode
            }
        }
        closeInstance(instance, reason)
    }

    private fun closeInstance(instance: DungeonInstance, reason: DungeonEndReason) {
        DungeonMonsterService.cleanup(instance)
        instance.state = DungeonState.CLOSED
        instance.players.forEach { playerIndex -= it }
        instance.players.clear()
        instance.returnLocations.clear()
        instances -= instance.id

        val worldInstance = instance.toWorldInstance()
        val returned = reason != DungeonEndReason.PLUGIN_DISABLE && worldInstance != null && DungeonInstancePool.release(instance.definition, worldInstance)
        if (!returned) {
            DungeonMapService.destroyInstanceWorld(instance.worldName, instance.worldFolder, asyncDelete = reason != DungeonEndReason.PLUGIN_DISABLE)
        }
        if (reason != DungeonEndReason.PLUGIN_DISABLE && !returned) {
            DungeonInstancePool.requestRefill(instance.definition, SoulDungeonSettings.instancePoolRefillDelayTicks)
        }
        if (SoulDungeonSettings.debug) {
            val action = if (returned) "已归还实例池" else "已卸载删除"
            Bukkit.getConsoleSender().sendMessage(Message.prefixed("&7实例 ${instance.id} 已关闭，原因：${reason.displayName}，$action"))
        }
    }

    private fun recycleOrDestroy(definition: DungeonDefinition, worldInstance: DungeonWorldInstance) {
        if (!DungeonInstancePool.release(definition, worldInstance)) {
            DungeonMapService.destroyInstanceWorld(worldInstance.worldName, worldInstance.folder)
            DungeonInstancePool.requestRefill(definition, SoulDungeonSettings.instancePoolRefillDelayTicks)
        }
    }

    private fun DungeonInstance.toWorldInstance(): DungeonWorldInstance? {
        val name = worldName ?: return null
        val folder = worldFolder ?: return null
        return DungeonWorldInstance(name, folder)
    }

    private fun teleportToExit(player: Player, instance: DungeonInstance) {
        val target = instance.definition.leaveLocation?.toBukkitLocation()
            ?: instance.returnLocations[player.uniqueId]?.toBukkitLocation()
        if (target != null) {
            player.teleport(target)
        } else {
            Message.send(player, "&c无法找到可用返回点，请联系管理员。")
        }
    }

    private fun createInstanceId(dungeonId: String): String {
        val suffix = UUID.randomUUID().toString().substring(0, 8)
        return "${dungeonId.lowercase(Locale.ROOT)}-$suffix"
    }

    private data class PendingDungeonStart(
        val playerId: UUID,
        val instanceId: String,
        val definition: DungeonDefinition,
        val returnLocation: DungeonLocation,
    )
}
