package com.whitesoul.souldungeon.dungeon.script

import com.whitesoul.souldungeon.dungeon.model.DungeonInstance
import com.whitesoul.souldungeon.dungeon.service.DungeonTaskService
import com.whitesoul.souldungeon.dungeon.service.DungeonTeamService
import org.bukkit.entity.Player
import java.util.Locale

/**
 * 条件引擎：统一处理 kill / kill-any / taskcontain / data-condition / team-condition / area
 * 等条件判断，供 $condition 动作与后续扩展使用。
 */
object DungeonConditionService {

    val supportedConditions: Set<String> = setOf(
        "kill",
        "kill-any",
        "taskcontain",
        "task",
        "data-condition",
        "data",
        "team-condition",
        "team",
        "area",
    )

    /**
     * 评估条件动作。返回 true 表示条件成立。
     */
    fun evaluate(instance: DungeonInstance, action: DungeonParsedAction, trigger: Player?): Boolean {
        return runCatching { evaluateUnsafe(instance, action, trigger) }.getOrElse { false }
    }

    private fun evaluateUnsafe(instance: DungeonInstance, action: DungeonParsedAction, trigger: Player?): Boolean {
        return when (action.name) {
            "kill" -> {
                val mob = action.param("mob") ?: return false
                val amount = action.param("amount")?.toIntOrNull() ?: 1
                kills(instance, action, listOf(mob.lowercase(Locale.ROOT))) >= amount
            }
            "kill-any" -> {
                val names = (action.param("mobname") ?: action.param("mob") ?: return false)
                    .split(',').map { it.trim().lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }
                val amount = action.param("amount")?.toIntOrNull() ?: 1
                kills(instance, action, names) >= amount
            }
            "taskcontain", "task" -> {
                val name = action.param("name") ?: return false
                DungeonTaskService.isRunning(instance, name)
            }
            "data-condition", "data" -> {
                val key = action.param("key")?.lowercase(Locale.ROOT) ?: return false
                val actual = instance.variables[key] ?: return false
                val expected = action.param("value") ?: return false
                val operation = action.param("operation")?.lowercase(Locale.ROOT) ?: "equals"
                compareValue(actual, expected, operation)
            }
            "team-condition", "team" -> {
                val min = action.param("min")?.toIntOrNull() ?: 1
                val max = action.param("max")?.toIntOrNull() ?: Int.MAX_VALUE
                val team = instance.players.firstNotNullOfOrNull { uuid -> DungeonTeamService.teamOf(uuid) }
                val size = team?.members?.size ?: instance.players.size
                size in min..max
            }
            "area" -> {
                val areaId = action.param("area") ?: return false
                val area = instance.definition.areas.entries.firstOrNull { it.key.equals(areaId, ignoreCase = true) }?.value
                    ?: return false
                val count = DungeonScriptService.onlinePlayers(instance).count { player ->
                    val world = instance.worldName ?: instance.definition.mapWorld
                    player.location.world?.name == world && area.contains(player.location)
                }
                compareCount(count, action.param("player-size") ?: action.param("players") ?: ">0")
            }
            else -> false
        }
    }

    /**
     * 统计指定怪物的击杀数。
     *
     * scope=stage（默认）只统计当前阶段刷出的怪物，符合"本阶段要击杀 N 只"的直觉，
     * 避免两个阶段各杀 3 只被累计成 6 只而跳过第二阶段的判定。
     * scope=dungeon 统计副本累计，用于跨阶段的总量要求。
     * 当前阶段为空（阶段未启动或已结束）时回退到副本累计，避免阶段外脚本里的条件恒为 false。
     */
    private fun kills(instance: DungeonInstance, action: DungeonParsedAction, normalizedMobs: List<String>): Int {
        val useDungeonScope = action.param("scope")?.equals("dungeon", ignoreCase = true) == true
        val stageKills = if (useDungeonScope) null else instance.currentStage?.let { instance.stageKillCounts[it] }
        val counts = stageKills ?: return normalizedMobs.sumOf { instance.killTotals[it] ?: 0 }
        return normalizedMobs.sumOf { counts[it] ?: 0 }
    }

    private fun compareValue(actual: String, expected: String, operation: String): Boolean {
        val actualNum = actual.toDoubleOrNull()
        val expectedNum = expected.toDoubleOrNull()
        return when (operation) {
            "equals", "==" -> actual == expected
            "notequals", "!=", "<>" -> actual != expected
            "contains" -> actual.contains(expected, ignoreCase = true)
            "greater", ">" -> if (actualNum != null && expectedNum != null) actualNum > expectedNum else false
            "less", "<" -> if (actualNum != null && expectedNum != null) actualNum < expectedNum else false
            "greaterequals", ">=" -> if (actualNum != null && expectedNum != null) actualNum >= expectedNum else false
            "lessequals", "<=" -> if (actualNum != null && expectedNum != null) actualNum <= expectedNum else false
            else -> false
        }
    }

    private fun compareCount(count: Int, expression: String): Boolean {
        val matcher = Regex("^(>=|<=|>|<|==|=)?\\s*(\\d+)$").find(expression.trim()) ?: return false
        val op = matcher.groupValues[1].ifEmpty { ">=" }
        val value = matcher.groupValues[2].toIntOrNull() ?: return false
        return when (op) {
            ">" -> count > value
            "<" -> count < value
            ">=" -> count >= value
            "<=" -> count <= value
            "==", "=" -> count == value
            else -> false
        }
    }
}
