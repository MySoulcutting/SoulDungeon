package com.whitesoul.souldungeon.dungeon.service

import com.whitesoul.souldungeon.config.SoulDungeonSettings
import com.whitesoul.souldungeon.dungeon.model.DungeonDefinition
import com.whitesoul.souldungeon.dungeon.model.DungeonEndReason
import com.whitesoul.souldungeon.dungeon.model.DungeonInstance
import com.whitesoul.souldungeon.dungeon.model.DungeonLocation
import com.whitesoul.souldungeon.dungeon.model.DungeonOperationResult
import com.whitesoul.souldungeon.dungeon.model.DungeonState
import com.whitesoul.souldungeon.util.Message
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import java.util.Locale
import java.util.UUID

object DungeonRuntime {

    private val instances = linkedMapOf<String, DungeonInstance>()
    private val playerIndex = hashMapOf<UUID, String>()

    val runningInstances: List<DungeonInstance>
        get() = instances.values.toList()

    val trackedPlayers: Int
        get() = playerIndex.size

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
        val instanceId = createInstanceId(definition.id)
        val worldInstance = DungeonInstancePool.borrow(definition)
            ?: DungeonMapService.createInstanceWorld(definition, instanceId).getOrElse { throwable ->
                return DungeonOperationResult.failure(throwable.message ?: "创建副本实例世界失败。")
            }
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
            returnLocations = linkedMapOf(player.uniqueId to DungeonLocation.fromBukkit(player.location)),
            worldName = worldInstance.worldName,
            worldFolder = worldInstance.folder,
        )
        instances[instance.id] = instance
        playerIndex[player.uniqueId] = instance.id

        player.teleport(spawn)
        Message.send(player, "&a已进入副本 &f${definition.displayName} &7(实例：${instance.id}，世界：${worldInstance.worldName})")
        return DungeonOperationResult.success("副本启动成功。", instance)
    }

    @Synchronized
    fun leave(player: Player, reason: DungeonEndReason = DungeonEndReason.LEAVE): DungeonOperationResult {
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
        endInstance(instance, DungeonEndReason.COMPLETE, reward = true)
        return DungeonOperationResult.success("副本已通关。", instance)
    }

    @Synchronized
    fun fail(player: Player): DungeonOperationResult {
        val instance = getInstance(player) ?: return DungeonOperationResult.failure("你当前不在副本中。")
        endInstance(instance, DungeonEndReason.FAILURE, reward = false)
        return DungeonOperationResult.success("副本已判定失败。", instance)
    }

    @Synchronized
    fun stop(instanceId: String): DungeonOperationResult {
        val instance = getInstance(instanceId) ?: return DungeonOperationResult.failure("找不到运行实例：$instanceId")
        endInstance(instance, DungeonEndReason.ADMIN_STOP, reward = false)
        return DungeonOperationResult.success("实例 ${instance.id} 已停止。", instance)
    }

    @Synchronized
    fun shutdownAll() {
        instances.values.toList().forEach { instance ->
            endInstance(instance, DungeonEndReason.PLUGIN_DISABLE, reward = false)
        }
        DungeonInstancePool.shutdown(asyncDelete = false)
    }

    private fun endInstance(instance: DungeonInstance, reason: DungeonEndReason, reward: Boolean) {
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
                if (reward) {
                    executeRewards(instance, player)
                }
                Message.send(player, "&7副本 &f${instance.definition.displayName} &7已结束，原因：&f${reason.displayName}&7。")
                teleportToExit(player, instance)
                player.gameMode = SoulDungeonSettings.defaultGameMode
            }
        }
        closeInstance(instance, reason)
    }

    private fun closeInstance(instance: DungeonInstance, reason: DungeonEndReason) {
        instance.state = DungeonState.CLOSED
        instance.players.forEach { playerIndex -= it }
        instance.players.clear()
        instance.returnLocations.clear()
        instances -= instance.id
        DungeonMapService.destroyInstanceWorld(instance.worldName, instance.worldFolder, asyncDelete = reason != DungeonEndReason.PLUGIN_DISABLE)
        if (reason != DungeonEndReason.PLUGIN_DISABLE) {
            DungeonInstancePool.requestRefill(instance.definition, SoulDungeonSettings.instancePoolRefillDelayTicks)
        }
        if (SoulDungeonSettings.debug) {
            Bukkit.getConsoleSender().sendMessage(Message.prefixed("&7实例 ${instance.id} 已关闭，原因：${reason.displayName}"))
        }
    }

    private fun executeRewards(instance: DungeonInstance, player: Player) {
        instance.definition.rewardCommands.forEach { rawCommand ->
            val command = applyPlaceholders(rawCommand, instance, player)
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), Message.color(command))
        }
    }

    private fun applyPlaceholders(raw: String, instance: DungeonInstance, player: Player): String {
        return raw
            .replace("<player>", player.name)
            .replace("<player:name>", player.name)
            .replace("<player:uuid>", player.uniqueId.toString())
            .replace("<dungeon>", instance.definition.id)
            .replace("<dungeon:name>", instance.definition.displayName)
            .replace("<instance>", instance.id)
            .replace("<time>", instance.elapsedSeconds().toString())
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
}
