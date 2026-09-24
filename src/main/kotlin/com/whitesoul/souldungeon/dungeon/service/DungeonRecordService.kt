package com.whitesoul.souldungeon.dungeon.service

import com.whitesoul.souldungeon.config.SoulDungeonSettings
import com.whitesoul.souldungeon.dungeon.model.DungeonInstance
import com.whitesoul.souldungeon.util.Message
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import taboolib.common.platform.function.getDataFolder
import taboolib.common.platform.function.submit
import taboolib.common.platform.function.submitAsync
import taboolib.common.platform.service.PlatformExecutor
import taboolib.module.configuration.Configuration
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDate
import java.util.UUID

/**
 * 玩家副本数据与通关记录服务。
 * 数据文件：plugins/SoulDungeon/data/players.yml（玩家维度）与 records（副本维度合并存储）。
 */
object DungeonRecordService {

    private lateinit var dataFile: File
    private lateinit var config: Configuration

    @Volatile
    private var dirty = false
    private val stateMonitor = Any()
    private val writeMonitor = Any()
    private var changeVersion = 0L
    private var saveTask: PlatformExecutor.PlatformTask? = null
    private var writeInProgress = false
    private var shuttingDown = false

    fun reload() {
        synchronized(stateMonitor) {
            saveTask?.cancel()
            saveTask = null
            dirty = false
            changeVersion = 0L
            writeInProgress = false
            shuttingDown = false
        }
        val folder = File(getDataFolder(), "data")
        if (!folder.exists()) {
            folder.mkdirs()
        }
        dataFile = File(folder, "players.yml")
        if (!dataFile.exists()) {
            dataFile.writeText("# SoulDungeon 玩家数据（自动生成，请勿随意修改）\n", Charsets.UTF_8)
        }
        config = Configuration.loadFromFile(dataFile)
    }

    // ---------- 每日挑战限制 ----------

    /**
     * 检查玩家今日挑战次数。返回 null 表示可进入，否则返回拒绝原因。
     */
    fun checkDailyLimit(player: Player, dungeonId: String, dailyLimit: Int): String? {
        if (dailyLimit <= 0) {
            return null
        }
        val used = dailyUsed(player.uniqueId, dungeonId)
        return if (used >= dailyLimit) {
            "你今日已挑战该副本 $used/$dailyLimit 次。"
        } else {
            null
        }
    }

    fun dailyUsed(uuid: UUID, dungeonId: String): Int {
        ensureLoaded()
        val raw = config.getString("players.$uuid.daily.$dungeonId") ?: return 0
        val parts = raw.split(':')
        if (parts.size != 2 || parts[0] != today()) {
            return 0
        }
        return parts[1].toIntOrNull() ?: 0
    }

    fun addDailyUsed(uuid: UUID, dungeonId: String) {
        ensureLoaded()
        val used = dailyUsed(uuid, dungeonId)
        config.set("players.$uuid.daily.$dungeonId", "${today()}:${used + 1}")
        markDirty()
    }

    /**
     * 实例完成初始化、玩家即将传送时计入一次挑战。
     */
    fun onEnter(instance: DungeonInstance) {
        instance.players.forEach { uuid -> addDailyUsed(uuid, instance.definition.id) }
    }

    // ---------- 首通 / 通关次数 / 最快记录 ----------

    fun isFirstClear(uuid: UUID, dungeonId: String): Boolean {
        ensureLoaded()
        return !config.getBoolean("players.$uuid.first-clear.$dungeonId", false)
    }

    fun markFirstClear(uuid: UUID, dungeonId: String) {
        ensureLoaded()
        config.set("players.$uuid.first-clear.$dungeonId", true)
        markDirty()
    }

    fun clearCount(uuid: UUID, dungeonId: String): Int {
        ensureLoaded()
        return config.getInt("players.$uuid.clear-count.$dungeonId", 0)
    }

    fun bestTime(uuid: UUID, dungeonId: String): Long? {
        ensureLoaded()
        val value = config.getLong("players.$uuid.best-time.$dungeonId", -1L)
        return if (value < 0) null else value
    }

    /**
     * 副本通关结算：玩家统计 + 副本维度记录（首通队伍/最快时间/总通关数）。
     */
    fun onComplete(instance: DungeonInstance) {
        ensureLoaded()
        val dungeonId = instance.definition.id
        val seconds = instance.elapsedSeconds()
        val teamNames = instance.players.mapNotNull { Bukkit.getOfflinePlayer(it).name }

        instance.players.forEach { uuid ->
            config.set("players.$uuid.name", Bukkit.getOfflinePlayer(uuid).name ?: uuid.toString())
            config.set("players.$uuid.clear-count.$dungeonId", clearCount(uuid, dungeonId) + 1)
            val best = bestTime(uuid, dungeonId)
            if (best == null || seconds < best) {
                config.set("players.$uuid.best-time.$dungeonId", seconds)
            }
            if (isFirstClear(uuid, dungeonId)) {
                markFirstClear(uuid, dungeonId)
            }
        }
        config.set("records.$dungeonId.clear-count", config.getInt("records.$dungeonId.clear-count", 0) + 1)
        if (!config.getBoolean("records.$dungeonId.first-clear.set", false)) {
            config.set("records.$dungeonId.first-clear.set", true)
            config.set("records.$dungeonId.first-clear.team", teamNames)
            config.set("records.$dungeonId.first-clear.time", seconds)
            config.set("records.$dungeonId.first-clear.date", today())
        }
        val recordBest = config.getLong("records.$dungeonId.best-time", -1L)
        if (recordBest < 0 || seconds < recordBest) {
            config.set("records.$dungeonId.best-time", seconds)
            config.set("records.$dungeonId.best-team", teamNames)
        }
        markDirty()
        if (SoulDungeonSettings.debug) {
            Bukkit.getConsoleSender().sendMessage(Message.prefixed("&7[Record] $dungeonId 通关结算完成：${teamNames.joinToString(",")}，${seconds}s"))
        }
    }

    fun recordLines(dungeonId: String): List<String> {
        ensureLoaded()
        val lines = arrayListOf<String>()
        val clearCount = config.getInt("records.$dungeonId.clear-count", 0)
        lines += "&7总通关次数：&f$clearCount"
        if (config.getBoolean("records.$dungeonId.first-clear.set", false)) {
            val team = config.getStringList("records.$dungeonId.first-clear.team")
            lines += "&7首通队伍：&f${team.joinToString("、")}"
            lines += "&7首通时间：&f${config.getString("records.$dungeonId.first-clear.date")} &7(${config.getLong("records.$dungeonId.first-clear.time")}s)"
        }
        val best = config.getLong("records.$dungeonId.best-time", -1L)
        if (best >= 0) {
            val team = config.getStringList("records.$dungeonId.best-team")
            lines += "&7最快通关：&f${best}s &7(&f${team.joinToString("、")}&7)"
        }
        return lines
    }

    private fun today(): String {
        return LocalDate.now().toString()
    }

    private fun markDirty() {
        synchronized(stateMonitor) {
            dirty = true
            changeVersion++
            scheduleSaveLocked()
        }
    }

    fun save() {
        if (!::config.isInitialized) {
            return
        }
        val snapshot: String
        val version: Long
        synchronized(stateMonitor) {
            saveTask?.cancel()
            saveTask = null
            if (!dirty) {
                return
            }
            snapshot = config.saveToString()
            version = changeVersion
        }
        val result = runCatching {
            synchronized(writeMonitor) { writeAtomically(snapshot) }
        }
        synchronized(stateMonitor) {
            if (result.isSuccess && version == changeVersion) {
                dirty = false
            }
        }
        result.onFailure { throwable -> logSaveFailure(throwable) }
    }

    private fun flushAsync() {
        if (!Bukkit.isPrimaryThread()) {
            submit { flushAsync() }
            return
        }
        val snapshot: String
        val version: Long
        synchronized(stateMonitor) {
            if (!dirty || writeInProgress || shuttingDown) {
                if (dirty && !shuttingDown) {
                    scheduleSaveLocked()
                }
                return
            }
            snapshot = config.saveToString()
            version = changeVersion
            writeInProgress = true
        }
        submitAsync {
            val result = runCatching {
                synchronized(writeMonitor) { writeAtomically(snapshot) }
            }
            submit {
                synchronized(stateMonitor) {
                    writeInProgress = false
                    if (result.isSuccess && version == changeVersion) {
                        dirty = false
                    }
                    if (dirty && !shuttingDown) {
                        scheduleSaveLocked()
                    }
                }
                result.onFailure { throwable -> logSaveFailure(throwable) }
            }
        }
    }

    private fun scheduleSaveLocked() {
        if (saveTask != null || shuttingDown) {
            return
        }
        saveTask = submit(delay = 60) {
            synchronized(stateMonitor) {
                if (saveTask === this) {
                    saveTask = null
                }
            }
            flushAsync()
        }
    }

    fun shutdown() {
        synchronized(stateMonitor) {
            shuttingDown = true
            saveTask?.cancel()
            saveTask = null
        }
        save()
    }

    private fun writeAtomically(content: String) {
        val parent = dataFile.parentFile
        parent?.mkdirs()
        val temporary = File(parent, "${dataFile.name}.tmp")
        Files.writeString(temporary.toPath(), content)
        try {
            Files.move(
                temporary.toPath(),
                dataFile.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temporary.toPath(), dataFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun logSaveFailure(throwable: Throwable) {
        Bukkit.getConsoleSender().sendMessage(
            Message.prefixed("&c[Record] 玩家数据保存失败：${throwable.message ?: throwable.javaClass.simpleName}"),
        )
    }

    private fun ensureLoaded() {
        if (!::config.isInitialized) {
            reload()
        }
    }
}
