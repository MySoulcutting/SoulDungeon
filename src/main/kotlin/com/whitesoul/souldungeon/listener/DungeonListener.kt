package com.whitesoul.souldungeon.listener

import com.whitesoul.souldungeon.config.SoulDungeonSettings
import com.whitesoul.souldungeon.dungeon.service.DungeonMonsterService
import com.whitesoul.souldungeon.dungeon.service.DungeonRuntime
import org.bukkit.Material
import org.bukkit.event.block.Action
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.entity.EntityDeathEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.player.PlayerQuitEvent
import taboolib.common.platform.event.SubscribeEvent

object DungeonListener {

    private val protectedInteractMaterials = setOf(
        Material.CHEST,
        Material.TRAPPED_CHEST,
        Material.BARREL,
        Material.ENDER_CHEST,
        Material.FURNACE,
        Material.BLAST_FURNACE,
        Material.SMOKER,
        Material.HOPPER,
        Material.DISPENSER,
        Material.DROPPER,
        Material.BREWING_STAND,
        Material.CHISELED_BOOKSHELF,
        Material.LECTERN,
        Material.COMPOSTER,
    )

    @SubscribeEvent
    fun onQuit(event: PlayerQuitEvent) {
        DungeonRuntime.handleQuit(event.player)
    }

    @SubscribeEvent
    fun onEntityDeath(event: EntityDeathEvent) {
        DungeonMonsterService.handleMobDeath(event.entity.uniqueId)
    }

    @SubscribeEvent(ignoreCancelled = true)
    fun onBlockBreak(event: BlockBreakEvent) {
        if (SoulDungeonSettings.protectionBlockBreak && DungeonRuntime.getInstance(event.player) != null) {
            event.isCancelled = true
        }
    }

    @SubscribeEvent(ignoreCancelled = true)
    fun onBlockPlace(event: BlockPlaceEvent) {
        if (SoulDungeonSettings.protectionBlockPlace && DungeonRuntime.getInstance(event.player) != null) {
            event.isCancelled = true
        }
    }

    @SubscribeEvent(ignoreCancelled = true)
    fun onPlayerInteract(event: PlayerInteractEvent) {
        if (!SoulDungeonSettings.protectionBlockInteract || DungeonRuntime.getInstance(event.player) == null) {
            return
        }
        if (event.action != Action.RIGHT_CLICK_BLOCK) {
            return
        }
        val block = event.clickedBlock ?: return
        if (block.type.isProtectedInteraction()) {
            event.isCancelled = true
        }
    }

    private fun Material.isProtectedInteraction(): Boolean {
        val materialName = this.name
        return this in protectedInteractMaterials ||
            materialName.endsWith("_DOOR") ||
            materialName.endsWith("_TRAPDOOR") ||
            materialName.endsWith("_FENCE_GATE") ||
            materialName.endsWith("_BUTTON") ||
            materialName.endsWith("_SHULKER_BOX") ||
            this == Material.LEVER
    }
}
