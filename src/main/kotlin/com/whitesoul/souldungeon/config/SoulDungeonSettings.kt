package com.whitesoul.souldungeon.config

import org.bukkit.GameMode
import taboolib.common.platform.function.getDataFolder
import taboolib.common.platform.function.releaseResourceFile
import taboolib.module.configuration.Configuration
import java.io.File

object SoulDungeonSettings {

    private const val DEFAULT_INSTANCE_WORLD_FOLDER = "souldungeon"

    /**
     * 实例池内部调度参数。这些值依赖世界复制/加载的时序，不适合由服主调整，因此不再暴露到 config.yml。
     * 发布版 config.yml 曾经写入的值即为此处的取值，保持行为不变。
     */
    const val INSTANCE_POOL_REFILL_DELAY_TICKS: Long = 40L
    const val INSTANCE_POOL_BUILD_INTERVAL_TICKS: Long = 60L
    const val INSTANCE_POOL_AUTO_PREPARE_ON_RELOAD: Boolean = true
    const val INSTANCE_POOL_REUSE_CLOSED_WORLDS: Boolean = true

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

    var chunkPreloadRadius: Int = 0
        private set

    var obstacleSnapshotMaxBlocks: Long = 100_000L
        private set

    var instancePoolEnabled: Boolean = true
        private set

    var instancePoolMinIdle: Int = 2
        private set

    var instancePoolMaxIdle: Int = 4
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

    var teamMaxSize: Int = 5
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
        chunkPreloadRadius = config.getInt("performance.chunk-preload.radius", 0).coerceAtLeast(0)
        obstacleSnapshotMaxBlocks = config.getLong("performance.obstacle-snapshot.max-blocks-per-instance", 100_000L).coerceAtLeast(0L)
        instancePoolEnabled = config.getBoolean("performance.instance-pool.enable", true)
        instancePoolMinIdle = config.getInt("performance.instance-pool.min-idle", 2).coerceAtLeast(0)
        instancePoolMaxIdle = config.getInt("performance.instance-pool.max-idle", 4).coerceAtLeast(instancePoolMinIdle)
        protectionBlockBreak = config.getBoolean("protection.block-break", true)
        protectionBlockPlace = config.getBoolean("protection.block-place", true)
        protectionBlockInteract = config.getBoolean("protection.block-interact", true)
        mythicMobsHookEnabled = config.getBoolean("hooks.mythic-mobs", true)
        monsterRemoveOnCleanup = config.getBoolean("monster.remove-on-cleanup", true)
        teamMaxSize = config.getInt("team.max-size", 5).coerceAtLeast(1)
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
