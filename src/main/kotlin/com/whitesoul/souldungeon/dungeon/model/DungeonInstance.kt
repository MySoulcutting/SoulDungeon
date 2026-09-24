package com.whitesoul.souldungeon.dungeon.model

import com.whitesoul.souldungeon.dungeon.model.monster.DungeonTrackedMob
import org.bukkit.GameMode
import org.bukkit.block.BlockState
import taboolib.common.platform.service.PlatformExecutor
import java.io.File
import java.util.UUID

data class DungeonInstance(
    val id: String,
    val definition: DungeonDefinition,
    val players: MutableSet<UUID>,
    val returnLocations: MutableMap<UUID, DungeonLocation>,
    val returnGameModes: MutableMap<UUID, GameMode>,
    val worldName: String?,
    val worldFolder: File?,
    val startedAt: Long = System.currentTimeMillis(),
    var state: DungeonState = DungeonState.RUNNING,
    val trackedMobs: MutableMap<UUID, DungeonTrackedMob> = linkedMapOf(),
    /** 按阶段归集的击杀数：stageId -> (怪物名 -> 击杀数)。$condition kill 的 stage 作用域读取它。 */
    val stageKillCounts: MutableMap<String, MutableMap<String, Int>> = linkedMapOf(),
    val scheduledScriptTasks: MutableList<PlatformExecutor.PlatformTask> = arrayListOf(),
    val variables: MutableMap<String, String> = linkedMapOf(),
    val deadPlayers: MutableSet<UUID> = linkedSetOf(),
    var endingReason: DungeonEndReason? = null,
    val killTotals: MutableMap<String, Int> = linkedMapOf(),
    val activeTasks: MutableMap<String, MutableList<PlatformExecutor.PlatformTask>> = linkedMapOf(),
    val activeInteracts: MutableSet<String> = linkedSetOf(),
    val triggeredInteracts: MutableSet<String> = linkedSetOf(),
    val playerAreas: MutableMap<UUID, MutableSet<String>> = linkedMapOf(),
    val obstacleSnapshots: MutableMap<String, com.whitesoul.souldungeon.dungeon.service.DungeonObstacleService.ObstacleSnapshot> = linkedMapOf(),
    val temporaryBlockSnapshots: MutableMap<String, BlockState> = linkedMapOf(),
    val scriptExecutionStack: MutableList<String> = arrayListOf(),
    var currentStage: String? = null,
) {

    fun contains(uuid: UUID): Boolean {
        return uuid in players
    }

    fun elapsedSeconds(): Long {
        return (System.currentTimeMillis() - startedAt) / 1000L
    }

    /**
     * 是否全员处于死亡状态。
     */
    fun allPlayersDead(): Boolean {
        return players.isNotEmpty() && players.all { it in deadPlayers }
    }
}
