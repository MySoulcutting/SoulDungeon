package com.whitesoul.souldungeon.dungeon.service

import com.whitesoul.souldungeon.config.SoulDungeonSettings
import com.whitesoul.souldungeon.dungeon.model.DungeonDefinition
import com.whitesoul.souldungeon.dungeon.model.DungeonEndReason
import com.whitesoul.souldungeon.dungeon.model.DungeonInstance
import com.whitesoul.souldungeon.dungeon.model.DungeonLocation
import com.whitesoul.souldungeon.dungeon.model.DungeonMapMode
import com.whitesoul.souldungeon.dungeon.model.DungeonOperationResult
import com.whitesoul.souldungeon.dungeon.model.DungeonState
import com.whitesoul.souldungeon.dungeon.model.DungeonWorldInstance
import com.whitesoul.souldungeon.dungeon.script.DungeonScriptService
import com.whitesoul.souldungeon.util.Message
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import taboolib.common.platform.function.submit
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

    /**
     * 查找正在追踪指定实体的实例（怪物死亡热路径，避免复制整个实例列表）。
     */
    @Synchronized
    fun findInstanceTracking(entityId: UUID): DungeonInstance? {
        return instances.values.firstOrNull { entityId in it.trackedMobs }
    }

    /**
     * 玩家当前所在队伍人数。队伍系统上线前固定视为单人队伍。
     */
    fun teamSize(player: Player): Int {
        return DungeonTeamService.teamOf(player)?.members?.size ?: 1
    }

    fun isBusy(uuid: UUID): Boolean {
        return synchronized(this) { uuid in playerIndex || uuid in pendingStarts }
    }

    @Synchronized
    fun start(
        player: Player,
        definition: DungeonDefinition,
        args: List<String> = emptyList(),
        includeTeam: Boolean = true,
    ): DungeonOperationResult {
        // 组队进入：玩家在队伍中时，全部在线成员一起进入。
        val team = DungeonTeamService.teamOf(player).takeIf { includeTeam }
        if (team != null && team.leader != player.uniqueId) {
            return DungeonOperationResult.failure("只有队长可以开始副本。")
        }
        val members = if (includeTeam) DungeonTeamService.onlineMembers(player) else emptyList()
        val entering = if (members.size > 1) members else listOf(player)

        entering.forEach { member ->
            if (member.uniqueId in playerIndex) {
                return DungeonOperationResult.failure("玩家 ${member.name} 已经在副本中，请先使用 /sd leave 离开。")
            }
            if (member.uniqueId in pendingStarts) {
                return DungeonOperationResult.failure("玩家 ${member.name} 的副本实例世界正在准备中，请稍候。")
            }
        }

        entering.forEach { member ->
            definition.startConditions.forEach { condition ->
                val error = DungeonScriptService.checkStartCondition(member, condition)
                if (error != null) {
                    return DungeonOperationResult.failure(error)
                }
            }
            DungeonRecordService.checkDailyLimit(member, definition.id, definition.dailyLimit)?.let {
                return DungeonOperationResult.failure(it)
            }
        }

        val instanceId = createInstanceId(definition.id)
        val returnLocations = entering.associate { it.uniqueId to DungeonLocation.fromBukkit(it.location) }
        val returnGameModes = entering.associate { it.uniqueId to it.gameMode }
        val startVariables = parseStartVariables(args)
        if (definition.mapMode == DungeonMapMode.STATIC) {
            if (instances.values.any { it.definition.mapMode == DungeonMapMode.STATIC && it.worldName.equals(definition.mapWorld, ignoreCase = true) }) {
                return DungeonOperationResult.failure("静态世界 ${definition.mapWorld} 已被另一个副本实例占用。")
            }
            val world = Bukkit.getWorld(definition.mapWorld)
                ?: return DungeonOperationResult.failure("静态副本世界 ${definition.mapWorld} 未加载。")
            return enterInstance(
                entering,
                definition,
                instanceId,
                DungeonWorldInstance(world.name, world.worldFolder),
                returnLocations,
                returnGameModes,
                startVariables,
            )
        }
        val pooledWorld = DungeonInstancePool.borrow(definition)
        if (pooledWorld != null) {
            return enterInstance(entering, definition, instanceId, pooledWorld, returnLocations, returnGameModes, startVariables)
        }

        val pending = PendingDungeonStart(
            memberIds = entering.map { it.uniqueId },
            instanceId = instanceId,
            definition = definition,
            returnLocations = returnLocations,
            returnGameModes = returnGameModes,
            startVariables = startVariables,
        )
        entering.forEach { member ->
            pendingStarts[member.uniqueId] = pending
            Message.send(member, "&e正在准备副本实例世界，完成后将自动传送进入。")
        }
        DungeonMapService.createInstanceWorldAsync(definition, instanceId).thenAccept { result ->
            handlePreparedStart(pending, result)
        }
        return DungeonOperationResult.success("正在准备副本实例世界。")
    }

    @Synchronized
    fun leave(player: Player, reason: DungeonEndReason = DungeonEndReason.LEAVE): DungeonOperationResult {
        val pending = pendingStarts[player.uniqueId]
        if (pending != null) {
            removePendingMapping(player.uniqueId, pending)
            pending.leavers += player.uniqueId
            if (pending.leavers.size >= pending.memberIds.size) {
                // 全员取消，无需保留准备中的世界（由回调回收）。
                pending.cancelled = true
            }
            DungeonEditorService.clearEditing(player.uniqueId)
            Message.send(player, "&7已取消副本 &f${pending.definition.displayName} &7的实例准备。")
            return DungeonOperationResult.success("已取消副本准备。")
        }

        val instance = getInstance(player) ?: return DungeonOperationResult.failure("你当前不在副本中。")
        DungeonEditorService.clearEditing(player.uniqueId)
        Bukkit.getPluginManager().callEvent(com.whitesoul.souldungeon.dungeon.event.DungeonPlayerLeaveEvent(instance, player))
        instance.players -= player.uniqueId
        instance.deadPlayers -= player.uniqueId
        playerIndex -= player.uniqueId
        teleportToExit(player, instance)
        restoreGameMode(player, instance)
        Message.send(player, "&7你已离开副本 &f${instance.definition.displayName}&7。")
        if (instance.players.isEmpty()) {
            endInstance(instance, reason)
        }
        return DungeonOperationResult.success("已离开副本。", instance)
    }

    @Synchronized
    fun handleQuit(player: Player) {
        DungeonTeamService.handleQuit(player)
        val pending = pendingStarts[player.uniqueId]
        if (pending != null) {
            removePendingMapping(player.uniqueId, pending)
            pending.leavers += player.uniqueId
            if (pending.leavers.size >= pending.memberIds.size) {
                pending.cancelled = true
            }
            DungeonEditorService.clearEditing(player.uniqueId)
            return
        }
        val instance = getInstance(player) ?: return
        DungeonEditorService.clearEditing(player.uniqueId)
        Bukkit.getPluginManager().callEvent(com.whitesoul.souldungeon.dungeon.event.DungeonPlayerLeaveEvent(instance, player))
        instance.players -= player.uniqueId
        instance.deadPlayers -= player.uniqueId
        playerIndex -= player.uniqueId
        restoreGameMode(player, instance)
        if (instance.players.isEmpty()) {
            endInstance(instance, DungeonEndReason.PLAYER_QUIT)
        }
    }

    /**
     * 玩家死亡处理：记录死亡状态，按副本复活配置自动复活或判定全员死亡失败。
     */
    @Synchronized
    fun handleDeath(player: Player) {
        val instance = getInstance(player) ?: return
        if (instance.state != DungeonState.RUNNING) {
            return
        }
        instance.deadPlayers += player.uniqueId

        // PLAYER_DEATH 交互
        DungeonInteractService.handlePlayerDeath(instance, player)

        if (instance.definition.reviveEnabled) {
            submit(delay = 1) {
                if (player.isOnline && player.isDead) {
                    runCatching { player.spigot().respawn() }
                }
            }
        }

        if (!instance.allPlayersDead()) {
            return
        }
        val timeout = instance.definition.allDeathTimeoutSeconds
        if (timeout <= 0) {
            endInstance(instance, DungeonEndReason.FAILURE, "&c全员阵亡，挑战失败。")
            return
        }
        submit(delay = timeout * 20L) {
            if (instance.state == DungeonState.RUNNING && instance.allPlayersDead()) {
                endInstance(instance, DungeonEndReason.FAILURE, "&c全员阵亡，挑战失败。")
            }
        }
    }

    @Synchronized
    fun handleRespawn(player: Player) {
        val instance = getInstance(player) ?: return
        if (instance.state != DungeonState.RUNNING) {
            return
        }
        instance.deadPlayers -= player.uniqueId
    }

    /**
     * 副本内玩家的重生点。复活开启时重生到副本出生点，否则返回原服务器重生点。
     */
    fun respawnLocation(player: Player): org.bukkit.Location? {
        val instance = getInstance(player) ?: return null
        if (instance.state != DungeonState.RUNNING || !instance.definition.reviveEnabled) {
            return null
        }
        val worldName = instance.worldName ?: return null
        return instance.definition.spawn.withWorld(worldName).toBukkitLocation()
    }

    @Synchronized
    fun complete(player: Player): DungeonOperationResult {
        val instance = getInstance(player) ?: return DungeonOperationResult.failure("你当前不在副本中。")
        if (instance.state != DungeonState.RUNNING) {
            return DungeonOperationResult.failure("副本仍在初始化，请稍候。")
        }
        endInstance(instance, DungeonEndReason.COMPLETE)
        return DungeonOperationResult.success("副本已通关。", instance)
    }

    @Synchronized
    fun fail(player: Player): DungeonOperationResult {
        val instance = getInstance(player) ?: return DungeonOperationResult.failure("你当前不在副本中。")
        if (instance.state != DungeonState.RUNNING) {
            return DungeonOperationResult.failure("副本仍在初始化，请稍候。")
        }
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
        DungeonVisualizeService.stopAll()
        instances.values.toList().forEach { instance ->
            endInstance(instance, DungeonEndReason.PLUGIN_DISABLE)
        }
        DungeonInstancePool.shutdown(asyncDelete = false)
    }

    private fun handlePreparedStart(pending: PendingDungeonStart, result: Result<DungeonWorldInstance>) {
        val worldInstance = result.getOrElse { throwable ->
            val notifyIds = synchronized(this) {
                pending.memberIds.filter { pendingStarts[it] === pending }.also { affected ->
                    affected.forEach { removePendingMapping(it, pending) }
                }
            }
            if (notifyIds.isNotEmpty()) {
                notifyIds.forEach { uuid ->
                    DungeonEditorService.clearEditing(uuid)
                    val member = Bukkit.getPlayer(uuid)
                    if (member != null && member.isOnline) {
                        Message.send(member, "&c副本实例世界准备失败：${throwable.message ?: throwable.javaClass.simpleName}")
                    }
                }
            }
            return
        }

        // 排除已取消准备（leave）或已离线的成员。
        val entering = pending.memberIds.mapNotNull { uuid ->
            Bukkit.getPlayer(uuid)?.takeIf { it.isOnline && uuid !in pending.leavers }
        }

        val canEnter = synchronized(this) {
            val stillPending = pending.memberIds.any { pendingStarts[it] === pending }
            pending.memberIds.forEach { removePendingMapping(it, pending) }
            !pending.cancelled && stillPending && entering.isNotEmpty() && entering.all { it.uniqueId !in playerIndex }
        }

        if (!canEnter || entering.isEmpty()) {
            pending.memberIds.forEach { DungeonEditorService.clearEditing(it) }
            recycleOrDestroy(pending.definition, worldInstance)
            return
        }

        val enterResult = synchronized(this) {
            if (entering.any { it.uniqueId in playerIndex }) {
                DungeonOperationResult.failure("队伍中有玩家已经在副本中。")
            } else {
                enterInstance(
                    entering,
                    pending.definition,
                    pending.instanceId,
                    worldInstance,
                    pending.returnLocations,
                    pending.returnGameModes,
                    pending.startVariables,
                )
            }
        }
        if (!enterResult.success) {
            entering.forEach { member -> Message.send(member, "&c${enterResult.message}") }
        }
    }

    private fun enterInstance(
        players: List<Player>,
        definition: DungeonDefinition,
        instanceId: String,
        worldInstance: DungeonWorldInstance,
        returnLocations: Map<java.util.UUID, DungeonLocation>,
        returnGameModes: Map<java.util.UUID, org.bukkit.GameMode>,
        startVariables: Map<String, String> = emptyMap(),
    ): DungeonOperationResult {
        val spawnLocation = definition.spawn.withWorld(worldInstance.worldName)
        val spawn = spawnLocation.toBukkitLocation()
            ?: run {
                if (definition.mapMode == DungeonMapMode.INSTANCE) {
                    DungeonMapService.destroyInstanceWorld(worldInstance.worldName, worldInstance.folder)
                }
                players.forEach { DungeonEditorService.clearEditing(it.uniqueId) }
                return DungeonOperationResult.failure("副本 ${definition.id} 的出生点世界 ${spawnLocation.world} 未加载。")
            }
        val instance = DungeonInstance(
            id = instanceId,
            definition = definition,
            players = linkedSetOf<UUID>().apply { players.forEach { add(it.uniqueId) } },
            returnLocations = linkedMapOf<UUID, DungeonLocation>().apply { returnLocations.forEach { (k, v) -> put(k, v) } },
            returnGameModes = linkedMapOf<UUID, org.bukkit.GameMode>().apply { returnGameModes.forEach { (k, v) -> put(k, v) } },
            worldName = worldInstance.worldName,
            worldFolder = worldInstance.folder,
            state = DungeonState.LOADING,
        )
        instance.variables.putAll(startVariables)
        instances[instance.id] = instance
        players.forEach { playerIndex[it.uniqueId] = instance.id }

        val startEvent = com.whitesoul.souldungeon.dungeon.event.DungeonStartEvent(instance)
        Bukkit.getPluginManager().callEvent(startEvent)
        if (startEvent.isCancelled) {
            closeInstance(instance, DungeonEndReason.ADMIN_STOP)
            return DungeonOperationResult.failure("副本开始事件被取消。")
        }
        players.forEach { player ->
            val joinEvent = com.whitesoul.souldungeon.dungeon.event.DungeonPlayerJoinEvent(instance, player)
            Bukkit.getPluginManager().callEvent(joinEvent)
            if (joinEvent.isCancelled) {
                instance.players -= player.uniqueId
                playerIndex -= player.uniqueId
                instance.returnLocations -= player.uniqueId
                instance.returnGameModes -= player.uniqueId
                DungeonEditorService.clearEditing(player.uniqueId)
            }
        }
        if (instance.players.isEmpty()) {
            closeInstance(instance, DungeonEndReason.ADMIN_STOP)
            return DungeonOperationResult.failure("所有玩家的进入副本事件被取消。")
        }

        val entered = players.filter { it.uniqueId in instance.players }
        DungeonObstacleService.snapshotAllBatched(instance) { snapshotResult ->
            if (!snapshotResult.success) {
                entered.forEach { player -> Message.send(player, "&c${snapshotResult.message}") }
                closeInstance(instance, DungeonEndReason.FAILURE)
                return@snapshotAllBatched
            }
            finishEnter(instance, spawn, worldInstance)
        }
        return DungeonOperationResult.success("副本实例正在初始化。", instance)
    }

    private fun finishEnter(
        instance: DungeonInstance,
        spawn: org.bukkit.Location,
        worldInstance: DungeonWorldInstance,
    ) {
        val players = synchronized(this) {
            if (instances[instance.id] !== instance || instance.state != DungeonState.LOADING) {
                return
            }
            val online = instance.players.mapNotNull { uuid -> Bukkit.getPlayer(uuid)?.takeIf { it.isOnline } }
            val onlineIds = online.mapTo(hashSetOf()) { it.uniqueId }
            val disconnected = instance.players.filterNot { it in onlineIds }
            disconnected.forEach { uuid ->
                instance.players -= uuid
                playerIndex -= uuid
                instance.returnLocations -= uuid
                instance.returnGameModes -= uuid
                DungeonEditorService.clearEditing(uuid)
            }
            online
        }
        if (players.isEmpty()) {
            closeInstance(instance, DungeonEndReason.PLAYER_QUIT)
            return
        }
        synchronized(this) {
            if (instances[instance.id] !== instance || instance.state != DungeonState.LOADING) {
                return
            }
            instance.state = DungeonState.RUNNING
        }

        // @init：实例创建完成、玩家传送前的初始化脚本，无玩家上下文。
        DungeonScriptService.execute(instance, instance.definition.initScript)
        if (instance.state != DungeonState.RUNNING) {
            closeInstance(instance, DungeonEndReason.FAILURE)
            return
        }

        val entered = players.filter { player ->
            val success = player.uniqueId in instance.players && player.isOnline && player.teleport(spawn)
            if (!success && player.uniqueId in instance.players) {
                instance.players -= player.uniqueId
                playerIndex -= player.uniqueId
                restoreGameMode(player, instance)
                instance.returnLocations -= player.uniqueId
                instance.returnGameModes -= player.uniqueId
                DungeonEditorService.clearEditing(player.uniqueId)
                Message.send(player, "&c无法传送到副本出生点，本次进入已取消且不会消耗每日次数。")
            }
            success
        }
        if (entered.isEmpty()) {
            closeInstance(instance, DungeonEndReason.FAILURE)
            return
        }
        DungeonRecordService.onEnter(instance)
        entered.forEach { player ->
            Message.send(player, "&a已进入副本 &f${instance.definition.displayName} &7(实例：${instance.id}，世界：${worldInstance.worldName})")
        }
        DungeonScriptService.execute(instance, instance.definition.startScript, entered.first())
        if (instance.state != DungeonState.RUNNING) {
            return
        }
        DungeonTaskService.startAutoTasks(instance)
        DungeonInteractService.startAutoInteracts(instance)
        DungeonStageService.startStages(instance)
        entered.filter { it.uniqueId in instance.players && it.isOnline && DungeonEditorService.isEditing(it) }.forEach { player ->
            DungeonEditorService.giveWand(player)
            // 进入实例后才能取得实例上下文，因此可视化在这里开启，而不是标记编辑模式时。
            DungeonVisualizeService.start(player, setOf(DungeonVisualizeService.Target.SPAWNS))
            Message.send(player, "&a已进入编辑模式，使用金斧选区，/sd editor exit 退出。")
            Message.send(player, "&7已标记刷怪点（/sd editor visualize all 可显示区域与障碍）。")
        }
    }

    private fun endInstance(instance: DungeonInstance, reason: DungeonEndReason, text: String? = null) {
        if (instance.endingReason != null) {
            return
        }
        instance.endingReason = reason
        text?.let { DungeonScriptService.sendToPlayers(instance, it) }

        // 通关/失败脚本在状态切换前执行（此时仍为 RUNNING，动作可正常生效）。
        when (reason) {
            DungeonEndReason.COMPLETE -> DungeonScriptService.execute(instance, instance.definition.completeScript)
            DungeonEndReason.FAILURE -> DungeonScriptService.execute(instance, instance.definition.failScript)
            else -> Unit
        }

        instance.state = when (reason) {
            DungeonEndReason.COMPLETE -> DungeonState.COMPLETED
            DungeonEndReason.FAILURE -> DungeonState.FAILED
            else -> DungeonState.CLEANING
        }
        Bukkit.getPluginManager().callEvent(com.whitesoul.souldungeon.dungeon.event.DungeonEndEvent(instance, reason))
        when (reason) {
            DungeonEndReason.COMPLETE -> {
                Bukkit.getPluginManager().callEvent(com.whitesoul.souldungeon.dungeon.event.DungeonCompleteEvent(instance))
                DungeonRecordService.onComplete(instance)
            }
            DungeonEndReason.FAILURE -> Bukkit.getPluginManager().callEvent(com.whitesoul.souldungeon.dungeon.event.DungeonFailEvent(instance))
            else -> Unit
        }
        val players = instance.players.toList()
        players.forEach { uuid ->
            val player = Bukkit.getPlayer(uuid)
            playerIndex -= uuid
            if (player != null) {
                if (text == null) {
                    Message.send(player, "&7副本 &f${instance.definition.displayName} &7已结束，原因：&f${reason.displayName}&7。")
                }
                teleportToExit(player, instance)
                restoreGameMode(player, instance)
            }
        }
        closeInstance(instance, reason)
    }

    private fun closeInstance(instance: DungeonInstance, reason: DungeonEndReason) {
        // 脚本中的 $end 可能在调用方继续执行前已关闭实例。
        if (instances[instance.id] !== instance) {
            return
        }
        DungeonMonsterService.cleanup(instance)
        DungeonTaskService.cleanup(instance)
        DungeonInteractService.cleanup(instance)
        DungeonObstacleService.cleanup(instance)
        DungeonStageService.cleanup(instance)
        instance.players.forEach { DungeonEditorService.clearEditing(it) }
        instance.state = DungeonState.CLOSED
        instance.players.forEach { playerIndex -= it }
        instance.players.clear()
        instance.returnLocations.clear()
        instance.returnGameModes.clear()
        instances -= instance.id

        if (instance.definition.mapMode == DungeonMapMode.INSTANCE) {
            DungeonMapService.destroyInstanceWorld(
                instance.worldName,
                instance.worldFolder,
                asyncDelete = reason != DungeonEndReason.PLUGIN_DISABLE,
                deleteFolder = SoulDungeonSettings.autoCleanInstance,
            )
            if (reason != DungeonEndReason.PLUGIN_DISABLE) {
                val refillDelay = if (SoulDungeonSettings.INSTANCE_POOL_REUSE_CLOSED_WORLDS) {
                    0L
                } else {
                    SoulDungeonSettings.INSTANCE_POOL_REFILL_DELAY_TICKS
                }
                DungeonInstancePool.requestRefill(instance.definition, refillDelay)
            }
        }
        if (SoulDungeonSettings.debug) {
            val action = when {
                instance.definition.mapMode == DungeonMapMode.STATIC -> "已释放运行状态（静态世界保留）"
                SoulDungeonSettings.autoCleanInstance -> "已卸载并清理世界"
                else -> "已卸载并保留世界目录"
            }
            Bukkit.getConsoleSender().sendMessage(Message.prefixed("&7实例 ${instance.id} 已关闭，原因：${reason.displayName}，$action"))
        }
    }

    private fun recycleOrDestroy(definition: DungeonDefinition, worldInstance: DungeonWorldInstance) {
        if (!DungeonInstancePool.releasePristine(definition, worldInstance)) {
            DungeonMapService.destroyInstanceWorld(worldInstance.worldName, worldInstance.folder)
            DungeonInstancePool.requestRefill(definition, SoulDungeonSettings.INSTANCE_POOL_REFILL_DELAY_TICKS)
        }
    }

    private fun removePendingMapping(playerId: UUID, pending: PendingDungeonStart) {
        if (pendingStarts[playerId] === pending) {
            pendingStarts.remove(playerId)
        }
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

    private fun restoreGameMode(player: Player, instance: DungeonInstance) {
        player.gameMode = instance.returnGameModes[player.uniqueId] ?: SoulDungeonSettings.defaultGameMode
    }

    private fun parseStartVariables(args: List<String>): Map<String, String> {
        val variables = linkedMapOf<String, String>()
        args.filter { it.isNotBlank() }.forEachIndexed { index, arg ->
            variables["arg_$index"] = arg
            val eq = arg.indexOf('=')
            if (eq > 0) {
                variables[arg.substring(0, eq).lowercase(Locale.ROOT)] = arg.substring(eq + 1)
            }
        }
        return variables
    }

    private fun createInstanceId(dungeonId: String): String {
        val suffix = UUID.randomUUID().toString().substring(0, 8)
        return "${dungeonId.lowercase(Locale.ROOT)}-$suffix"
    }

    private data class PendingDungeonStart(
        val memberIds: List<UUID>,
        val instanceId: String,
        val definition: DungeonDefinition,
        val returnLocations: Map<UUID, DungeonLocation>,
        val returnGameModes: Map<UUID, org.bukkit.GameMode>,
        val startVariables: Map<String, String> = emptyMap(),
        val leavers: MutableSet<UUID> = java.util.Collections.synchronizedSet(linkedSetOf<UUID>()),
        @Volatile var cancelled: Boolean = false,
    )
}
