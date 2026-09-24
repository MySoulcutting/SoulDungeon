package com.whitesoul.souldungeon.dungeon.service

import com.whitesoul.souldungeon.config.SoulDungeonSettings
import com.whitesoul.souldungeon.dungeon.event.DungeonInteractTriggerEvent
import com.whitesoul.souldungeon.dungeon.model.DungeonArea
import com.whitesoul.souldungeon.dungeon.model.DungeonInstance
import com.whitesoul.souldungeon.dungeon.model.DungeonOperationResult
import com.whitesoul.souldungeon.dungeon.model.DungeonState
import com.whitesoul.souldungeon.dungeon.model.interact.DungeonInteractDefinition
import com.whitesoul.souldungeon.dungeon.model.interact.DungeonInteractType
import com.whitesoul.souldungeon.dungeon.script.DungeonScriptService
import com.whitesoul.souldungeon.util.Message
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.bukkit.event.player.PlayerInteractEvent
import taboolib.common.platform.service.PlatformExecutor
import java.util.Locale
import java.util.UUID

/**
 * 地牢交互系统（DungeonInteract 对齐）。
 * 交互脚本以 @self 语义执行，触发者可通过 <self:...> 读取。
 */
object DungeonInteractService {

    /** 区域/移动检测轮询间隔（tick） */
    private const val MOVE_CHECK_PERIOD = 10L

    private val watchers = linkedMapOf<String, PlatformExecutor.PlatformTask>()

    /** WALK 边沿触发状态：实例ID -> (玩家UUID:交互名 -> 是否在触发范围内) */
    private val walkStates = linkedMapOf<String, MutableMap<String, Boolean>>()

    /** ENTITY_AREA 边沿状态：实例ID -> (交互名 -> 当前在区域内的实体) */
    private val entityAreaStates = linkedMapOf<String, MutableMap<String, MutableSet<UUID>>>()

    fun startAutoInteracts(instance: DungeonInstance) {
        instance.definition.interacts.values
            .filter { it.autoStart }
            .forEach { interact ->
                val result = startInteract(instance, interact.name)
                if (!result.success) {
                    debug(instance, "交互 ${interact.name} 自动启动失败：${result.message}")
                }
            }
    }

    fun startInteract(instance: DungeonInstance, name: String): DungeonOperationResult {
        val interact = findInteract(instance, name)
            ?: return DungeonOperationResult.failure("找不到交互：$name")
        if (interact.name in instance.activeInteracts) {
            return DungeonOperationResult.failure("交互 ${interact.name} 已在运行中。")
        }
        instance.activeInteracts += interact.name
        ensureWatcher(instance)
        debug(instance, "交互 ${interact.name}（${interact.type.name}）已启动。")
        return DungeonOperationResult.success("交互 ${interact.name} 已启动。", instance)
    }

    fun stopInteract(instance: DungeonInstance, name: String): DungeonOperationResult {
        val interact = findInteract(instance, name)
            ?: return DungeonOperationResult.failure("找不到交互：$name")
        if (interact.name !in instance.activeInteracts) {
            return DungeonOperationResult.failure("交互 ${interact.name} 未在运行。")
        }
        instance.activeInteracts -= interact.name
        entityAreaStates[instance.id]?.remove(interact.name)
        debug(instance, "交互 ${interact.name} 已停止。")
        releaseWatcherIfIdle(instance)
        return DungeonOperationResult.success("交互 ${interact.name} 已停止。", instance)
    }

    fun cleanup(instance: DungeonInstance) {
        watchers.remove(instance.id)?.cancel()
        walkStates -= instance.id
        entityAreaStates -= instance.id
        instance.activeInteracts.clear()
        instance.triggeredInteracts.clear()
        instance.playerAreas.clear()
    }

    // ---------- 事件入口 ----------

    fun handleKill(instance: DungeonInstance, deadEntity: Entity, killer: Player?, trackedMobName: String? = null) {
        // KILL：玩家击杀指定怪物（要求击杀者在副本内）
        if (killer != null && killer.uniqueId in instance.players) {
            forEachActive(instance, DungeonInteractType.KILL) { interact ->
                if (matchesMob(interact, instance, deadEntity, trackedMobName)) {
                    trigger(instance, interact, killer)
                }
            }
        }
        // ENTITY_DEATH：指定实体死亡（不要求死因与击杀者）
        forEachActive(instance, DungeonInteractType.ENTITY_DEATH) { interact ->
            if (matchesMob(interact, instance, deadEntity, trackedMobName)) {
                trigger(instance, interact, killer?.takeIf { it.uniqueId in instance.players })
            }
        }
    }

    fun handleBreak(instance: DungeonInstance, player: Player, block: org.bukkit.block.Block): Boolean {
        var handled = false
        forEachActive(instance, DungeonInteractType.BREAK) { interact ->
            if (matchesBlock(interact, instance, block)) {
                trigger(instance, interact, player)
                handled = true
            }
        }
        return handled
    }

    fun handlePlace(instance: DungeonInstance, player: Player, block: org.bukkit.block.Block): Boolean {
        var handled = false
        forEachActive(instance, DungeonInteractType.PLACE) { interact ->
            if (matchesBlock(interact, instance, block)) {
                trigger(instance, interact, player)
                handled = true
            }
        }
        return handled
    }

    fun handleBlockInteract(instance: DungeonInstance, player: Player, event: PlayerInteractEvent): Boolean {
        val block = event.clickedBlock ?: return false
        var handled = false
        forEachActive(instance, DungeonInteractType.BLOCK_INTERACT) { interact ->
            if (!matchesInteractAction(interact, event)) {
                return@forEachActive
            }
            if (matchesBlockLocation(interact, instance, block)) {
                val permission = interact.parameter["permission"]
                if (!permission.isNullOrBlank() && permission != "none" && !player.hasPermission(permission)) {
                    return@forEachActive
                }
                trigger(instance, interact, player)
                handled = true
            }
        }
        return handled
    }

    fun handleCommand(instance: DungeonInstance, player: Player, command: String): Boolean {
        var handled = false
        forEachActive(instance, DungeonInteractType.COMMAND) { interact ->
            val expected = interact.parameter["command"]?.removePrefix("/")?.lowercase(Locale.ROOT) ?: return@forEachActive
            if (command.removePrefix("/").lowercase(Locale.ROOT) == expected) {
                trigger(instance, interact, player)
                handled = true
            }
        }
        return handled
    }

    fun handleDrop(instance: DungeonInstance, player: Player, itemStack: org.bukkit.inventory.ItemStack): Boolean {
        var handled = false
        forEachActive(instance, DungeonInteractType.PLAYER_DROP) { interact ->
            if (matchesItem(interact, itemStack)) {
                trigger(instance, interact, player)
                handled = true
            }
        }
        return handled
    }

    fun handlePlayerDeath(instance: DungeonInstance, player: Player) {
        forEachActive(instance, DungeonInteractType.PLAYER_DEATH) { interact ->
            trigger(instance, interact, player)
        }
    }

    /**
     * 自定义交互入口，供其他插件通过 API 触发。
     */
    fun triggerCustom(instance: DungeonInstance, name: String, trigger: Player?): DungeonOperationResult {
        val interact = findInteract(instance, name)
            ?: return DungeonOperationResult.failure("找不到交互：$name")
        if (interact.type != DungeonInteractType.CUSTOM) {
            return DungeonOperationResult.failure("交互 ${interact.name} 不是 CUSTOM 类型。")
        }
        if (interact.name !in instance.activeInteracts) {
            return DungeonOperationResult.failure("交互 ${interact.name} 未启动。")
        }
        trigger(instance, interact, trigger)
        return DungeonOperationResult.success("自定义交互 ${interact.name} 已触发。", instance)
    }

    /**
     * 副本内是否由 BREAK 交互接管指定方块（用于放行保护拦截）。
     */
    fun handlesBreak(instance: DungeonInstance, block: org.bukkit.block.Block): Boolean {
        return instance.definition.interacts.values.asSequence()
            .filter { it.type == DungeonInteractType.BREAK && it.name in instance.activeInteracts }
            .any { matchesBlock(it, instance, block) }
    }

    fun handlesPlace(instance: DungeonInstance, block: org.bukkit.block.Block): Boolean {
        return instance.definition.interacts.values.asSequence()
            .filter { it.type == DungeonInteractType.PLACE && it.name in instance.activeInteracts }
            .any { matchesBlock(it, instance, block) }
    }

    fun handlesBlockInteract(instance: DungeonInstance, block: org.bukkit.block.Block): Boolean {
        return instance.definition.interacts.values.asSequence()
            .filter { it.type == DungeonInteractType.BLOCK_INTERACT && it.name in instance.activeInteracts }
            .any { matchesBlockLocation(it, instance, block) }
    }

    // ---------- 内部实现 ----------

    private fun ensureWatcher(instance: DungeonInstance) {
        val needsWatcher = instance.definition.interacts.values.any { interact ->
            interact.type in WATCHED_TYPES && interact.name in instance.activeInteracts
        }
        if (needsWatcher && instance.id !in watchers) {
            watchers[instance.id] = taboolib.common.platform.function.submit(period = MOVE_CHECK_PERIOD) {
                val current = DungeonRuntime.getInstance(instance.id)
                if (current == null || current.state != DungeonState.RUNNING) {
                    watchers.remove(instance.id)?.cancel()
                    walkStates -= instance.id
                    entityAreaStates -= instance.id
                    return@submit
                }
                checkMovement(current)
            }
        }
    }

    /** 全部被监视交互停止后取消轮询任务，避免空转。 */
    private fun releaseWatcherIfIdle(instance: DungeonInstance) {
        val needsWatcher = instance.definition.interacts.values.any { interact ->
            interact.type in WATCHED_TYPES && interact.name in instance.activeInteracts
        }
        if (!needsWatcher) {
            watchers.remove(instance.id)?.cancel()
            walkStates -= instance.id
            entityAreaStates -= instance.id
        }
    }

    private fun checkMovement(instance: DungeonInstance) {
        val worldName = instance.worldName ?: return
        val world = Bukkit.getWorld(worldName) ?: return

        // AREA：玩家进入区域（从区域外 -> 区域内）
        val online = DungeonScriptService.onlinePlayers(instance)
        online.forEach { player ->
            val previous = instance.playerAreas[player.uniqueId].orEmpty().toSet()
            val currentAreas = instance.definition.areas.filter { it.value.contains(player.location) }.keys
            val entered = currentAreas - previous
            instance.playerAreas[player.uniqueId] = currentAreas.toMutableSet()
            entered.forEach { areaId ->
                forEachActive(instance, DungeonInteractType.AREA) { interact ->
                    val expected = interact.parameter["area"] ?: return@forEachActive
                    if (expected.equals(areaId, ignoreCase = true) && matchesAreaSize(interact, instance, areaId)) {
                        trigger(instance, interact, player)
                    }
                }
            }
        }
        // 离线玩家状态清理
        (instance.playerAreas.keys - online.map { it.uniqueId }.toSet()).forEach {
            instance.playerAreas.remove(it)
        }

        // WALK：经过坐标（半径判定）或区域。进入时触发一次，离开后重置，避免驻留时反复触发。
        forEachActive(instance, DungeonInteractType.WALK) { interact ->
            val point = parsePointParam(interact.parameter["location"] ?: interact.parameter["point"], world)
            val areaId = interact.parameter["area"]
            val area = areaId?.let { findArea(instance, it) }
            online.forEach { player ->
                val inside = if (point != null) {
                    val radius = (interact.parameter["radius"]?.toDoubleOrNull() ?: 1.5).coerceAtLeast(0.5)
                    player.location.distanceSquared(point) <= radius * radius
                } else {
                    area != null && area.contains(player.location)
                }
                val stateKey = "${player.uniqueId}:${interact.name}"
                val wasInside = walkStates[instance.id]?.get(stateKey) ?: false
                walkStates.getOrPut(instance.id) { linkedMapOf() }[stateKey] = inside
                if (inside && !wasInside) {
                    trigger(instance, interact, player)
                }
            }
        }

        // ENTITY_AREA：追踪怪物进入区域
        forEachActive(instance, DungeonInteractType.ENTITY_AREA) { interact ->
            val areaId = interact.parameter["area"] ?: return@forEachActive
            val area = findArea(instance, areaId) ?: return@forEachActive
            val current = instance.trackedMobs.values.asSequence().filter { tracked ->
                val mobName = tracked.mobName
                val expected = interact.parameter["mob"] ?: interact.parameter["name"]
                (expected == null || expected.equals(mobName, ignoreCase = true)) && run {
                    val entity = Bukkit.getEntity(tracked.entityId)
                    entity != null && area.contains(entity.location)
                }
            }.map { it.entityId }.toMutableSet()
            val states = entityAreaStates.getOrPut(instance.id) { linkedMapOf() }
            val previous = states[interact.name].orEmpty()
            val entered = current - previous
            states[interact.name] = current
            if (entered.isNotEmpty()) {
                trigger(instance, interact, null)
            }
        }
    }

    private fun trigger(instance: DungeonInstance, interact: DungeonInteractDefinition, player: Player?) {
        if (instance.state != DungeonState.RUNNING) {
            return
        }
        if (interact.name !in instance.activeInteracts) {
            return
        }
        if (interact.first && interact.name in instance.triggeredInteracts) {
            return
        }
        val event = DungeonInteractTriggerEvent(instance, interact.name, player)
        Bukkit.getPluginManager().callEvent(event)
        if (event.isCancelled) {
            return
        }
        if (interact.first) {
            instance.triggeredInteracts += interact.name
        }
        debug(instance, "交互 ${interact.name}（${interact.type.name}）触发。")
        DungeonScriptService.execute(instance, interact.script, player)
    }

    private inline fun forEachActive(
        instance: DungeonInstance,
        type: DungeonInteractType,
        block: (DungeonInteractDefinition) -> Unit,
    ) {
        instance.definition.interacts.values
            .filter { it.type == type && it.name in instance.activeInteracts }
            .toList()
            .forEach(block)
    }

    private fun findInteract(instance: DungeonInstance, name: String): DungeonInteractDefinition? {
        return instance.definition.interacts[name]
            ?: instance.definition.interacts.values.firstOrNull { it.name.equals(name, ignoreCase = true) }
    }

    private fun findArea(instance: DungeonInstance, areaId: String): DungeonArea? {
        return instance.definition.areas[areaId]
            ?: instance.definition.areas.entries.firstOrNull { it.key.equals(areaId, ignoreCase = true) }?.value
    }

    private fun matchesMob(interact: DungeonInteractDefinition, instance: DungeonInstance, entity: Entity, trackedMobName: String? = null): Boolean {
        val expected = interact.parameter["mob"] ?: interact.parameter["name"] ?: return true
        val tracked = instance.trackedMobs[entity.uniqueId]
        val names = buildList<String> {
            add(entity.type.name.lowercase(Locale.ROOT))
            add((entity.customName?.let { org.bukkit.ChatColor.stripColor(it) } ?: "").lowercase(Locale.ROOT))
            if (tracked != null) {
                add(tracked.mobName.lowercase(Locale.ROOT))
            }
            if (trackedMobName != null) {
                add(trackedMobName.lowercase(Locale.ROOT))
            }
        }
        return names.any { it == expected.lowercase(Locale.ROOT) }
    }

    private fun matchesBlock(interact: DungeonInteractDefinition, instance: DungeonInstance, block: org.bukkit.block.Block): Boolean {
        val material = interact.parameter["material"] ?: interact.parameter["type"]
        if (!material.isNullOrBlank()) {
            val expected = material.uppercase(Locale.ROOT)
            if (block.type.name != expected) {
                return false
            }
        }
        return matchesBlockLocation(interact, instance, block)
    }

    private fun matchesBlockLocation(interact: DungeonInteractDefinition, instance: DungeonInstance, block: org.bukkit.block.Block): Boolean {
        val location = interact.parameter["location"]
        val region = interact.parameter["region"]
        val worldName = instance.worldName ?: instance.definition.mapWorld
        if (!location.isNullOrBlank()) {
            val point = parsePointParam(location, block.world) ?: return false
            return point.blockX == block.x && point.blockY == block.y && point.blockZ == block.z
        }
        if (!region.isNullOrBlank()) {
            val area = DungeonArea.parse("region", region) ?: return false
            return block.world.name == worldName && area.contains(block.location)
        }
        // 未配置位置时匹配副本世界内任意方块
        return block.world.name == worldName
    }

    private fun matchesInteractAction(interact: DungeonInteractDefinition, event: PlayerInteractEvent): Boolean {
        val action = interact.parameter["action"]?.uppercase(Locale.ROOT) ?: "RIGHT"
        return when (action) {
            "RIGHT" -> event.action == org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK
            "LEFT" -> event.action == org.bukkit.event.block.Action.LEFT_CLICK_BLOCK
            "ANY", "BOTH" -> event.action == org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK ||
                event.action == org.bukkit.event.block.Action.LEFT_CLICK_BLOCK
            else -> false
        }
    }

    private fun matchesAreaSize(interact: DungeonInteractDefinition, instance: DungeonInstance, areaId: String): Boolean {
        val expression = interact.parameter["player-size"] ?: return true
        val area = findArea(instance, areaId) ?: return false
        val worldName = instance.worldName ?: instance.definition.mapWorld
        val count = DungeonScriptService.onlinePlayers(instance).count {
            it.location.world?.name == worldName && area.contains(it.location)
        }
        val matcher = Regex("^(>=|<=|>|<|==|=)?\\s*(\\d+)$").find(expression.trim()) ?: return true
        val op = matcher.groupValues[1].ifEmpty { ">=" }
        val value = matcher.groupValues[2].toIntOrNull() ?: return true
        return when (op) {
            ">" -> count > value
            "<" -> count < value
            ">=" -> count >= value
            "<=" -> count <= value
            else -> count == value
        }
    }

    private fun matchesItem(interact: DungeonInteractDefinition, itemStack: org.bukkit.inventory.ItemStack): Boolean {
        val material = interact.parameter["material"] ?: interact.parameter["type"]
        if (!material.isNullOrBlank()) {
            val expected = Material.matchMaterial(material) ?: return false
            if (itemStack.type != expected) {
                return false
            }
        }
        val name = interact.parameter["name"]
        if (!name.isNullOrBlank()) {
            val display = itemStack.itemMeta?.displayName?.let { org.bukkit.ChatColor.stripColor(it) } ?: ""
            if (!display.contains(name, ignoreCase = true)) {
                return false
            }
        }
        return true
    }

    private fun parsePointParam(raw: String?, world: org.bukkit.World): Location? {
        if (raw.isNullOrBlank()) {
            return null
        }
        val parts = raw.split(',').map { it.trim() }
        if (parts.size < 3) {
            return null
        }
        val x = parts[0].toDoubleOrNull() ?: return null
        val y = parts[1].toDoubleOrNull() ?: return null
        val z = parts[2].toDoubleOrNull() ?: return null
        return Location(world, x, y, z)
    }

    private val WATCHED_TYPES = setOf(DungeonInteractType.WALK, DungeonInteractType.AREA, DungeonInteractType.ENTITY_AREA)

    private fun debug(instance: DungeonInstance, message: String) {
        if (SoulDungeonSettings.debug) {
            Bukkit.getConsoleSender().sendMessage(Message.prefixed("&7[Interact:${instance.id}] $message"))
        }
    }
}
