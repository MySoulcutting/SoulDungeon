package com.whitesoul.souldungeon.dungeon.service

import com.sk89q.worldedit.math.BlockVector3
import com.whitesoul.souldungeon.dungeon.model.DungeonOperationResult
import com.whitesoul.souldungeon.hook.WorldEditHook
import com.whitesoul.souldungeon.util.FileCopy
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.World
import taboolib.common.platform.function.getDataFolder
import taboolib.common.platform.function.submit
import taboolib.common.platform.function.submitAsync
import java.io.File
import java.nio.file.Files
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CompletableFuture

/**
 * `.schem` 导入：把一个 WorldEdit 蓝图变成副本地图模板。
 *
 * 流程：读取蓝图 → 创建空世界 → 预载覆盖区块 → 粘贴 → 设置出生点 → 保存并卸载
 * → 目录落到 `maps/<副本ID>` → 生成副本配置。
 * 之后开本走的是和普通副本完全一样的实例池复制流程。
 *
 * 粘贴必须在主线程执行——WorldEdit 的 EditSession 绑定服务端世界，所以大蓝图会短暂卡顿。
 */
object DungeonSchemService {

    private const val SCHEM_EXTENSION = ".schem"
    private const val TEMP_WORLD_PREFIX = "sd_schem_"
    private val DUNGEON_ID_PATTERN = Regex("[a-z0-9_-]+")

    /** 蓝图存放目录：`plugins/SoulDungeon/schematics/`。 */
    val schematicFolder: File
        get() = File(getDataFolder(), "schematics")

    fun ensureFolder() {
        schematicFolder.mkdirs()
    }

    /** 已放置的蓝图名（不含扩展名），用于命令补全。 */
    fun availableSchematics(): List<String> {
        return schematicFolder.listFiles()
            ?.filter { it.isFile && it.name.lowercase(Locale.ROOT).endsWith(SCHEM_EXTENSION) }
            ?.map { it.name.substring(0, it.name.length - SCHEM_EXTENSION.length) }
            ?.sorted()
            .orEmpty()
    }

    /** 把 `schematics/<fileName>.schem` 导入为副本 [dungeonId] 的地图模板。 */
    fun importAsync(fileName: String, dungeonId: String): CompletableFuture<DungeonOperationResult> {
        val future = CompletableFuture<DungeonOperationResult>()
        if (!Bukkit.isPrimaryThread()) {
            submit { startImport(fileName, dungeonId, future) }
        } else {
            startImport(fileName, dungeonId, future)
        }
        return future
    }

    private fun startImport(fileName: String, rawDungeonId: String, future: CompletableFuture<DungeonOperationResult>) {
        if (!WorldEditHook.isAvailable()) {
            future.complete(DungeonOperationResult.failure("未安装或未启用 WorldEdit / FastAsyncWorldEdit，无法导入 .schem。"))
            return
        }

        val dungeonId = rawDungeonId.trim().lowercase(Locale.ROOT)
        if (!dungeonId.matches(DUNGEON_ID_PATTERN)) {
            future.complete(DungeonOperationResult.failure("副本 ID 只能包含小写字母、数字、下划线和连字符：$rawDungeonId"))
            return
        }

        val source = resolveSchematic(fileName)
        if (source == null) {
            future.complete(
                DungeonOperationResult.failure(
                    "找不到蓝图：schematics/${fileName}$SCHEM_EXTENSION（请把 .schem 文件放入 plugins/SoulDungeon/schematics/）"
                )
            )
            return
        }

        val targetFolder = File(getDataFolder(), "maps/$dungeonId")
        if (targetFolder.exists()) {
            future.complete(DungeonOperationResult.failure("地图模板 maps/$dungeonId 已存在，请先删除或换一个副本 ID。"))
            return
        }

        val clipboard = WorldEditHook.readSchematic(source).getOrElse { throwable ->
            future.complete(DungeonOperationResult.failure("读取蓝图失败：${describe(throwable)}"))
            return
        }

        val tempWorldName = TEMP_WORLD_PREFIX + dungeonId + "_" + UUID.randomUUID().toString().substring(0, 8)
        val tempFolder = File(Bukkit.getWorldContainer(), tempWorldName)
        val world = runCatching { DungeonMapService.createEmptyWorld(tempWorldName) }.getOrElse { throwable ->
            future.complete(DungeonOperationResult.failure("创建临时世界失败：${describe(throwable)}"))
            return
        }

        // 剪贴板的内部坐标就是保存时的原世界坐标，粘贴锚点是 clipboard.origin。
        val regionMin: BlockVector3 = clipboard.region.minimumPoint
        val dimensions: BlockVector3 = clipboard.dimensions
        // 出生点取复制时玩家所在的方块，它必然落在地图内部。
        val spawn = locationOf(world, clipboard.origin)

        preloadRegionChunks(world, regionMin.x(), regionMin.z(), dimensions.x(), dimensions.z())

        val pasteResult = WorldEditHook.pasteAtOrigin(world, clipboard)
        if (pasteResult.isFailure) {
            discardWorld(world, tempWorldName, tempFolder)
            future.complete(DungeonOperationResult.failure("粘贴蓝图失败：${describe(pasteResult.exceptionOrNull())}"))
            return
        }

        world.spawnLocation = spawn

        // 必须先保存并卸载，目录才能安全地移动成模板。
        if (!Bukkit.unloadWorld(world, true)) {
            future.complete(DungeonOperationResult.failure("临时世界保存失败，副本未创建。"))
            return
        }

        submitAsync {
            val moved = runCatching {
                targetFolder.parentFile?.mkdirs()
                Files.move(tempFolder.toPath(), targetFolder.toPath())
            }
            submit {
                val result = moved.fold(
                    onSuccess = {
                        val configMessage = DungeonMapService.writeDefaultDungeonConfig(
                            dungeonId = dungeonId,
                            spawnWorld = dungeonId,
                            x = spawn.x,
                            y = spawn.y,
                            z = spawn.z,
                            yaw = spawn.yaw,
                            pitch = spawn.pitch,
                        )
                        DungeonOperationResult.success(
                            "已从 ${source.name} 导入副本 $dungeonId" +
                                "（尺寸 ${dimensions.x()}×${dimensions.y()}×${dimensions.z()}，" +
                                "出生点 ${spawn.blockX},${spawn.blockY},${spawn.blockZ}）。$configMessage"
                        )
                    },
                    onFailure = { throwable ->
                        runCatching { FileCopy.deleteDirectory(tempFolder) }
                        DungeonOperationResult.failure("模板目录写入失败：${describe(throwable)}")
                    },
                )
                future.complete(result)
            }
        }
    }

    /** 允许写 `名称` 或 `名称.schem`，并容忍扩展名大小写不一致。 */
    private fun resolveSchematic(fileName: String): File? {
        val trimmed = fileName.trim()
        if (trimmed.isEmpty()) {
            return null
        }
        val withExtension = if (trimmed.lowercase(Locale.ROOT).endsWith(SCHEM_EXTENSION)) {
            trimmed
        } else {
            trimmed + SCHEM_EXTENSION
        }
        val direct = File(schematicFolder, withExtension)
        if (direct.isFile) {
            return direct
        }
        return schematicFolder.listFiles()
            ?.firstOrNull { it.isFile && it.name.equals(withExtension, ignoreCase = true) }
    }

    /**
     * 预载蓝图覆盖到的区块。
     *
     * 空生成器生成空区块很快，先加载可以避免粘贴过程中逐个触发区块生成。
     */
    private fun preloadRegionChunks(world: World, minX: Int, minZ: Int, sizeX: Int, sizeZ: Int) {
        val minChunkX = minX shr 4
        val minChunkZ = minZ shr 4
        val maxChunkX = (minX + sizeX - 1) shr 4
        val maxChunkZ = (minZ + sizeZ - 1) shr 4
        for (chunkX in minChunkX..maxChunkX) {
            for (chunkZ in minChunkZ..maxChunkZ) {
                world.loadChunk(chunkX, chunkZ, true)
            }
        }
    }

    private fun locationOf(world: World, vector: BlockVector3): Location {
        return Location(world, vector.x() + 0.5, vector.y().toDouble(), vector.z() + 0.5)
    }

    /** 粘贴失败时清掉临时世界，避免留下半个世界。 */
    private fun discardWorld(world: World, worldName: String, folder: File) {
        runCatching { Bukkit.unloadWorld(world, false) }
        runCatching { FileCopy.deleteDirectory(folder) }
        if (Bukkit.getWorld(worldName) != null) {
            Bukkit.getLogger().warning("[SoulDungeon] 临时世界 $worldName 未能卸载，请手动检查。")
        }
    }

    private fun describe(throwable: Throwable?): String {
        return throwable?.message ?: throwable?.javaClass?.simpleName ?: "未知错误"
    }
}
