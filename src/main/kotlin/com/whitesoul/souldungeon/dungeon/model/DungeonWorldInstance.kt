package com.whitesoul.souldungeon.dungeon.model

import java.io.File

data class DungeonWorldInstance(
    val worldName: String,
    val folder: File,
    val createStats: DungeonWorldCreateStats = DungeonWorldCreateStats(),
)

data class DungeonWorldCreateStats(
    val templateFileCount: Long = 0L,
    val templateBytes: Long = 0L,
    val templateRegionFiles: Long = 0L,
    val asyncMillis: Double = 0.0,
    val mainThreadMillis: Double = 0.0,
    val copyMillis: Double = 0.0,
    val loadMillis: Double = 0.0,
    val preloadMillis: Double = 0.0,
    val totalMillis: Double = 0.0,
    val preloadedChunks: Int = 0,
)
