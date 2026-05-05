package com.whitesoul.souldungeon.dungeon.model

import com.whitesoul.souldungeon.dungeon.model.monster.DungeonMonsterGroupDefinition
import com.whitesoul.souldungeon.dungeon.script.DungeonParsedAction
import java.io.File

data class DungeonDefinition(
    val id: String,
    val displayName: String,
    val description: List<String>,
    val mapMode: DungeonMapMode,
    val mapWorld: String,
    val spawn: DungeonLocation,
    val leaveLocation: DungeonLocation?,
    val file: File,
    val monsterGroups: Map<String, DungeonMonsterGroupDefinition> = emptyMap(),
    val scripts: Map<String, List<DungeonParsedAction>> = emptyMap(),
)
