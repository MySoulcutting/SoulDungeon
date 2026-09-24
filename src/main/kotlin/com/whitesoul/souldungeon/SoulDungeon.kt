package com.whitesoul.souldungeon

import com.whitesoul.souldungeon.config.SoulDungeonSettings
import com.whitesoul.souldungeon.dungeon.service.DungeonInstancePool
import com.whitesoul.souldungeon.dungeon.service.DungeonRecordService
import com.whitesoul.souldungeon.dungeon.service.DungeonRuntime
import com.whitesoul.souldungeon.dungeon.service.DungeonService
import taboolib.common.platform.Plugin
import taboolib.common.platform.function.info
import taboolib.common.platform.function.warning

object SoulDungeon : Plugin() {

    override fun onEnable() {
        SoulDungeonSettings.reload()
        val report = DungeonService.reload()
        DungeonRecordService.reload()
        DungeonInstancePool.reload(DungeonService.dungeons)
        info("SoulDungeon v1.0.0 enabled. Loaded ${report.loaded} dungeon(s), ${report.failed} failed.")
        report.errors.forEach { warning("Dungeon load failed: $it") }
    }

    override fun onDisable() {
        DungeonRuntime.shutdownAll()
        DungeonRecordService.shutdown()
        info("SoulDungeon disabled.")
    }
}
