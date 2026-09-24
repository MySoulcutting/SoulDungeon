package com.whitesoul.souldungeon.dungeon.model

import com.whitesoul.souldungeon.dungeon.model.interact.DungeonInteractDefinition
import com.whitesoul.souldungeon.dungeon.model.task.DungeonTaskDefinition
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
    val scripts: Map<String, List<DungeonParsedAction>> = emptyMap(),
    val areas: Map<String, DungeonArea> = emptyMap(),
    val tasks: Map<String, DungeonTaskDefinition> = emptyMap(),
    val interacts: Map<String, DungeonInteractDefinition> = emptyMap(),
    val obstacles: Map<String, DungeonArea> = emptyMap(),
    val initScript: List<DungeonParsedAction> = emptyList(),
    val startConditions: List<DungeonParsedAction> = emptyList(),
    val startScript: List<DungeonParsedAction> = emptyList(),
    val completeScript: List<DungeonParsedAction> = emptyList(),
    val failScript: List<DungeonParsedAction> = emptyList(),
    val rewardGroups: Map<String, List<DungeonParsedAction>> = emptyMap(),
    val stages: Map<String, com.whitesoul.souldungeon.dungeon.model.stage.DungeonStageDefinition> = emptyMap(),
    val reviveEnabled: Boolean = true,
    val allDeathTimeoutSeconds: Int = 10,
    val dailyLimit: Int = 0,
)
