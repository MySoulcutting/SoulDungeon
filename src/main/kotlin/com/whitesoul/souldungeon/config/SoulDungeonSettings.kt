package com.whitesoul.souldungeon.config

import org.bukkit.GameMode
import taboolib.common.platform.function.getDataFolder
import taboolib.common.platform.function.releaseResourceFile
import taboolib.module.configuration.Configuration
import java.io.File

object SoulDungeonSettings {

    private const val DEFAULT_INSTANCE_WORLD_FOLDER = "souldungeon_instances"

    var debug: Boolean = false
        private set

    var prefix: String = "&8[&bSoulDungeon&8] &f"
        private set

    var defaultGameMode: GameMode = GameMode.SURVIVAL
        private set

    var autoCleanInstance: Boolean = true
        private set

    var instanceWorldFolder: String = DEFAULT_INSTANCE_WORLD_FOLDER
        private set

    var chunkPreloadRadius: Int = 1
        private set

    var instancePoolEnabled: Boolean = true
        private set

    var instancePoolMinIdle: Int = 1
        private set

    var instancePoolMaxIdle: Int = 3
        private set

    var instancePoolRefillDelayTicks: Long = 100L
        private set

    var instancePoolBuildIntervalTicks: Long = 100L
        private set

    var instancePoolAutoPrepareOnReload: Boolean = true
        private set

    var instancePoolReuseClosedWorlds: Boolean = true
        private set

    var protectionBlockBreak: Boolean = true
        private set

    var protectionBlockPlace: Boolean = true
        private set

    var protectionBlockInteract: Boolean = true
        private set

    var mythicMobsHookEnabled: Boolean = true
        private set

    var monsterRemoveOnCleanup: Boolean = true
        private set

    fun reload() {
        getDataFolder().mkdirs()
        val file = File(getDataFolder(), "config.yml")
        if (!file.exists()) {
            releaseResourceFile("config.yml")
        }
        val config = Configuration.loadFromFile(file)
        debug = config.getBoolean("options.debug", false)
        prefix = config.getString("options.prefix", prefix) ?: prefix
        defaultGameMode = parseGameMode(config.getString("server.default-gamemode", defaultGameMode.name))
        autoCleanInstance = config.getBoolean("instance.auto-clean", true)
        instanceWorldFolder = normalizeInstanceWorldFolder(config.getString("instance.world-folder", DEFAULT_INSTANCE_WORLD_FOLDER))
        chunkPreloadRadius = config.getInt("performance.chunk-preload.radius", 1).coerceAtLeast(0)
        instancePoolEnabled = config.getBoolean("performance.instance-pool.enable", true)
        instancePoolMinIdle = config.getInt("performance.instance-pool.min-idle", 1).coerceAtLeast(0)
        instancePoolMaxIdle = config.getInt("performance.instance-pool.max-idle", 3).coerceAtLeast(instancePoolMinIdle)
        instancePoolRefillDelayTicks = config.getLong("performance.instance-pool.refill-delay-ticks", 100L).coerceAtLeast(0L)
        instancePoolBuildIntervalTicks = config.getLong("performance.instance-pool.build-interval-ticks", 100L).coerceAtLeast(1L)
        instancePoolAutoPrepareOnReload = config.getBoolean("performance.instance-pool.auto-prepare-on-reload", true)
        instancePoolReuseClosedWorlds = config.getBoolean("performance.instance-pool.reuse-closed-worlds", true)
        protectionBlockBreak = config.getBoolean("protection.block-break", true)
        protectionBlockPlace = config.getBoolean("protection.block-place", true)
        protectionBlockInteract = config.getBoolean("protection.block-interact", true)
        mythicMobsHookEnabled = config.getBoolean("hooks.mythic-mobs", true)
        monsterRemoveOnCleanup = config.getBoolean("monster.remove-on-cleanup", true)
    }

    private fun parseGameMode(value: String?): GameMode {
        return GameMode.entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: GameMode.SURVIVAL
    }

    private fun normalizeInstanceWorldFolder(value: String?): String {
        val normalized = value
            ?.trim()
            ?.replace('\\', '/')
            ?.trim('/')
            .orEmpty()
        val parts = normalized.split('/').filter { it.isNotBlank() }
        if (parts.isEmpty()) {
            return DEFAULT_INSTANCE_WORLD_FOLDER
        }
        if (parts.any { it == "." || it == ".." || ':' in it }) {
            return DEFAULT_INSTANCE_WORLD_FOLDER
        }
        return parts.joinToString("/")
    }
}
