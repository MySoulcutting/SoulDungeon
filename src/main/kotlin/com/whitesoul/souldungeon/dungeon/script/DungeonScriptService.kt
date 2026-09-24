package com.whitesoul.souldungeon.dungeon.script

import com.whitesoul.souldungeon.config.SoulDungeonSettings
import com.whitesoul.souldungeon.dungeon.model.DungeonEndReason
import com.whitesoul.souldungeon.dungeon.model.DungeonInstance
import com.whitesoul.souldungeon.dungeon.model.DungeonOperationResult
import com.whitesoul.souldungeon.dungeon.model.DungeonState
import com.whitesoul.souldungeon.dungeon.service.DungeonMonsterService
import com.whitesoul.souldungeon.dungeon.service.DungeonRuntime
import com.whitesoul.souldungeon.hook.VaultEconomyHook
import com.whitesoul.souldungeon.util.Message
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Registry
import org.bukkit.Sound
import org.bukkit.attribute.Attribute
import org.bukkit.entity.Player
import org.bukkit.potion.PotionEffect
import org.bukkit.potion.PotionEffectType
import taboolib.common.platform.function.submit
import taboolib.platform.util.sendActionBar
import java.util.Locale

/**
 * 脚本动作执行服务。所有 ActionScript 动作统一在此分发，
 * 动作参数在执行前会经过 [DungeonPlaceholderService] 占位符解析。
 *
 * @param trigger 触发者（交互/击杀场景下的 @self 目标），可为空。
 */
object DungeonScriptService {

    val supportedActions: Set<String> = setOf(
        "message",
        "end",
        "delay",
        "title",
        "sound",
        "command",
        "heal",
        "effect",
        "move",
        "teleport",
        "script",
        "reward",
        "data",
        "task",
        "interact",
        "obstacle",
        "block",
        "condition",
        "give-item",
        "exp",
        "money",
        "stage",
    )

    fun execute(
        instance: DungeonInstance,
        actions: List<DungeonParsedAction>,
        trigger: Player? = null,
        targetPlayer: Player? = null,
    ) {
        actions.forEach { raw ->
            if (instance.state != DungeonState.RUNNING) {
                return
            }
            val action = withPlaceholders(raw, instance, trigger)
            if (instance.state != DungeonState.RUNNING) {
                return
            }
            when (action.name) {
                "message" -> executeMessage(instance, action, trigger, targetPlayer)
                "end" -> executeEnd(instance, action)
                "delay" -> executeDelay(instance, action, trigger, targetPlayer)
                "title" -> executeTitle(instance, action, trigger, targetPlayer)
                "sound" -> executeSound(instance, action, trigger, targetPlayer)
                "command" -> executeCommand(instance, action, trigger, targetPlayer)
                "heal" -> executeHeal(instance, action, trigger, targetPlayer)
                "effect" -> executeEffect(instance, action, trigger, targetPlayer)
                "move", "teleport" -> executeMove(instance, action, trigger, targetPlayer)
                "script" -> executeScript(instance, action, trigger, targetPlayer)
                "reward" -> executeReward(instance, action, trigger, targetPlayer)
                "data" -> executeData(instance, action, trigger)
                "task" -> executeTask(instance, action)
                "interact" -> executeInteract(instance, action)
                "obstacle" -> executeObstacle(instance, action)
                "block" -> executeBlock(instance, action)
                "condition" -> executeCondition(instance, action, trigger, targetPlayer)
                "give-item" -> executeGiveItem(instance, action, trigger, targetPlayer)
                "exp" -> executeExp(instance, action, trigger, targetPlayer)
                "money" -> executeMoney(instance, action, trigger, targetPlayer)
                "stage" -> executeStage(instance, action)
                else -> debug(instance, "忽略未知脚本动作：${'$'}${action.name}")
            }
        }
    }

    /**
     * 副本启动条件检查。返回 null 表示通过，否则返回失败提示。
     */
    fun checkStartCondition(player: Player, action: DungeonParsedAction): String? {
        return when (action.name) {
            "permission" -> {
                val node = action.param("node")
                    ?: return "条件 ${'$'}permission 缺少参数：node"
                if (player.hasPermission(node)) {
                    null
                } else {
                    action.param("message") ?: "你没有挑战该副本的权限。"
                }
            }
            "team" -> {
                val min = action.param("min")?.toIntOrNull() ?: 1
                val max = action.param("max")?.toIntOrNull() ?: Int.MAX_VALUE
                val size = DungeonRuntime.teamSize(player)
                if (size in min..max) {
                    null
                } else {
                    action.param("message") ?: "队伍人数需要 $min~$max 人。"
                }
            }
            "item" -> {
                val materialName = action.param("material") ?: action.param("name")
                    ?: return "条件 ${'$'}item 缺少参数：material"
                val material = runCatching { org.bukkit.Material.valueOf(materialName.uppercase(Locale.ROOT)) }
                    .getOrElse { return "条件 ${'$'}item 未知物品：$materialName" }
                val amount = action.param("amount")?.toIntOrNull() ?: 1
                if (player.inventory.containsAtLeast(org.bukkit.inventory.ItemStack(material), amount)) {
                    null
                } else {
                    action.param("message") ?: "你没有进入副本所需的物品。"
                }
            }
            "level" -> {
                val min = action.param("min")?.toIntOrNull() ?: return "条件 ${'$'}level 缺少参数：min"
                if (player.level >= min) {
                    null
                } else {
                    action.param("message") ?: "你的等级不足 $min 级。"
                }
            }
            else -> "暂不支持的启动条件动作：${'$'}${action.name}"
        }
    }

    private fun withPlaceholders(action: DungeonParsedAction, instance: DungeonInstance, trigger: Player?): DungeonParsedAction {
        if (action.params.isEmpty() || action.params.values.none { it.contains('<') }) {
            return action
        }
        // 只解析与玩家无关的占位符；player/self/item 留给逐玩家阶段，
        // 否则 @player 动作会把 <player> 全部替换成同一个触发者。
        return action.copy(params = action.params.mapValues { (_, value) ->
            DungeonPlaceholderService.parseGlobal(value, instance)
        })
    }

    private fun executeMessage(instance: DungeonInstance, action: DungeonParsedAction, trigger: Player?, targetPlayer: Player?) {
        val text = action.param("text") ?: return
        val type = action.param("type")?.lowercase(Locale.ROOT) ?: "text"
        if (action.isConsoleTarget()) {
            Bukkit.getConsoleSender().sendMessage(Message.prefixed(text))
            return
        }
        targets(instance, action, trigger, targetPlayer).forEach { player ->
            val resolved = DungeonPlaceholderService.parseLegacy(text, instance, player)
            when (type) {
                "text" -> Message.send(player, resolved)
                "action", "actionbar" -> player.sendActionBar(Message.color(resolved))
                "bar" -> {
                    val title = resolved.substringBefore('|')
                    val subtitle = resolved.substringAfter('|', "")
                    player.sendTitle(Message.color(title), Message.color(subtitle), 10, 60, 20)
                }
                else -> Message.send(player, resolved)
            }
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
            endNow(instance, reason, action)
            return
        }
        val task = submit(delay = delay) {
            instance.scheduledScriptTasks.remove(this)
            if (instance.state != DungeonState.RUNNING) {
                return@submit
            }
            endNow(instance, reason, action)
        }
        instance.scheduledScriptTasks += task
        debug(instance, "副本结束动作已延迟 $delay tick 执行。")
    }

    private fun endNow(instance: DungeonInstance, reason: DungeonEndReason, action: DungeonParsedAction) {
        action.param("text")?.takeIf { it.isNotBlank() }?.let { sendToPlayers(instance, it) }
        DungeonRuntime.end(instance, reason)
    }

    private fun executeDelay(instance: DungeonInstance, action: DungeonParsedAction, trigger: Player?, targetPlayer: Player?) {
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
            execute(instance, delayedScript, trigger, targetPlayer)
        }
        instance.scheduledScriptTasks += task
    }

    private fun executeTitle(instance: DungeonInstance, action: DungeonParsedAction, trigger: Player?, targetPlayer: Player?) {
        if (action.isConsoleTarget()) {
            debug(instance, "标题动作目标为 ${action.target}，已忽略。")
            return
        }
        val title = Message.color(action.param("title") ?: "")
        val subtitle = Message.color(action.param("subtitle") ?: "")
        val fadeIn = intParam(instance, action, "fadein", 10)?.coerceAtLeast(0) ?: return
        val stay = intParam(instance, action, "stay", 60)?.coerceAtLeast(0) ?: return
        val fadeOut = intParam(instance, action, "fadeout", 20)?.coerceAtLeast(0) ?: return
        targets(instance, action, trigger, targetPlayer).forEach { player ->
            val resolvedTitle = Message.color(DungeonPlaceholderService.parseLegacy(title, instance, player))
            val resolvedSubtitle = Message.color(DungeonPlaceholderService.parseLegacy(subtitle, instance, player))
            player.sendTitle(resolvedTitle, resolvedSubtitle, fadeIn, stay, fadeOut)
        }
    }

    private fun executeSound(instance: DungeonInstance, action: DungeonParsedAction, trigger: Player?, targetPlayer: Player?) {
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
        targets(instance, action, trigger, targetPlayer).forEach { player ->
            player.playSound(player.location, sound, volume, pitch)
        }
    }

    private fun executeCommand(instance: DungeonInstance, action: DungeonParsedAction, trigger: Player?, targetPlayer: Player?) {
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
            dispatchConsoleCommand(rawCommand, instance, targetPlayer)
            return
        }
        targets(instance, action, trigger, targetPlayer).forEach { player ->
            when (sender) {
                "console" -> dispatchConsoleCommand(rawCommand, instance, player)
                "player" -> dispatchPlayerCommand(rawCommand, instance, player)
            }
        }
    }

    private fun executeHeal(instance: DungeonInstance, action: DungeonParsedAction, trigger: Player?, targetPlayer: Player?) {
        if (action.isConsoleTarget()) {
            debug(instance, "恢复动作目标为 ${action.target}，已忽略。")
            return
        }
        val health = booleanParam(action, "health", true)
        val food = booleanParam(action, "food", true)
        val clearEffect = booleanParam(action, "clear-effect", false)
        targets(instance, action, trigger, targetPlayer).forEach { player ->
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

    private fun executeEffect(instance: DungeonInstance, action: DungeonParsedAction, trigger: Player?, targetPlayer: Player?) {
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
        targets(instance, action, trigger, targetPlayer).forEach { player -> player.addPotionEffect(effect) }
    }

    private fun executeMove(instance: DungeonInstance, action: DungeonParsedAction, trigger: Player?, targetPlayer: Player?) {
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
        targets(instance, action, trigger, targetPlayer).forEach { player -> player.teleport(location) }
    }

    private fun executeScript(instance: DungeonInstance, action: DungeonParsedAction, trigger: Player?, targetPlayer: Player?) {
        val scriptId = requiredParam(instance, action, "name") ?: return
        val script = instance.findScript(scriptId)
        if (script == null) {
            sendToTarget(instance, action, "&c找不到脚本组：$scriptId")
            return
        }
        executeGuarded(instance, "script:${scriptId.lowercase(Locale.ROOT)}", action) {
            execute(instance, script, trigger, targetPlayer)
        }
    }

    private fun executeReward(instance: DungeonInstance, action: DungeonParsedAction, trigger: Player?, targetPlayer: Player?) {
        val groupId = requiredParam(instance, action, "group") ?: "default"
        val firstOnly = booleanParam(action, "first", false)
        val dailyOnly = booleanParam(action, "daily", false)
        val recipients = targets(instance, action, trigger, targetPlayer)
        recipients.forEach { player ->
            val records = com.whitesoul.souldungeon.dungeon.service.DungeonRecordService
            if (firstOnly && !records.isFirstClear(player.uniqueId, instance.definition.id)) {
                debug(instance, "奖励组 $groupId 对 ${player.name} 已非首通，跳过。")
                return@forEach
            }
            if (dailyOnly && records.dailyUsed(player.uniqueId, instance.definition.id) > 1) {
                debug(instance, "奖励组 $groupId 对 ${player.name} 今日已领取，跳过。")
                return@forEach
            }

            val event = com.whitesoul.souldungeon.dungeon.event.DungeonRewardEvent(instance, groupId, player)
            org.bukkit.Bukkit.getPluginManager().callEvent(event)
            if (event.isCancelled) {
                return@forEach
            }
            val rewards = instance.definition.rewardGroups[event.groupId]
                ?: instance.definition.rewardGroups.entries.firstOrNull { it.key.equals(event.groupId, ignoreCase = true) }?.value
            if (rewards == null) {
                Message.send(player, "&c找不到奖励组：${event.groupId}（请检查 option.yml 的 rewards）")
                return@forEach
            }
            debug(instance, "对 ${player.name} 发放奖励组：${event.groupId}")
            executeGuarded(
                instance,
                "reward:${event.groupId.lowercase(Locale.ROOT)}:${player.uniqueId}",
                action,
            ) {
                execute(instance, rewards, player, player)
            }
        }
    }

    private fun executeData(instance: DungeonInstance, action: DungeonParsedAction, trigger: Player?) {
        val key = requiredParam(instance, action, "key")?.lowercase(Locale.ROOT) ?: return
        val operation = action.param("operation")?.lowercase(Locale.ROOT) ?: "set"
        when (operation) {
            "set" -> {
                val value = action.param("value").orEmpty()
                instance.variables[key] = value
                debug(instance, "设置副本变量：$key = $value")
            }
            "remove", "delete" -> {
                instance.variables.remove(key)
                debug(instance, "移除副本变量：$key")
            }
            else -> sendToTarget(instance, action, "&c未知变量操作：$operation")
        }
    }

    private fun executeTask(instance: DungeonInstance, action: DungeonParsedAction) {
        val taskId = requiredParam(instance, action, "name") ?: return
        val operation = action.param("operation")?.lowercase(Locale.ROOT) ?: "start"
        val result = when (operation) {
            "start" -> com.whitesoul.souldungeon.dungeon.service.DungeonTaskService.startTask(instance, taskId)
            "stop" -> com.whitesoul.souldungeon.dungeon.service.DungeonTaskService.stopTask(instance, taskId)
            "restart" -> {
                com.whitesoul.souldungeon.dungeon.service.DungeonTaskService.stopTask(instance, taskId)
                com.whitesoul.souldungeon.dungeon.service.DungeonTaskService.startTask(instance, taskId)
            }
            else -> DungeonOperationResult.failure("未知任务操作：$operation")
        }
        if (!result.success) {
            sendToTarget(instance, action, "&c任务动作执行失败：${result.message}")
        }
    }

    private fun executeInteract(instance: DungeonInstance, action: DungeonParsedAction) {
        val name = requiredParam(instance, action, "name") ?: return
        val operation = action.param("operation")?.lowercase(Locale.ROOT) ?: "start"
        val result = when (operation) {
            "start" -> com.whitesoul.souldungeon.dungeon.service.DungeonInteractService.startInteract(instance, name)
            "stop" -> com.whitesoul.souldungeon.dungeon.service.DungeonInteractService.stopInteract(instance, name)
            else -> DungeonOperationResult.failure("未知交互操作：$operation")
        }
        if (!result.success) {
            sendToTarget(instance, action, "&c交互动作执行失败：${result.message}")
        }
    }

    private fun executeObstacle(instance: DungeonInstance, action: DungeonParsedAction) {
        val groupId = requiredParam(instance, action, "group") ?: return
        val operation = action.param("operation")?.lowercase(Locale.ROOT) ?: "delete"
        val result = when (operation) {
            "delete", "clear" -> com.whitesoul.souldungeon.dungeon.service.DungeonObstacleService.delete(instance, groupId)
            "restore", "reset" -> com.whitesoul.souldungeon.dungeon.service.DungeonObstacleService.restore(instance, groupId)
            else -> DungeonOperationResult.failure("未知障碍组操作：$operation")
        }
        if (!result.success) {
            sendToTarget(instance, action, "&c障碍组动作执行失败：${result.message}")
        }
    }

    private fun executeBlock(instance: DungeonInstance, action: DungeonParsedAction) {
        val locationRaw = requiredParam(instance, action, "location") ?: return
        val parts = locationRaw.split(',').map { it.trim() }
        if (parts.size != 3) {
            sendToTarget(instance, action, "&c方块坐标无效：$locationRaw")
            return
        }
        val x = parts[0].toIntOrNull()
        val y = parts[1].toIntOrNull()
        val z = parts[2].toIntOrNull()
        if (x == null || y == null || z == null) {
            sendToTarget(instance, action, "&c方块坐标无效：$locationRaw")
            return
        }
        val materialName = action.param("material") ?: action.param("type") ?: "AIR"
        val material = runCatching { org.bukkit.Material.valueOf(materialName.uppercase(Locale.ROOT)) }.getOrNull()
        if (material == null) {
            sendToTarget(instance, action, "&c未知方块类型：$materialName")
            return
        }
        val result = com.whitesoul.souldungeon.dungeon.service.DungeonObstacleService.setBlock(instance, x, y, z, material)
        if (!result.success) {
            sendToTarget(instance, action, "&c方块动作执行失败：${result.message}")
        }
    }

    /**
     * 条件动作：评估一个条件表达式，成立时执行 then 脚本组，否则执行 else 脚本组（可选）。
     * 例：$condition{type=area;area=boss_room;player-size=>0;then=boss_start} @system
     */
    private fun executeCondition(instance: DungeonInstance, action: DungeonParsedAction, trigger: Player?, targetPlayer: Player?) {
        val type = action.param("type")?.lowercase(Locale.ROOT)
            ?: action.param("condition")?.lowercase(Locale.ROOT)
            ?: run {
                sendToTarget(instance, action, "&c条件动作缺少参数：type")
                return
            }
        val conditionAction = DungeonParsedAction(
            name = type,
            params = action.params,
            target = "system",
            area = action.area,
            raw = action.raw,
        )
        val passed = DungeonConditionService.evaluate(instance, conditionAction, trigger)
        debug(instance, "条件 $type 判定：$passed")
        val nextScript = if (passed) action.param("then") else action.param("else")
        if (nextScript.isNullOrBlank()) {
            return
        }
        val script = instance.findScript(nextScript)
        if (script == null) {
            sendToTarget(instance, action, "&c找不到脚本组：$nextScript")
            return
        }
        execute(instance, script, trigger, targetPlayer)
    }

    private fun executeGiveItem(instance: DungeonInstance, action: DungeonParsedAction, trigger: Player?, targetPlayer: Player?) {
        if (action.isConsoleTarget()) {
            debug(instance, "给予物品动作目标为 ${action.target}，已忽略。")
            return
        }
        val materialName = requiredParam(instance, action, "material") ?: return
        val material = runCatching { org.bukkit.Material.valueOf(materialName.uppercase(Locale.ROOT)) }.getOrNull()
        if (material == null || material.isAir) {
            sendToTarget(instance, action, "&c未知物品类型：$materialName")
            return
        }
        val amount = intParam(instance, action, "amount", 1)?.coerceAtLeast(1) ?: return
        val display = action.param("name")
        val lore = action.param("lore")?.split('|')?.map { Message.color(it) }.orEmpty()
        targets(instance, action, trigger, targetPlayer).forEach { player ->
            val item = org.bukkit.inventory.ItemStack(material, amount)
            val meta = item.itemMeta ?: return@forEach
            if (!display.isNullOrBlank()) {
                meta.setDisplayName(Message.color(display))
            }
            if (lore.isNotEmpty()) {
                meta.lore = lore
            }
            item.itemMeta = meta
            player.inventory.addItem(item).values.forEach { leftover ->
                player.world.dropItemNaturally(player.location, leftover)
            }
        }
    }

    private fun executeExp(instance: DungeonInstance, action: DungeonParsedAction, trigger: Player?, targetPlayer: Player?) {
        if (action.isConsoleTarget()) {
            debug(instance, "经验动作目标为 ${action.target}，已忽略。")
            return
        }
        val amount = intParam(instance, action, "amount", 0) ?: return
        if (amount == 0) {
            return
        }
        targets(instance, action, trigger, targetPlayer).forEach { player -> player.giveExp(amount) }
    }

    private fun executeMoney(instance: DungeonInstance, action: DungeonParsedAction, trigger: Player?, targetPlayer: Player?) {
        if (action.isConsoleTarget()) {
            debug(instance, "经济动作目标为 ${action.target}，已忽略。")
            return
        }
        val amount = doubleParam(instance, action, "amount") ?: return
        targets(instance, action, trigger, targetPlayer).forEach { player ->
            val result = VaultEconomyHook.deposit(player, amount)
            if (!result) {
                sendToTarget(instance, action, "&c经济动作失败：未安装 Vault 或经济插件不可用。")
            }
        }
    }

    /**
     * 切换阶段。clear-mobs 可选 stage（清理当前阶段的怪物）/ all（清理全部），默认不清理；
     * 清理发生在进入下一阶段之前。
     */
    private fun executeStage(instance: DungeonInstance, action: DungeonParsedAction) {
        val next = requiredParam(instance, action, "next") ?: return
        when (action.param("clear-mobs")?.lowercase(Locale.ROOT)) {
            null, "false", "none" -> Unit
            "stage", "true" -> instance.currentStage?.let { stageId ->
                com.whitesoul.souldungeon.dungeon.service.DungeonMonsterService.clearStageMobs(instance, stageId)
            }
            "all" -> com.whitesoul.souldungeon.dungeon.service.DungeonMonsterService.clearAllMobs(instance)
            else -> {
                sendToTarget(instance, action, "&c未知的 clear-mobs 取值：${action.param("clear-mobs")}，可用 stage/all")
                return
            }
        }
        val result = com.whitesoul.souldungeon.dungeon.service.DungeonStageService.enterStage(instance, next)
        if (!result.success) {
            sendToTarget(instance, action, "&c阶段动作执行失败：${result.message}")
        }
    }

    // ---------- 通用工具 ----------

    /**
     * 根据动作目标与区域限制计算实际作用的玩家列表。
     */
    fun targets(instance: DungeonInstance, action: DungeonParsedAction, trigger: Player?, targetPlayer: Player? = null): List<Player> {
        val players = if (targetPlayer != null) {
            if (targetPlayer.isOnline && targetPlayer.uniqueId in instance.players) listOf(targetPlayer) else emptyList()
        } else {
            when (action.target) {
                null, "player", "dungeon" -> onlinePlayers(instance)
                "self" -> if (trigger != null && trigger.uniqueId in instance.players) listOf(trigger) else emptyList()
                "system", "console" -> emptyList()
                else -> {
                    debug(instance, "脚本使用了未知目标 @${action.target}，已拒绝选择玩家。")
                    emptyList()
                }
            }
        }
        val areaId = action.area ?: return players
        val area = instance.definition.areas[areaId]
            ?: instance.definition.areas.entries.firstOrNull { it.key.equals(areaId, ignoreCase = true) }?.value
        if (area == null) {
            debug(instance, "脚本引用了未定义的区域：$areaId，已拒绝选择玩家。")
            return emptyList()
        }
        return players.filter { it.location.world?.name == (instance.worldName ?: instance.definition.mapWorld) && area.contains(it.location) }
    }

    fun onlinePlayers(instance: DungeonInstance): List<Player> {
        return instance.players.mapNotNull { uuid -> Bukkit.getPlayer(uuid) }
    }

    fun sendToPlayers(instance: DungeonInstance, text: String) {
        onlinePlayers(instance).forEach { player -> Message.send(player, text) }
    }

    fun sendToTarget(instance: DungeonInstance, action: DungeonParsedAction, text: String) {
        if (action.isConsoleTarget()) {
            Bukkit.getConsoleSender().sendMessage(Message.prefixed(text))
        } else {
            sendToPlayers(instance, text)
        }
    }

    fun requiredParam(instance: DungeonInstance, action: DungeonParsedAction, key: String): String? {
        val value = action.param(key)
        if (value.isNullOrBlank()) {
            sendToTarget(instance, action, "&c脚本动作 ${'$'}${action.name} 缺少参数：$key")
            return null
        }
        return value
    }

    fun intParam(instance: DungeonInstance, action: DungeonParsedAction, key: String, default: Int): Int? {
        val value = action.param(key) ?: return default
        val parsed = value.toIntOrNull()
        if (parsed == null) {
            sendToTarget(instance, action, "&c脚本动作 ${'$'}${action.name} 参数 $key 不是整数：$value")
            return null
        }
        return parsed
    }

    fun doubleParam(instance: DungeonInstance, action: DungeonParsedAction, key: String): Double? {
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

    fun floatParam(instance: DungeonInstance, action: DungeonParsedAction, key: String, default: Float): Float? {
        val value = action.param(key) ?: return default
        val parsed = value.toFloatOrNull()
        if (parsed == null) {
            sendToTarget(instance, action, "&c脚本动作 ${'$'}${action.name} 参数 $key 不是数字：$value")
            return null
        }
        return parsed
    }

    fun booleanParam(action: DungeonParsedAction, key: String, default: Boolean): Boolean {
        return action.param(key).toBooleanOrDefault(default)
    }

    fun parsePoint(raw: String?, instance: DungeonInstance): Location? {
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
        val command = normalizeCommand(DungeonPlaceholderService.parseLegacy(rawCommand, instance, player))
        if (command.isBlank()) {
            return
        }
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), Message.color(command))
    }

    private fun dispatchPlayerCommand(rawCommand: String, instance: DungeonInstance, player: Player) {
        val command = normalizeCommand(DungeonPlaceholderService.parseLegacy(rawCommand, instance, player))
        if (command.isBlank()) {
            return
        }
        player.performCommand(Message.color(command))
    }

    private fun normalizeCommand(command: String): String {
        return command.trim().removePrefix("/")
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

    fun debug(instance: DungeonInstance, message: String) {
        if (SoulDungeonSettings.debug) {
            Bukkit.getConsoleSender().sendMessage(Message.prefixed("&7[Script:${instance.id}] $message"))
        }
    }

    private inline fun executeGuarded(
        instance: DungeonInstance,
        key: String,
        action: DungeonParsedAction,
        block: () -> Unit,
    ) {
        if (key in instance.scriptExecutionStack) {
            sendToTarget(instance, action, "&c检测到递归脚本调用，已中止：$key")
            debug(instance, "检测到递归脚本调用：${(instance.scriptExecutionStack + key).joinToString(" -> ")}")
            return
        }
        if (instance.scriptExecutionStack.size >= MAX_SCRIPT_CALL_DEPTH) {
            sendToTarget(instance, action, "&c脚本调用层级超过 $MAX_SCRIPT_CALL_DEPTH，已中止。")
            return
        }
        instance.scriptExecutionStack += key
        try {
            block()
        } finally {
            instance.scriptExecutionStack.removeAt(instance.scriptExecutionStack.lastIndex)
        }
    }

    private const val MAX_SCRIPT_CALL_DEPTH = 32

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

fun DungeonInstance.findScript(scriptId: String): List<DungeonParsedAction>? {
    return definition.scripts[scriptId]
        ?: definition.scripts.entries.firstOrNull { it.key.equals(scriptId, ignoreCase = true) }?.value
}

private fun DungeonParsedAction.isConsoleTarget(): Boolean {
    return target == "system" || target == "console"
}
