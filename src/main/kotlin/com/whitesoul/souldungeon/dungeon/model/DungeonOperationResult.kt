package com.whitesoul.souldungeon.dungeon.model

data class DungeonOperationResult(
    val success: Boolean,
    val message: String,
    val instance: DungeonInstance? = null,
) {

    companion object {

        fun success(message: String, instance: DungeonInstance? = null): DungeonOperationResult {
            return DungeonOperationResult(true, message, instance)
        }

        fun failure(message: String): DungeonOperationResult {
            return DungeonOperationResult(false, message)
        }
    }
}
