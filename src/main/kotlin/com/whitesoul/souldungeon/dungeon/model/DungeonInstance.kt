package com.whitesoul.souldungeon.dungeon.model

import com.whitesoul.souldungeon.dungeon.model.monster.DungeonTrackedMob
import taboolib.common.platform.service.PlatformExecutor
import java.io.File
import java.util.UUID

data class DungeonInstance(
    val id: String,
    val definition: DungeonDefinition,
    val players: MutableSet<UUID>,
    val returnLocations: MutableMap<UUID, DungeonLocation>,
    val worldName: String?,
    val worldFolder: File?,
    val startedAt: Long = System.currentTimeMillis(),
    var state: DungeonState = DungeonState.RUNNING,
    val trackedMobs: MutableMap<UUID, DungeonTrackedMob> = linkedMapOf(),
    val groupKillCounts: MutableMap<String, MutableMap<String, Int>> = linkedMapOf(),
    val activeMonsterGroups: MutableSet<String> = linkedSetOf(),
    val completedMonsterGroups: MutableSet<String> = linkedSetOf(),
    val scheduledScriptTasks: MutableList<PlatformExecutor.PlatformTask> = arrayListOf(),
) {

    fun contains(uuid: UUID): Boolean {
        return uuid in players
    }

    fun elapsedSeconds(): Long {
        return (System.currentTimeMillis() - startedAt) / 1000L
    }
}
