package com.whitesoul.souldungeon.dungeon.model.monster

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

/**
 * 被追踪的副本怪物。
 *
 * @property ownerStageId 生成该怪物的阶段 ID。击杀数按阶段归集，供
 *   `$condition{type=kill;...}` 的 stage 作用域（默认）使用。
 */
data class DungeonTrackedMob(
    val entityId: UUID,
    val mobName: String,
    val type: DungeonMonsterType,
    val ownerStageId: String,
) {

    val normalizedMobName: String = mobName.lowercase(Locale.ROOT)
}
