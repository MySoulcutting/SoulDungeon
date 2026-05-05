package com.whitesoul.souldungeon.listener

import com.whitesoul.souldungeon.dungeon.service.DungeonRuntime
import org.bukkit.event.player.PlayerQuitEvent
import taboolib.common.platform.event.SubscribeEvent

object DungeonListener {

    @SubscribeEvent
    fun onQuit(event: PlayerQuitEvent) {
        DungeonRuntime.handleQuit(event.player)
    }
}
