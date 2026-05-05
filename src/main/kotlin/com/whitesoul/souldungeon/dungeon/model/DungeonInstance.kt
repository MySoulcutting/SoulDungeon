package com.whitesoul.souldungeon.dungeon.model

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
) {

    fun contains(uuid: UUID): Boolean {
        return uuid in players
    }

    fun elapsedSeconds(): Long {
        return (System.currentTimeMillis() - startedAt) / 1000L
    }
}
