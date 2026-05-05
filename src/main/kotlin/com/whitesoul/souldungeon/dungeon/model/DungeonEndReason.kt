package com.whitesoul.souldungeon.dungeon.model

enum class DungeonEndReason(val displayName: String) {
    COMPLETE("通关"),
    FAILURE("失败"),
    LEAVE("离开"),
    PLAYER_QUIT("玩家退出"),
    ADMIN_STOP("管理员停止"),
    PLUGIN_DISABLE("插件关闭")
}
