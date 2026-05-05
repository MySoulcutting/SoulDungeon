package com.whitesoul.souldungeon.dungeon.model

enum class DungeonMapMode {
    STATIC,
    INSTANCE;

    companion object {

        fun parse(value: String?): DungeonMapMode {
            return entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: INSTANCE
        }
    }
}
