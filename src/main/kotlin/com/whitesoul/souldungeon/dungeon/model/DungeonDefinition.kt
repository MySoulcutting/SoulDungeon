package com.whitesoul.souldungeon.dungeon.model

import java.io.File

data class DungeonDefinition(
    val id: String,
    val displayName: String,
    val description: List<String>,
    val mapMode: DungeonMapMode,
    val mapWorld: String,
    val spawn: DungeonLocation,
    val leaveLocation: DungeonLocation?,
    val rewardCommands: List<String>,
    val file: File,
)
