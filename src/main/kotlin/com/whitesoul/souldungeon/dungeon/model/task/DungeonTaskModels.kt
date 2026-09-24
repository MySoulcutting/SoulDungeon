package com.whitesoul.souldungeon.dungeon.model.task

import com.whitesoul.souldungeon.dungeon.script.DungeonParsedAction

enum class DungeonTaskMode {
    /** 到达副本运行指定秒数时执行 */
    TIMING,

    /** 按固定间隔循环执行 */
    CYCLE;

    companion object {

        fun parse(value: String?): DungeonTaskMode {
            return entries.firstOrNull { it.name.equals(value, ignoreCase = true) }
                ?: error("未知任务模式：${value ?: "<empty>"}，可用：TIMING / CYCLE")
        }
    }
}

/**
 * 地牢任务定义，任务没有触发者，脚本一律以 @dungeon 语义执行。
 */
data class DungeonTaskDefinition(
    val id: String,
    val mode: DungeonTaskMode,
    /** CYCLE 模式的执行间隔（tick） */
    val periodTicks: Long,
    /** TIMING 模式的时间点脚本：秒 -> 脚本 */
    val timingScripts: Map<Long, List<DungeonParsedAction>>,
    /** CYCLE 模式的循环脚本 */
    val cycleScript: List<DungeonParsedAction>,
    val autoStart: Boolean = false,
)
