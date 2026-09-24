package com.whitesoul.souldungeon.dungeon.model.stage

import com.whitesoul.souldungeon.dungeon.model.monster.DungeonMonsterSpawnRule
import com.whitesoul.souldungeon.dungeon.script.DungeonParsedAction

/**
 * 副本阶段定义，对应 stages.yml 的一个顶层节点。
 *
 * 阶段是副本唯一的流程单元：进入时执行 start 脚本并按 spawn 刷怪，
 * condition 全部成立后执行 end-script，再按 next 跳转。
 * next 可写阶段 ID，或 complete / fail 两个结束关键字。
 *
 * stages.yml:
 *   wave_1:
 *     spawn:
 *       - "$mob{type=VANILLA;name=ZOMBIE;point=0,80,0;amount=2}"
 *     condition:
 *       - "$kill{mob=ZOMBIE;amount=3} @system"
 *     end-script:
 *       - "$message{text=&a第一波已清理} @player"
 *     next: boss
 *   boss:
 *     spawn:
 *       - "$mob{type=MYTHIC;name=CaveBoss;point=5,80,0;amount=1}"
 *     condition:
 *       - "$kill{mob=CaveBoss;amount=1} @system"
 *     next: complete
 */
data class DungeonStageDefinition(
    val id: String,
    val spawnRules: List<DungeonMonsterSpawnRule>,
    val startScript: List<DungeonParsedAction>,
    val conditions: List<DungeonParsedAction>,
    val endScript: List<DungeonParsedAction>,
    val next: String?,
)
