package com.whitesoul.souldungeon.dungeon.script

import com.whitesoul.souldungeon.config.SoulDungeonSettings
import com.whitesoul.souldungeon.dungeon.model.DungeonInstance
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import java.util.Locale

/**
 * 地牢占位符系统，对标 DungeonPlus 的 DungeonPlaceholder。
 *
 * 格式：`<头:参数1 *参数2 *参数3>`，参数之间使用 " *"（空格加星号）分隔。
 * 除脚本动作外，所有脚本文本在执行前都会经过 [parse]，即“每一行脚本都可以使用占位符”。
 *
 * 第三方可以通过 [register] 注册自定义占位符头。
 */
object DungeonPlaceholderService {

    private val pattern = Regex("<([A-Za-z0-9_]+):([^<>]*)>")
    private val placeholders = linkedMapOf<String, DungeonPlaceholder>()

    val heads: List<String>
        get() = placeholders.keys.toList()

    fun register(head: String, placeholder: DungeonPlaceholder) {
        placeholders[head.lowercase(Locale.ROOT)] = placeholder
    }

    fun unregister(head: String) {
        placeholders.remove(head.lowercase(Locale.ROOT))
    }

    init {
        register("player", PlayerPlaceholder)
        register("self", SelfPlaceholder)
        register("dungeon", DungeonPlaceholderHead)
        register("instance", InstancePlaceholder)
        register("data", DataPlaceholder)
        register("random", RandomPlaceholder)
        register("time", TimePlaceholder)
        register("area", AreaPlaceholder)
        register("mob", MobPlaceholder)
        register("team", TeamPlaceholder)
        register("if", IfPlaceholder)
        register("item", ItemPlaceholder)
    }

    /**
     * 解析文本中的全部占位符。未注册的头或解析失败时保留原文。
     */
    fun parse(text: String, instance: DungeonInstance?, trigger: Player?): String {
        if (!text.contains('<')) {
            return text
        }
        return parseInternal(text, instance, trigger, globalOnly = false)
    }

    /**
     * 只解析与玩家无关的占位符（dungeon/data/random/area/mob/team 等）。
     * 玩家相关的头（player/self）留给逐玩家执行的阶段处理，
     * 避免 @player 动作把 <player> 全部解析成同一个触发者。
     */
    fun parseGlobal(text: String, instance: DungeonInstance?): String {
        if (!text.contains('<')) {
            return text
        }
        return parseInternal(text, instance, null, globalOnly = true)
    }

    private fun parseInternal(text: String, instance: DungeonInstance?, trigger: Player?, globalOnly: Boolean): String {
        var result = text
        // 嵌套占位符（如 <if:<data:x>==1 *是 *否>）：先解析内层再解析外层，最多迭代 3 次。
        repeat(3) {
            val next = result.replace(pattern) { match ->
                val head = match.groupValues[1].lowercase(Locale.ROOT)
                val params = splitParams(match.groupValues[2])
                val placeholder = placeholders[head]
                when {
                    placeholder == null || instance == null -> match.value
                    globalOnly && placeholder.playerScoped -> match.value
                    else -> runCatching { placeholder.onRequest(instance, params, trigger) }.getOrNull() ?: match.value
                }
            }
            if (next == result) {
                return result
            }
            result = next
        }
        return result
    }

    /**
     * 兼容旧版无参数占位符：<player>、<dungeon>、<instance>、<time>。
     */
    fun parseLegacy(text: String, instance: DungeonInstance?, player: Player?): String {
        if (!text.contains('<')) {
            return text
        }
        var result = text
            .replace("<player>", player?.name.orEmpty())
            .replace("<dungeon>", instance?.definition?.id.orEmpty())
            .replace("<instance>", instance?.id.orEmpty())
            .replace("<time>", instance?.elapsedSeconds()?.toString().orEmpty())
        result = parse(result, instance, player)
        return result
    }

    fun splitParams(raw: String): List<String> {
        if (raw.isBlank()) {
            return emptyList()
        }
        return raw.split(" *")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }

    private object PlayerPlaceholder : DungeonPlaceholder {

        override val playerScoped: Boolean = true

        override fun onRequest(instance: DungeonInstance, params: List<String>, trigger: Player?): String? {
            val player = trigger ?: return null
            return when (params.getOrNull(0)?.lowercase(Locale.ROOT)) {
                null, "name" -> player.name
                "uuid" -> player.uniqueId.toString()
                "level" -> player.level.toString()
                "health" -> String.format(Locale.ROOT, "%.1f", player.health)
                "food" -> player.foodLevel.toString()
                "world" -> player.world.name
                "x" -> String.format(Locale.ROOT, "%.1f", player.location.x)
                "y" -> String.format(Locale.ROOT, "%.1f", player.location.y)
                "z" -> String.format(Locale.ROOT, "%.1f", player.location.z)
                "gamemode" -> player.gameMode.name
                else -> null
            }
        }
    }

    private object SelfPlaceholder : DungeonPlaceholder {

        override val playerScoped: Boolean = true

        override fun onRequest(instance: DungeonInstance, params: List<String>, trigger: Player?): String? {
            val player = trigger ?: instance.players.firstNotNullOfOrNull { Bukkit.getPlayer(it) }
            return when (params.getOrNull(0)?.lowercase(Locale.ROOT)) {
                null, "player-name" -> player?.name
                "player-uuid" -> player?.uniqueId?.toString()
                "health" -> player?.let { String.format(Locale.ROOT, "%.1f", it.health) }
                "world" -> player?.world?.name
                else -> null
            }
        }
    }

    private object DungeonPlaceholderHead : DungeonPlaceholder {

        override fun onRequest(instance: DungeonInstance, params: List<String>, trigger: Player?): String? {
            return when (params.getOrNull(0)?.lowercase(Locale.ROOT)) {
                null, "id" -> instance.definition.id
                "name" -> instance.definition.displayName
                "time" -> instance.elapsedSeconds().toString()
                "players" -> instance.players.size.toString()
                "world" -> instance.worldName ?: instance.definition.mapWorld
                else -> null
            }
        }
    }

    private object InstancePlaceholder : DungeonPlaceholder {

        override fun onRequest(instance: DungeonInstance, params: List<String>, trigger: Player?): String? {
            return when (params.getOrNull(0)?.lowercase(Locale.ROOT)) {
                null, "id" -> instance.id
                "world" -> instance.worldName ?: instance.definition.mapWorld
                "time" -> instance.elapsedSeconds().toString()
                else -> null
            }
        }
    }

    private object DataPlaceholder : DungeonPlaceholder {

        override fun onRequest(instance: DungeonInstance, params: List<String>, trigger: Player?): String? {
            val key = params.firstOrNull() ?: return null
            return instance.variables[key.lowercase(Locale.ROOT)]
        }
    }

    private object RandomPlaceholder : DungeonPlaceholder {

        override fun onRequest(instance: DungeonInstance, params: List<String>, trigger: Player?): String? {
            val first = params.getOrNull(0)?.lowercase(Locale.ROOT) ?: return null
            val min = params.getOrNull(1)?.toDoubleOrNull() ?: return null
            val max = params.getOrNull(2)?.toDoubleOrNull() ?: return null
            if (max <= min) {
                return min.toString()
            }
            return when (first) {
                "int", "integer" -> kotlin.random.Random.nextLong(min.toLong(), max.toLong() + 1).toString()
                "double" -> String.format(Locale.ROOT, "%.2f", kotlin.random.Random.nextDouble(min, max))
                else -> null
            }
        }
    }

    private object TimePlaceholder : DungeonPlaceholder {

        override fun onRequest(instance: DungeonInstance, params: List<String>, trigger: Player?): String? {
            return instance.elapsedSeconds().toString()
        }
    }

    /**
     * 区域占位符：<area:区域ID:players|mobs>
     */
    private object AreaPlaceholder : DungeonPlaceholder {

        override fun onRequest(instance: DungeonInstance, params: List<String>, trigger: Player?): String? {
            val parts = params.firstOrNull()?.split(':') ?: return null
            if (parts.size < 2) {
                return null
            }
            val areaId = parts[0]
            val area = instance.definition.areas.entries.firstOrNull { it.key.equals(areaId, ignoreCase = true) }?.value
                ?: return null
            val worldName = instance.worldName ?: return null
            return when (parts[1].lowercase(Locale.ROOT)) {
                "players" -> Bukkit.getOnlinePlayers().count { player ->
                    player.uniqueId in instance.players &&
                        player.location.world?.name == worldName &&
                        area.contains(player.location)
                }.toString()
                "mobs" -> instance.trackedMobs.values.count { tracked ->
                    val entity = Bukkit.getEntity(tracked.entityId)
                    entity != null && entity.location.world?.name == worldName && area.contains(entity.location)
                }.toString()
                else -> null
            }
        }
    }

    /**
     * 怪物占位符：<mob:kill-amount *怪物名>、<mob:alive *怪物名>、<mob:alive>
     */
    private object MobPlaceholder : DungeonPlaceholder {

        override fun onRequest(instance: DungeonInstance, params: List<String>, trigger: Player?): String? {
            val field = params.getOrNull(0)?.lowercase(Locale.ROOT) ?: return null
            val mobName = params.getOrNull(1)?.lowercase(Locale.ROOT)
            return when (field) {
                "kill-amount", "kills" -> if (mobName == null) {
                    instance.killTotals.values.sum().toString()
                } else {
                    (instance.killTotals[mobName] ?: 0).toString()
                }
                "alive" -> instance.trackedMobs.values.count { tracked ->
                    mobName == null || tracked.normalizedMobName == mobName
                }.toString()
                else -> null
            }
        }
    }

    /**
     * 队伍占位符：<team:size>、<team:leader>、<team:members>
     */
    private object TeamPlaceholder : DungeonPlaceholder {

        override fun onRequest(instance: DungeonInstance, params: List<String>, trigger: Player?): String? {
            val team = instance.players.firstNotNullOfOrNull { uuid ->
                com.whitesoul.souldungeon.dungeon.service.DungeonTeamService.teamOf(uuid)
            }
            return when (params.getOrNull(0)?.lowercase(Locale.ROOT)) {
                null, "size" -> (team?.members?.size ?: instance.players.size).toString()
                "leader" -> Bukkit.getOfflinePlayer(team?.leader ?: return null).name ?: "unknown"
                "members" -> (team?.members ?: instance.players).joinToString(", ") { uuid ->
                    Bukkit.getOfflinePlayer(uuid).name ?: uuid.toString().substring(0, 8)
                }
                else -> null
            }
        }
    }

    /**
     * 条件占位符：<if:表达式 *真值 *假值>，表达式支持 ==、!=、>、<、>=、<=。
     * 例：`<if:<data:x>==1 *是 *否>`（内层占位符会先被解析）。
     */
    private object IfPlaceholder : DungeonPlaceholder {

        override fun onRequest(instance: DungeonInstance, params: List<String>, trigger: Player?): String? {
            val expression = params.getOrNull(0) ?: return null
            val trueValue = params.getOrNull(1) ?: "true"
            val falseValue = params.getOrNull(2) ?: "false"
            val operator = sequenceOf(">=", "<=", "==", "!=", ">", "<").firstOrNull { expression.contains(it) }
                ?: return if (expression.equals("true", ignoreCase = true)) trueValue else falseValue
            val (left, right) = expression.split(operator, limit = 2)
            val leftText = left.trim()
            val rightText = right.trim()
            val leftNum = leftText.toDoubleOrNull()
            val rightNum = rightText.toDoubleOrNull()
            val result = if (leftNum != null && rightNum != null) {
                when (operator) {
                    "==" -> leftNum == rightNum
                    "!=" -> leftNum != rightNum
                    ">" -> leftNum > rightNum
                    "<" -> leftNum < rightNum
                    ">=" -> leftNum >= rightNum
                    "<=" -> leftNum <= rightNum
                    else -> false
                }
            } else {
                when (operator) {
                    "==" -> leftText.equals(rightText, ignoreCase = true)
                    "!=" -> !leftText.equals(rightText, ignoreCase = true)
                    else -> false
                }
            }
            return if (result) trueValue else falseValue
        }
    }

    /**
     * 物品占位符：<item:物品名 *数量> 返回触发者背包中该物品的数量；
     * <item:物品名 *数量 *true> 同时判断数量是否足够（返回 true/false）。
     */
    private object ItemPlaceholder : DungeonPlaceholder {

        override val playerScoped: Boolean = true

        override fun onRequest(instance: DungeonInstance, params: List<String>, trigger: Player?): String? {
            val player = trigger ?: return null
            val itemName = params.getOrNull(0) ?: return null
            val material = org.bukkit.Material.matchMaterial(itemName)
            val amount = player.inventory.contents
                .filterNotNull()
                .filter { it.type == material }
                .sumOf { it.amount }
            val required = params.getOrNull(1)?.toIntOrNull()
            if (required == null) {
                return amount.toString()
            }
            val checkOnly = params.getOrNull(2)?.toBooleanStrictOrNull() ?: false
            return if (checkOnly) {
                (amount >= required).toString()
            } else {
                amount.toString()
            }
        }
    }

    fun debug(message: String) {
        if (SoulDungeonSettings.debug) {
            Bukkit.getConsoleSender().sendMessage(com.whitesoul.souldungeon.util.Message.prefixed("&7[Placeholder] $message"))
        }
    }
}

interface DungeonPlaceholder {

    /**
     * 是否依赖玩家上下文（player/self 头）。
     * 此类头在逐玩家执行阶段才解析，@player 动作对每个玩家得到各自的值。
     */
    val playerScoped: Boolean get() = false

    /**
     * @param params 占位符参数列表，如 `<random:int *1 *100>` -> ["int", "1", "100"]
     * @return 解析结果，返回 null 时保留原文
     */
    fun onRequest(instance: DungeonInstance, params: List<String>, trigger: Player?): String?
}
