package com.whitesoul.souldungeon.dungeon.model.monster

import com.whitesoul.souldungeon.dungeon.script.DungeonParsedAction
import java.util.Locale
import java.util.UUID

enum class DungeonMonsterType {
    MYTHIC,
    VANILLA;

    companion object {

        fun parse(value: String?): DungeonMonsterType {
            return entries.firstOrNull { it.name.equals(value, ignoreCase = true) }
                ?: error("未知怪物类型：${value ?: "<empty>"}")
        }
    }
}

data class DungeonMonsterPoint(
    val id: String,
    val x: Double,
    val y: Double,
    val z: Double,
    val randomRadius: Double = 0.0,
)

data class DungeonMonsterSpawnRule(
    val type: DungeonMonsterType,
    val mobName: String,
    val amount: Int,
    val level: Int,
    val point: DungeonMonsterPoint,
    val radius: Double = 0.0,
)

data class DungeonMonsterKillCondition(
    val mobName: String,
    val amount: Int,
    val mobNames: List<String> = listOf(mobName),
    val any: Boolean = false,
) {

    val normalizedMobName: String = mobName.lowercase(Locale.ROOT)
    val normalizedMobNames: List<String> = mobNames.map { it.lowercase(Locale.ROOT) }.distinct()
}

data class DungeonMonsterGroupDefinition(
    val id: String,
    val autoStart: Boolean,
    val spawnRules: List<DungeonMonsterSpawnRule>,
    val killConditions: List<DungeonMonsterKillCondition>,
    val startScript: List<DungeonParsedAction>,
    val endScript: List<DungeonParsedAction>,
    val nextGroups: List<String> = emptyList(),
    val completeDungeon: Boolean = false,
)

data class DungeonTrackedMob(
    val entityId: UUID,
    val mobName: String,
    val type: DungeonMonsterType,
    val groupId: String,
) {

    val normalizedMobName: String = mobName.lowercase(Locale.ROOT)
}
