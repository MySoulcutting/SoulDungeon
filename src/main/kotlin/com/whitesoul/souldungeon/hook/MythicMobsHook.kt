package com.whitesoul.souldungeon.hook

import io.lumine.mythic.bukkit.MythicBukkit
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.entity.Entity

object MythicMobsHook {

    fun isAvailable(): Boolean {
        return Bukkit.getPluginManager().isPluginEnabled("MythicMobs")
    }

    fun spawn(name: String, location: Location, level: Int): Result<Entity> {
        if (!isAvailable()) {
            return Result.failure(IllegalStateException("MythicMobs 未安装或未启用。"))
        }
        return runCatching {
            val helper = MythicBukkit.inst().apiHelper
                ?: error("MythicMobs APIHelper 不可用。")
            val mythicMob = helper.getMythicMob(name)
                ?: error("MythicMobs 找不到怪物：$name")
            helper.spawnMythicMob(mythicMob, location, level)
                ?: error("MythicMobs 生成怪物失败：$name")
        }
    }
}
