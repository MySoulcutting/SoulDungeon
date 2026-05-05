package com.whitesoul.souldungeon.dungeon.service

import com.whitesoul.souldungeon.dungeon.model.monster.DungeonMonsterGroupDefinition
import com.whitesoul.souldungeon.dungeon.model.monster.DungeonMonsterKillCondition
import com.whitesoul.souldungeon.dungeon.model.monster.DungeonMonsterPoint
import com.whitesoul.souldungeon.dungeon.model.monster.DungeonMonsterSpawnRule
import com.whitesoul.souldungeon.dungeon.model.monster.DungeonMonsterType
import com.whitesoul.souldungeon.dungeon.script.DungeonActionParser
import com.whitesoul.souldungeon.dungeon.script.DungeonParsedAction
import taboolib.library.configuration.ConfigurationSection
import taboolib.module.configuration.Configuration
import java.io.File

object DungeonMonsterConfigLoader {

    private val scriptActions = setOf(
        "message",
        "monstergroup",
        "end",
        "delay",
        "title",
        "sound",
        "command",
        "heal",
        "effect",
        "move",
    )

    fun load(file: File): MonsterConfigResult {
        if (!file.exists()) {
            return MonsterConfigResult(emptyMap(), emptyMap())
        }
        val config = Configuration.loadFromFile(file)
        val groups = loadGroups(config.getConfigurationSection("groups"))
        val scripts = loadScripts(config.getConfigurationSection("scripts"))
        return MonsterConfigResult(groups, scripts)
    }

    private fun loadGroups(section: ConfigurationSection?): Map<String, DungeonMonsterGroupDefinition> {
        if (section == null) {
            return emptyMap()
        }
        val groups = linkedMapOf<String, DungeonMonsterGroupDefinition>()
        section.getKeys(false).forEach { id ->
            val groupSection = section.getConfigurationSection(id)
                ?: error("groups.$id 必须是配置节点")
            val spawnRules = groupSection.getStringList("spawn")
                .filter { it.isNotBlank() }
                .mapIndexed { index, raw -> parseSpawnRule(id, index, raw) }
            val killConditions = groupSection.getStringList("condition")
                .filter { it.isNotBlank() }
                .mapIndexed { index, raw -> parseKillCondition(id, index, raw) }
            val startScript = parseScriptList("groups.$id.start-script", groupSection.getStringList("start-script"))
            val endScript = parseScriptList("groups.$id.end-script", groupSection.getStringList("end-script"))
            val nextGroups = groupSection.getStringList("next").filter { it.isNotBlank() }
            groups[id] = DungeonMonsterGroupDefinition(
                id = id,
                autoStart = groupSection.getBoolean("auto-start", false),
                spawnRules = spawnRules,
                killConditions = killConditions,
                startScript = startScript,
                endScript = endScript,
                nextGroups = nextGroups,
                completeDungeon = groupSection.getBoolean("complete-dungeon", false),
            )
        }
        return groups
    }

    private fun loadScripts(section: ConfigurationSection?): Map<String, List<DungeonParsedAction>> {
        if (section == null) {
            return emptyMap()
        }
        val scripts = linkedMapOf<String, List<DungeonParsedAction>>()
        section.getKeys(false).forEach { id ->
            scripts[id] = parseScriptList("scripts.$id", section.getStringList(id))
        }
        return scripts
    }

    private fun parseSpawnRule(groupId: String, index: Int, raw: String): DungeonMonsterSpawnRule {
        val action = DungeonActionParser.parse(raw)
        if (action.name != "mob") {
            error("groups.$groupId.spawn[$index] 必须使用 ${'$'}mob 动作")
        }
        val type = DungeonMonsterType.parse(action.requiredParam("type", "groups.$groupId.spawn[$index]"))
        val name = action.requiredParam("name", "groups.$groupId.spawn[$index]")
        val point = parseSpawnPoint(
            raw = action.requiredParam("point", "groups.$groupId.spawn[$index]"),
            path = "groups.$groupId.spawn[$index].point",
        )
        return DungeonMonsterSpawnRule(
            type = type,
            mobName = name,
            amount = action.intParam("amount", 1, "groups.$groupId.spawn[$index]").coerceAtLeast(1),
            level = action.intParam("level", 1, "groups.$groupId.spawn[$index]").coerceAtLeast(1),
            point = point,
            radius = action.doubleParam("radius", 0.0, "groups.$groupId.spawn[$index]").coerceAtLeast(0.0),
        )
    }

    private fun parseKillCondition(groupId: String, index: Int, raw: String): DungeonMonsterKillCondition {
        val action = DungeonActionParser.parse(raw)
        val path = "groups.$groupId.condition[$index]"
        return when (action.name) {
            "kill" -> DungeonMonsterKillCondition(
                mobName = action.requiredParam("mob", path),
                amount = action.intParam("amount", 1, path).coerceAtLeast(1),
            )
            "kill-any" -> {
                val mobNames = parseMobNameList(
                    raw = action.param("mobname") ?: action.param("mob"),
                    path = path,
                )
                DungeonMonsterKillCondition(
                    mobName = mobNames.joinToString("/"),
                    amount = action.intParam("amount", 1, path).coerceAtLeast(1),
                    mobNames = mobNames,
                    any = true,
                )
            }
            else -> error("$path 必须使用 ${'$'}kill 或 ${'$'}kill-any 动作")
        }
    }

    private fun parseScriptList(path: String, rawList: List<String>): List<DungeonParsedAction> {
        return DungeonActionParser.parseList(rawList).onEachIndexed { index, action ->
            if (action.name !in scriptActions) {
                error("$path[$index] 暂不支持 ${'$'}${action.name} 动作")
            }
        }
    }

    private fun parseMobNameList(raw: String?, path: String): List<String> {
        if (raw.isNullOrBlank()) {
            error("$path 缺少参数：mobname")
        }
        val mobNames = raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (mobNames.isEmpty()) {
            error("$path 参数 mobname 不能为空")
        }
        return mobNames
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

data class MonsterConfigResult(
    val groups: Map<String, DungeonMonsterGroupDefinition>,
    val scripts: Map<String, List<DungeonParsedAction>> = emptyMap(),
)

private data class PointCoordinates(
    val x: Double,
    val y: Double,
    val z: Double,
)
