package com.whitesoul.souldungeon.listener

import com.whitesoul.souldungeon.config.SoulDungeonSettings
import com.whitesoul.souldungeon.dungeon.model.DungeonState
import com.whitesoul.souldungeon.dungeon.service.DungeonInteractService
import com.whitesoul.souldungeon.dungeon.service.DungeonMonsterService
import com.whitesoul.souldungeon.dungeon.service.DungeonRuntime
import org.bukkit.Material
import org.bukkit.event.block.Action
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.entity.EntityDeathEvent
import org.bukkit.event.entity.PlayerDeathEvent
import org.bukkit.event.player.PlayerCommandPreprocessEvent
import org.bukkit.event.player.PlayerDropItemEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.event.player.PlayerRespawnEvent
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

    /** 编辑器选区工具：左键 pos1、右键 pos2 */
    @SubscribeEvent
    fun onWandUse(event: PlayerInteractEvent) {
        if (!com.whitesoul.souldungeon.dungeon.service.DungeonEditorService.isWand(event.item)) {
            return
        }
        event.isCancelled = true
        val position = when (event.action) {
            Action.LEFT_CLICK_AIR, Action.LEFT_CLICK_BLOCK -> 1
            Action.RIGHT_CLICK_AIR, Action.RIGHT_CLICK_BLOCK -> 2
            else -> return
        }
        val clicked = event.clickedBlock?.location
        val coordinates = com.whitesoul.souldungeon.dungeon.service.DungeonEditorService.setPos(event.player, position, clicked)
        com.whitesoul.souldungeon.util.Message.send(
            event.player,
            "&a已设置 pos$position：&f$coordinates &7（/sd editor area|obstacle create <ID> 保存）",
        )
    }

    @SubscribeEvent
    fun onEntityDeath(event: EntityDeathEvent) {
        DungeonMonsterService.handleMobDeath(event.entity.uniqueId, event.entity.killer)
    }

    @SubscribeEvent
    fun onPlayerDeath(event: PlayerDeathEvent) {
        DungeonRuntime.handleDeath(event.entity)
    }

    @SubscribeEvent
    fun onPlayerRespawn(event: PlayerRespawnEvent) {
        DungeonRuntime.handleRespawn(event.player)
        DungeonRuntime.respawnLocation(event.player)?.let { event.respawnLocation = it }
    }

    @SubscribeEvent(ignoreCancelled = true)
    fun onBlockBreak(event: BlockBreakEvent) {
        val instance = DungeonRuntime.getInstance(event.player) ?: return
        if (instance.state != DungeonState.RUNNING) {
            return
        }
        if (com.whitesoul.souldungeon.dungeon.service.DungeonEditorService.isEditing(event.player)) {
            return
        }
        if (DungeonInteractService.handlesBreak(instance, event.block)) {
            DungeonInteractService.handleBreak(instance, event.player, event.block)
            return
        }
        if (SoulDungeonSettings.protectionBlockBreak) {
            event.isCancelled = true
        }
    }

    @SubscribeEvent(ignoreCancelled = true)
    fun onBlockPlace(event: BlockPlaceEvent) {
        val instance = DungeonRuntime.getInstance(event.player) ?: return
        if (instance.state != DungeonState.RUNNING) {
            return
        }
        if (com.whitesoul.souldungeon.dungeon.service.DungeonEditorService.isEditing(event.player)) {
            return
        }
        if (DungeonInteractService.handlesPlace(instance, event.block)) {
            DungeonInteractService.handlePlace(instance, event.player, event.block)
            return
        }
        if (SoulDungeonSettings.protectionBlockPlace) {
            event.isCancelled = true
        }
    }

    @SubscribeEvent(ignoreCancelled = true)
    fun onPlayerInteract(event: PlayerInteractEvent) {
        val instance = DungeonRuntime.getInstance(event.player) ?: return
        if (instance.state != DungeonState.RUNNING) {
            return
        }
        if (event.action != Action.RIGHT_CLICK_BLOCK && event.action != Action.LEFT_CLICK_BLOCK) {
            return
        }
        val block = event.clickedBlock ?: return
        if (DungeonInteractService.handleBlockInteract(instance, event.player, event)) {
            return
        }
        if (!SoulDungeonSettings.protectionBlockInteract || event.action != Action.RIGHT_CLICK_BLOCK) {
            return
        }
        if (block.type.isProtectedInteraction()) {
            event.isCancelled = true
        }
    }

    @SubscribeEvent(ignoreCancelled = true)
    fun onPlayerCommand(event: PlayerCommandPreprocessEvent) {
        val instance = DungeonRuntime.getInstance(event.player) ?: return
        if (instance.state != DungeonState.RUNNING) {
            return
        }
        if (DungeonInteractService.handleCommand(instance, event.player, event.message)) {
            event.isCancelled = true
        }
    }

    @SubscribeEvent(ignoreCancelled = true)
    fun onPlayerDrop(event: PlayerDropItemEvent) {
        val instance = DungeonRuntime.getInstance(event.player) ?: return
        if (instance.state != DungeonState.RUNNING) {
            return
        }
        DungeonInteractService.handleDrop(instance, event.player, event.itemDrop.itemStack)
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
