package com.whitesoul.souldungeon.dungeon.service

import com.whitesoul.souldungeon.config.SoulDungeonSettings
import com.whitesoul.souldungeon.dungeon.model.DungeonEndReason
import com.whitesoul.souldungeon.dungeon.model.DungeonInstance
import com.whitesoul.souldungeon.dungeon.model.DungeonOperationResult
import com.whitesoul.souldungeon.dungeon.model.DungeonState
import com.whitesoul.souldungeon.dungeon.model.monster.DungeonMonsterGroupDefinition
import com.whitesoul.souldungeon.dungeon.model.monster.DungeonMonsterKillCondition
import com.whitesoul.souldungeon.dungeon.model.monster.DungeonMonsterSpawnRule
import com.whitesoul.souldungeon.dungeon.model.monster.DungeonMonsterType
import com.whitesoul.souldungeon.dungeon.model.monster.DungeonTrackedMob
import com.whitesoul.souldungeon.dungeon.script.DungeonParsedAction
import com.whitesoul.souldungeon.hook.MythicMobsHook
import com.whitesoul.souldungeon.util.Message
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Registry
import org.bukkit.Sound
import org.bukkit.attribute.Attribute
import org.bukkit.entity.Entity
import org.bukkit.entity.EntityType
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.potion.PotionEffect
import org.bukkit.potion.PotionEffectType
import taboolib.common.platform.function.submit
import java.util.Locale
import java.util.UUID
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sqrt
import kotlin.math.sin
import kotlin.random.Random

object DungeonMonsterService {

    fun startAutoGroups(instance: DungeonInstance) {
        instance.definition.monsterGroups.values
            .filter { it.autoStart }
            .forEach { group ->
                val result = startGroup(instance, group.id)
                if (!result.success) {
                    sendToPlayers(instance, "&c怪物组 ${group.id} 自动启动失败：${result.message}")
                    debug(instance, "怪物组 ${group.id} 自动启动失败：${result.message}")
                }
            }
    }

    fun startGroup(instance: DungeonInstance, groupId: String): DungeonOperationResult {
        if (instance.state != DungeonState.RUNNING) {
            return DungeonOperationResult.failure("副本实例 ${instance.id} 当前不可启动怪物组。")
        }
        val group = instance.findGroup(groupId)
            ?: return DungeonOperationResult.failure("找不到怪物组：$groupId")
        if (group.id in instance.activeMonsterGroups) {
            return DungeonOperationResult.failure("怪物组 ${group.id} 已在运行中。")
        }

        instance.completedMonsterGroups -= group.id
        instance.groupKillCounts[group.id] = linkedMapOf()
        instance.activeMonsterGroups += group.id
        executeActions(instance, group.startScript)
        if (instance.state != DungeonState.RUNNING) {
            return DungeonOperationResult.success("怪物组 ${group.id} 的启动脚本已结束副本。", instance)
        }

        val errors = arrayListOf<String>()
        var spawned = 0
        group.spawnRules.forEach { rule ->
            repeat(rule.amount) {
                spawnMob(instance, group.id, rule)
                    .onSuccess { spawned++ }
                    .onFailure { throwable -> errors += throwable.message ?: throwable.javaClass.simpleName }
            }
        }

        if (spawned == 0 && group.spawnRules.isNotEmpty()) {
            instance.activeMonsterGroups -= group.id
            instance.groupKillCounts -= group.id
            return DungeonOperationResult.failure(errors.firstOrNull() ?: "怪物组 ${group.id} 没有成功生成任何怪物。")
        }
        if (errors.isNotEmpty()) {
            sendToPlayers(instance, "&e怪物组 ${group.id} 已启动，但有 ${errors.size} 个怪物生成失败。")
            errors.take(3).forEach { debug(instance, "怪物组 ${group.id} 生成失败：$it") }
        }
        debug(instance, "怪物组 ${group.id} 已启动，生成 $spawned 个怪物。")
        return DungeonOperationResult.success("怪物组 ${group.id} 已启动，生成 $spawned 个怪物。", instance)
    }

    fun stopGroup(instance: DungeonInstance, groupId: String): DungeonOperationResult {
        val group = instance.findGroup(groupId)
            ?: return DungeonOperationResult.failure("找不到怪物组：$groupId")
        val removed = removeGroupMobs(instance, group.id)
        instance.activeMonsterGroups -= group.id
        instance.completedMonsterGroups -= group.id
        instance.groupKillCounts -= group.id
        debug(instance, "怪物组 ${group.id} 已停止，移除 $removed 个怪物。")
        return DungeonOperationResult.success("怪物组 ${group.id} 已停止，移除 $removed 个怪物。", instance)
    }

    fun handleMobDeath(entityId: UUID): Boolean {
        val instance = DungeonRuntime.runningInstances.firstOrNull { entityId in it.trackedMobs }
            ?: return false
        val trackedMob = instance.trackedMobs.remove(entityId) ?: return false
        val group = instance.findGroup(trackedMob.groupId) ?: return true
        val killCounts = instance.groupKillCounts.getOrPut(group.id) { linkedMapOf() }
        val newCount = (killCounts[trackedMob.normalizedMobName] ?: 0) + 1
        killCounts[trackedMob.normalizedMobName] = newCount
        debug(instance, "怪物死亡：${trackedMob.mobName} (${newCount})，组：${group.id}")
        checkGroupCompletion(instance, group)
        return true
    }

    fun cleanup(instance: DungeonInstance) {
        instance.scheduledScriptTasks.toList().forEach { task -> task.cancel() }
        instance.scheduledScriptTasks.clear()

        val trackedIds = instance.trackedMobs.keys.toList()
        if (SoulDungeonSettings.monsterRemoveOnCleanup) {
            trackedIds.forEach { entityId ->
                val entity = Bukkit.getEntity(entityId)
                if (entity != null && !entity.isDead) {
                    entity.remove()
                }
            }
        }
        val removed = instance.trackedMobs.size
        instance.trackedMobs.clear()
        instance.groupKillCounts.clear()
        instance.activeMonsterGroups.clear()
        instance.completedMonsterGroups.clear()
        if (removed > 0) {
            debug(instance, "副本清理时移除 $removed 个追踪怪物。")
        }
    }

    fun statusLines(instance: DungeonInstance): List<String> {
        val lines = arrayListOf<String>()
        lines += "&7追踪怪物：&f${instance.trackedMobs.size}"
        lines += "&7激活组：&f${instance.activeMonsterGroups.joinToStringOrNone()}"
        lines += "&7完成组：&f${instance.completedMonsterGroups.joinToStringOrNone()}"
        val groups = instance.definition.monsterGroups.values.filter { it.killConditions.isNotEmpty() }
        if (groups.isEmpty()) {
            lines += "&7击杀进度：&f无条件"
        } else {
            lines += "&7击杀进度："
            groups.forEach { group ->
                val counts = instance.groupKillCounts[group.id].orEmpty()
                val progress = group.killConditions.joinToString("，") { condition ->
                    val current = condition.currentKills(counts)
                    "${condition.mobName} $current/${condition.amount}"
                }
                lines += "&f- ${group.id} &7$progress"
            }
        }
        return lines
    }

    private fun spawnMob(instance: DungeonInstance, groupId: String, rule: DungeonMonsterSpawnRule): Result<Entity> {
        return runCatching {
            val point = rule.point
            val worldName = instance.worldName ?: instance.definition.mapWorld
            val world = Bukkit.getWorld(worldName)
                ?: error("刷怪点 ${point.id} 的世界 $worldName 未加载。")
            val baseLocation = Location(world, point.x, point.y, point.z)
            val location = randomize(baseLocation, if (rule.radius > 0.0) rule.radius else point.randomRadius)
            val entity = when (rule.type) {
                DungeonMonsterType.VANILLA -> spawnVanilla(rule, location)
                DungeonMonsterType.MYTHIC -> spawnMythic(rule, location)
            }
            if (entity !is LivingEntity) {
                entity.remove()
                error("怪物 ${rule.mobName} 不是 LivingEntity，无法追踪击杀。")
            }
            instance.trackedMobs[entity.uniqueId] = DungeonTrackedMob(
                entityId = entity.uniqueId,
                mobName = rule.mobName,
                type = rule.type,
                groupId = groupId,
            )
            entity
        }
    }

    private fun spawnVanilla(rule: DungeonMonsterSpawnRule, location: Location): Entity {
        val type = runCatching { EntityType.valueOf(rule.mobName.uppercase(Locale.ROOT)) }
            .getOrElse { error("未知原版实体类型：${rule.mobName}") }
        val world = location.world ?: error("刷怪位置所在世界未加载。")
        return world.spawnEntity(location, type)
    }

    private fun spawnMythic(rule: DungeonMonsterSpawnRule, location: Location): Entity {
        if (!SoulDungeonSettings.mythicMobsHookEnabled) {
            error("MythicMobs hook 已在 config.yml 中关闭。")
        }
        return MythicMobsHook.spawn(rule.mobName, location, rule.level).getOrThrow()
    }

    private fun randomize(location: Location, radius: Double): Location {
        if (radius <= 0.0) {
            return location
        }
        val angle = Random.nextDouble(0.0, PI * 2.0)
        val distance = sqrt(Random.nextDouble()) * radius
        return location.clone().add(cos(angle) * distance, 0.0, sin(angle) * distance)
    }

    private fun checkGroupCompletion(instance: DungeonInstance, group: DungeonMonsterGroupDefinition) {
        if (group.id in instance.completedMonsterGroups || group.killConditions.isEmpty()) {
            return
        }
        val counts = instance.groupKillCounts[group.id].orEmpty()
        val completed = group.killConditions.all { condition ->
            condition.isCompleted(counts)
        }
        if (!completed) {
            return
        }
        completeGroup(instance, group)
    }

    private fun completeGroup(instance: DungeonInstance, group: DungeonMonsterGroupDefinition) {
        if (!instance.completedMonsterGroups.add(group.id)) {
            return
        }
        instance.activeMonsterGroups -= group.id
        debug(instance, "怪物组 ${group.id} 条件已完成。")
        executeActions(instance, group.endScript)
        if (instance.state != DungeonState.RUNNING) {
            return
        }
        group.nextGroups.forEach { nextGroup ->
            val result = startGroup(instance, nextGroup)
            if (!result.success) {
                sendToPlayers(instance, "&c启动下一怪物组 $nextGroup 失败：${result.message}")
                debug(instance, "启动下一怪物组 $nextGroup 失败：${result.message}")
            }
        }
        if (group.completeDungeon && instance.state == DungeonState.RUNNING) {
            DungeonRuntime.end(instance, DungeonEndReason.COMPLETE)
        }
    }

    private fun executeActions(instance: DungeonInstance, actions: List<DungeonParsedAction>) {
        actions.forEach { action ->
            if (instance.state != DungeonState.RUNNING) {
                return
            }
            when (action.name) {
                "message" -> executeMessage(instance, action)
                "monstergroup" -> executeMonsterGroup(instance, action)
                "end" -> executeEnd(instance, action)
                "delay" -> executeDelay(instance, action)
                "title" -> executeTitle(instance, action)
                "sound" -> executeSound(instance, action)
                "command" -> executeCommand(instance, action)
                "heal" -> executeHeal(instance, action)
                "effect" -> executeEffect(instance, action)
                "move" -> executeMove(instance, action)
                else -> debug(instance, "忽略未知脚本动作：${'$'}${action.name}")
            }
        }
    }

    private fun executeMessage(instance: DungeonInstance, action: DungeonParsedAction) {
        val text = action.param("text") ?: return
        when (action.target) {
            "system", "console" -> Bukkit.getConsoleSender().sendMessage(Message.prefixed(text))
            else -> sendToPlayers(instance, text)
        }
    }

    private fun executeMonsterGroup(instance: DungeonInstance, action: DungeonParsedAction) {
        val groupId = action.param("group") ?: return
        val operation = action.param("operation")?.lowercase(Locale.ROOT) ?: "start"
        val result = when (operation) {
            "start" -> startGroup(instance, groupId)
            "stop" -> stopGroup(instance, groupId)
            else -> DungeonOperationResult.failure("未知怪物组操作：$operation")
        }
        if (!result.success) {
            sendToPlayers(instance, "&c怪物组动作执行失败：${result.message}")
            debug(instance, "怪物组动作执行失败：${result.message}")
        }
    }

    private fun executeEnd(instance: DungeonInstance, action: DungeonParsedAction) {
        val reason = when (action.param("type")?.uppercase(Locale.ROOT) ?: "COMPLETE") {
            "COMPLETE", "SUCCESS" -> DungeonEndReason.COMPLETE
            "FAIL", "FAILED", "FAILURE" -> DungeonEndReason.FAILURE
            "STOP", "ADMIN_STOP" -> DungeonEndReason.ADMIN_STOP
            else -> {
                sendToPlayers(instance, "&c未知副本结束类型：${action.param("type")}")
                return
            }
        }
        val delayRaw = action.param("delay")
        val delay = if (delayRaw == null) {
            0L
        } else {
            delayRaw.toLongOrNull()?.coerceAtLeast(0L) ?: run {
                sendToTarget(instance, action, "&c结束动作参数 delay 不是整数：$delayRaw")
                return
            }
        }
        if (delay <= 0L) {
            DungeonRuntime.end(instance, reason)
            return
        }
        val task = submit(delay = delay) {
            instance.scheduledScriptTasks.remove(this)
            if (instance.state != DungeonState.RUNNING) {
                return@submit
            }
            DungeonRuntime.end(instance, reason)
        }
        instance.scheduledScriptTasks += task
        debug(instance, "副本结束动作已延迟 $delay tick 执行。")
    }

    private fun executeDelay(instance: DungeonInstance, action: DungeonParsedAction) {
        val timeRaw = requiredParam(instance, action, "time") ?: return
        val delay = timeRaw.toLongOrNull()?.coerceAtLeast(0L)
        if (delay == null) {
            sendToTarget(instance, action, "&c延迟动作参数 time 不是整数：$timeRaw")
            return
        }
        val scriptId = requiredParam(instance, action, "script") ?: return
        if (instance.findScript(scriptId) == null) {
            sendToTarget(instance, action, "&c找不到脚本组：$scriptId")
            return
        }
        val task = submit(delay = delay) {
            instance.scheduledScriptTasks.remove(this)
            if (instance.state != DungeonState.RUNNING) {
                return@submit
            }
            val delayedScript = instance.findScript(scriptId)
            if (delayedScript == null) {
                sendToTarget(instance, action, "&c找不到脚本组：$scriptId")
                return@submit
            }
            executeActions(instance, delayedScript)
        }
        instance.scheduledScriptTasks += task
    }

    private fun executeTitle(instance: DungeonInstance, action: DungeonParsedAction) {
        if (action.isConsoleTarget()) {
            debug(instance, "标题动作目标为 ${action.target}，已忽略。")
            return
        }
        val title = Message.color(action.param("title") ?: "")
        val subtitle = Message.color(action.param("subtitle") ?: "")
        val fadeIn = intParam(instance, action, "fadein", 10)?.coerceAtLeast(0) ?: return
        val stay = intParam(instance, action, "stay", 60)?.coerceAtLeast(0) ?: return
        val fadeOut = intParam(instance, action, "fadeout", 20)?.coerceAtLeast(0) ?: return
        onlinePlayers(instance).forEach { player ->
            player.sendTitle(title, subtitle, fadeIn, stay, fadeOut)
        }
    }

    private fun executeSound(instance: DungeonInstance, action: DungeonParsedAction) {
        if (action.isConsoleTarget()) {
            debug(instance, "音效动作目标为 ${action.target}，已忽略。")
            return
        }
        val name = requiredParam(instance, action, "name") ?: return
        val sound = findSound(name)
        if (sound == null) {
            sendToTarget(instance, action, "&c未知音效名称：$name")
            return
        }
        val volume = floatParam(instance, action, "volume", 1.0f)?.coerceAtLeast(0.0f) ?: return
        val pitch = floatParam(instance, action, "pitch", 1.0f)?.coerceAtLeast(0.0f) ?: return
        val pointRaw = action.param("point")
        val point = parsePoint(pointRaw, instance)
        if (pointRaw != null && point == null) {
            sendToTarget(instance, action, "&c音效坐标无效：$pointRaw")
            return
        }
        if (point != null) {
            val world = point.world
            if (world == null) {
                sendToTarget(instance, action, "&c音效坐标所在世界未加载。")
                return
            }
            world.playSound(point, sound, volume, pitch)
            return
        }
        onlinePlayers(instance).forEach { player ->
            player.playSound(player.location, sound, volume, pitch)
        }
    }

    private fun executeCommand(instance: DungeonInstance, action: DungeonParsedAction) {
        val rawCommand = requiredParam(instance, action, "command") ?: return
        val sender = action.param("sender")?.lowercase(Locale.ROOT) ?: "console"
        if (sender != "console" && sender != "player") {
            sendToTarget(instance, action, "&c未知命令发送者：$sender")
            return
        }
        if (action.isConsoleTarget()) {
            if (sender == "player") {
                sendToTarget(instance, action, "&c命令动作 sender=player 需要玩家目标。")
                return
            }
            dispatchConsoleCommand(rawCommand, instance, null)
            return
        }
        onlinePlayers(instance).forEach { player ->
            when (sender) {
                "console" -> dispatchConsoleCommand(rawCommand, instance, player)
                "player" -> dispatchPlayerCommand(rawCommand, instance, player)
            }
        }
    }

    private fun executeHeal(instance: DungeonInstance, action: DungeonParsedAction) {
        if (action.isConsoleTarget()) {
            debug(instance, "恢复动作目标为 ${action.target}，已忽略。")
            return
        }
        val health = booleanParam(action, "health", true)
        val food = booleanParam(action, "food", true)
        val clearEffect = booleanParam(action, "clear-effect", false)
        onlinePlayers(instance).forEach { player ->
            if (health) {
                val maxHealth = player.getAttribute(Attribute.MAX_HEALTH)?.value ?: 20.0
                player.health = maxHealth
            }
            if (food) {
                player.foodLevel = 20
                player.saturation = 20.0f
            }
            if (clearEffect) {
                player.activePotionEffects.forEach { effect -> player.removePotionEffect(effect.type) }
            }
        }
    }

    private fun executeEffect(instance: DungeonInstance, action: DungeonParsedAction) {
        if (action.isConsoleTarget()) {
            debug(instance, "药水效果动作目标为 ${action.target}，已忽略。")
            return
        }
        val name = requiredParam(instance, action, "name") ?: return
        val type = findPotionEffectType(name)
        if (type == null) {
            sendToTarget(instance, action, "&c未知药水效果：$name")
            return
        }
        val duration = intParam(instance, action, "duration", 200)?.coerceAtLeast(0) ?: return
        val amplifier = intParam(instance, action, "amplifier", 0)?.coerceAtLeast(0) ?: return
        val ambient = booleanParam(action, "ambient", false)
        val particles = booleanParam(action, "particles", true)
        val icon = booleanParam(action, "icon", true)
        val effect = PotionEffect(type, duration, amplifier, ambient, particles, icon)
        onlinePlayers(instance).forEach { player -> player.addPotionEffect(effect) }
    }

    private fun executeMove(instance: DungeonInstance, action: DungeonParsedAction) {
        if (action.isConsoleTarget()) {
            debug(instance, "移动动作目标为 ${action.target}，已忽略。")
            return
        }
        val x = doubleParam(instance, action, "x") ?: return
        val y = doubleParam(instance, action, "y") ?: return
        val z = doubleParam(instance, action, "z") ?: return
        val yaw = floatParam(instance, action, "yaw", 0.0f) ?: return
        val pitch = floatParam(instance, action, "pitch", 0.0f) ?: return
        val worldName = instance.worldName ?: instance.definition.mapWorld
        val world = Bukkit.getWorld(worldName)
        if (world == null) {
            sendToTarget(instance, action, "&c移动动作目标世界未加载：$worldName")
            return
        }
        val location = Location(world, x, y, z, yaw, pitch)
        onlinePlayers(instance).forEach { player -> player.teleport(location) }
    }

    private fun removeGroupMobs(instance: DungeonInstance, groupId: String): Int {
        val entityIds = instance.trackedMobs.values
            .filter { it.groupId == groupId }
            .map { it.entityId }
        entityIds.forEach { entityId ->
            val entity = Bukkit.getEntity(entityId)
            if (entity != null && !entity.isDead) {
                entity.remove()
            }
            instance.trackedMobs -= entityId
        }
        return entityIds.size
    }

    private fun onlinePlayers(instance: DungeonInstance): List<Player> {
        return instance.players.mapNotNull { uuid -> Bukkit.getPlayer(uuid) }
    }

    private fun sendToPlayers(instance: DungeonInstance, text: String) {
        onlinePlayers(instance).forEach { player -> Message.send(player, text) }
    }

    private fun sendToTarget(instance: DungeonInstance, action: DungeonParsedAction, text: String) {
        if (action.isConsoleTarget()) {
            Bukkit.getConsoleSender().sendMessage(Message.prefixed(text))
        } else {
            sendToPlayers(instance, text)
        }
    }

    private fun requiredParam(instance: DungeonInstance, action: DungeonParsedAction, key: String): String? {
        val value = action.param(key)
        if (value.isNullOrBlank()) {
            sendToTarget(instance, action, "&c脚本动作 ${'$'}${action.name} 缺少参数：$key")
            return null
        }
        return value
    }

    private fun intParam(instance: DungeonInstance, action: DungeonParsedAction, key: String, default: Int): Int? {
        val value = action.param(key) ?: return default
        val parsed = value.toIntOrNull()
        if (parsed == null) {
            sendToTarget(instance, action, "&c脚本动作 ${'$'}${action.name} 参数 $key 不是整数：$value")
            return null
        }
        return parsed
    }

    private fun doubleParam(instance: DungeonInstance, action: DungeonParsedAction, key: String): Double? {
        val value = action.param(key)
        if (value.isNullOrBlank()) {
            sendToTarget(instance, action, "&c脚本动作 ${'$'}${action.name} 缺少参数：$key")
            return null
        }
        val parsed = value.toDoubleOrNull()
        if (parsed == null) {
            sendToTarget(instance, action, "&c脚本动作 ${'$'}${action.name} 参数 $key 不是数字：$value")
            return null
        }
        return parsed
    }

    private fun floatParam(instance: DungeonInstance, action: DungeonParsedAction, key: String, default: Float): Float? {
        val value = action.param(key) ?: return default
        val parsed = value.toFloatOrNull()
        if (parsed == null) {
            sendToTarget(instance, action, "&c脚本动作 ${'$'}${action.name} 参数 $key 不是数字：$value")
            return null
        }
        return parsed
    }

    private fun booleanParam(action: DungeonParsedAction, key: String, default: Boolean): Boolean {
        return action.param(key).toBooleanOrDefault(default)
    }

    private fun parsePoint(raw: String?, instance: DungeonInstance): Location? {
        if (raw.isNullOrBlank()) {
            return null
        }
        val parts = raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size != 3) {
            return null
        }
        val x = parts[0].toDoubleOrNull() ?: return null
        val y = parts[1].toDoubleOrNull() ?: return null
        val z = parts[2].toDoubleOrNull() ?: return null
        val worldName = instance.worldName ?: instance.definition.mapWorld
        val world = Bukkit.getWorld(worldName) ?: return null
        return Location(world, x, y, z)
    }

    private fun dispatchConsoleCommand(rawCommand: String, instance: DungeonInstance, player: Player?) {
        val command = normalizeCommand(applyPlaceholders(rawCommand, instance, player))
        if (command.isBlank()) {
            return
        }
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), Message.color(command))
    }

    private fun dispatchPlayerCommand(rawCommand: String, instance: DungeonInstance, player: Player) {
        val command = normalizeCommand(applyPlaceholders(rawCommand, instance, player))
        if (command.isBlank()) {
            return
        }
        player.performCommand(Message.color(command))
    }

    private fun normalizeCommand(command: String): String {
        return command.trim().removePrefix("/")
    }

    private fun applyPlaceholders(raw: String, instance: DungeonInstance, player: Player?): String {
        return raw
            .replace("<player>", player?.name.orEmpty())
            .replace("<player:name>", player?.name.orEmpty())
            .replace("<player:uuid>", player?.uniqueId?.toString().orEmpty())
            .replace("<dungeon>", instance.definition.id)
            .replace("<dungeon:name>", instance.definition.displayName)
            .replace("<instance>", instance.id)
            .replace("<time>", instance.elapsedSeconds().toString())
    }

    @Suppress("DEPRECATION")
    private fun findSound(raw: String): Sound? {
        val lowerName = raw.lowercase(Locale.ROOT)
        val candidates = listOf(raw, lowerName, lowerName.replace('_', '.'))
        return candidates.asSequence().mapNotNull { name -> Registry.SOUNDS.match(name) }.firstOrNull()
            ?: runCatching { Sound.valueOf(raw.uppercase(Locale.ROOT)) }.getOrNull()
    }

    @Suppress("DEPRECATION")
    private fun findPotionEffectType(raw: String): PotionEffectType? {
        val name = raw.substringAfter(':').uppercase(Locale.ROOT)
        return PotionEffectType.getByName(name)
    }

    private fun debug(instance: DungeonInstance, message: String) {
        if (SoulDungeonSettings.debug) {
            Bukkit.getConsoleSender().sendMessage(Message.prefixed("&7[Monster:${instance.id}] $message"))
        }
    }

    private fun DungeonInstance.findGroup(groupId: String): DungeonMonsterGroupDefinition? {
        return definition.monsterGroups[groupId]
            ?: definition.monsterGroups.values.firstOrNull { it.id.equals(groupId, ignoreCase = true) }
    }

    private fun DungeonInstance.findScript(scriptId: String): List<DungeonParsedAction>? {
        return definition.scripts[scriptId]
            ?: definition.scripts.entries.firstOrNull { it.key.equals(scriptId, ignoreCase = true) }?.value
    }

    private fun DungeonParsedAction.isConsoleTarget(): Boolean {
        return target == "system" || target == "console"
    }

    private fun DungeonMonsterKillCondition.currentKills(counts: Map<String, Int>): Int {
        return if (any) {
            normalizedMobNames.sumOf { mobName -> counts[mobName] ?: 0 }
        } else {
            counts[normalizedMobName] ?: 0
        }
    }

    private fun DungeonMonsterKillCondition.isCompleted(counts: Map<String, Int>): Boolean {
        return currentKills(counts) >= amount
    }

    private fun Set<String>.joinToStringOrNone(): String {
        return if (isEmpty()) "无" else joinToString(", ")
    }

    private fun String?.toBooleanOrDefault(default: Boolean): Boolean {
        return when {
            this == null -> default
            equals("true", ignoreCase = true) -> true
            equals("yes", ignoreCase = true) -> true
            equals("on", ignoreCase = true) -> true
            equals("false", ignoreCase = true) -> false
            equals("no", ignoreCase = true) -> false
            equals("off", ignoreCase = true) -> false
            else -> default
        }
    }
}
