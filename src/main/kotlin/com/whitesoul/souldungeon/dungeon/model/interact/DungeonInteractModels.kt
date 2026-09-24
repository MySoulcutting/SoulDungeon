package com.whitesoul.souldungeon.dungeon.model.interact

import com.whitesoul.souldungeon.dungeon.script.DungeonParsedAction

enum class DungeonInteractType {
    /** 玩家击杀指定怪物 */
    KILL,

    /** 玩家破坏指定方块 */
    BREAK,

    /** 玩家放置指定方块 */
    PLACE,

    /** 玩家经过坐标或区域 */
    WALK,

    /** 玩家进入指定区域 */
    AREA,

    /** 怪物进入指定区域 */
    ENTITY_AREA,

    /** 玩家输入指定命令 */
    COMMAND,

    /** 玩家点击指定方块 */
    BLOCK_INTERACT,

    /** 指定实体死亡 */
    ENTITY_DEATH,

    /** 玩家丢弃指定物品 */
    PLAYER_DROP,

    /** 玩家死亡 */
    PLAYER_DEATH,

    /** API 注册的自定义交互 */
    CUSTOM;

    companion object {

        fun parse(value: String?): DungeonInteractType {
            return entries.firstOrNull { it.name.equals(value, ignoreCase = true) }
                ?: error("未知交互类型：${value ?: "<empty>"}，可用：${entries.joinToString("/")}")
        }
    }
}

/**
 * 地牢交互定义，配置位于 dungeons/<副本>/interacts/<名称>.yml。
 */
data class DungeonInteractDefinition(
    val name: String,
    val type: DungeonInteractType,
    val parameter: Map<String, String>,
    val first: Boolean,
    val autoStart: Boolean,
    val script: List<DungeonParsedAction>,
)
