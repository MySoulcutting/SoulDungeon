package com.whitesoul.souldungeon.dungeon.model

data class DungeonLoadReport(
    val loaded: Int,
    val failed: Int,
    val errors: List<String>,
)
