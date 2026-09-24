package com.whitesoul.souldungeon.dungeon.service

import com.whitesoul.souldungeon.dungeon.model.monster.DungeonMonsterPoint
import com.whitesoul.souldungeon.dungeon.model.monster.DungeonMonsterSpawnRule
import com.whitesoul.souldungeon.dungeon.model.monster.DungeonMonsterType
import com.whitesoul.souldungeon.dungeon.script.DungeonActionParser
import com.whitesoul.souldungeon.dungeon.script.DungeonParsedAction

/**
 * 把 `$mob{...}` 动作解析为刷怪规则，供 stages.yml 的 spawn 列表使用。
 */
object DungeonSpawnRuleParser {

    fun parseList(path: String, rawList: List<String>): List<DungeonMonsterSpawnRule> {
        return rawList.filter { it.isNotBlank() }
            .mapIndexed { index, raw -> parse("$path[$index]", raw) }
    }

    private fun parse(path: String, raw: String): DungeonMonsterSpawnRule {
        val action = DungeonActionParser.parse(raw)
        if (action.name != "mob") {
            error("$path 必须使用 ${'$'}mob 动作")
        }
        return DungeonMonsterSpawnRule(
            type = DungeonMonsterType.parse(action.requiredParam("type", path)),
            mobName = action.requiredParam("name", path),
            amount = action.intParam("amount", 1, path).coerceAtLeast(1),
            level = action.intParam("level", 1, path).coerceAtLeast(1),
            point = parseSpawnPoint(action.requiredParam("point", path), "$path.point"),
            radius = action.doubleParam("radius", 0.0, path).coerceAtLeast(0.0),
        )
    }

    private fun parseSpawnPoint(raw: String, path: String): DungeonMonsterPoint {
        val coordinates = parsePointCoordinates(raw, path)
        return DungeonMonsterPoint(
            id = raw,
            x = coordinates.x,
            y = coordinates.y,
            z = coordinates.z,
        )
    }

    private fun parsePointCoordinates(raw: String?, path: String): PointCoordinates {
        if (raw.isNullOrBlank()) {
            error("$path 节点无效，格式应为 x,y,z")
        }
        val coordinateParts = raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (coordinateParts.size != 3) {
            error("$path 节点无效，格式应为 x,y,z")
        }
        return PointCoordinates(
            x = coordinateParts[0].toDoubleOrNull() ?: error("$path 的 x 不是数字：${coordinateParts[0]}"),
            y = coordinateParts[1].toDoubleOrNull() ?: error("$path 的 y 不是数字：${coordinateParts[1]}"),
            z = coordinateParts[2].toDoubleOrNull() ?: error("$path 的 z 不是数字：${coordinateParts[2]}"),
        )
    }

    private fun DungeonParsedAction.requiredParam(key: String, path: String): String {
        val value = param(key)
        if (value.isNullOrBlank()) {
            error("$path 缺少参数：$key")
        }
        return value
    }

    private fun DungeonParsedAction.intParam(key: String, default: Int, path: String): Int {
        val value = param(key) ?: return default
        return value.toIntOrNull() ?: error("$path 参数 $key 不是整数：$value")
    }

    private fun DungeonParsedAction.doubleParam(key: String, default: Double, path: String): Double {
        val value = param(key) ?: return default
        return value.toDoubleOrNull() ?: error("$path 参数 $key 不是数字：$value")
    }
}

private data class PointCoordinates(
    val x: Double,
    val y: Double,
    val z: Double,
)
