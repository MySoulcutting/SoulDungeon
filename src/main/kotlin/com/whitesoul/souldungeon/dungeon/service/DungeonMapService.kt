package com.whitesoul.souldungeon.dungeon.service

import com.whitesoul.souldungeon.config.SoulDungeonSettings
import com.whitesoul.souldungeon.dungeon.model.DungeonDefinition
import com.whitesoul.souldungeon.dungeon.model.DungeonOperationResult
import com.whitesoul.souldungeon.dungeon.model.DungeonWorldCreateStats
import com.whitesoul.souldungeon.dungeon.model.DungeonWorldInstance
import com.whitesoul.souldungeon.util.FileCopy
import org.bukkit.Bukkit
import org.bukkit.World
import org.bukkit.WorldCreator
import org.bukkit.generator.BlockPopulator
import org.bukkit.generator.ChunkGenerator
import org.bukkit.generator.WorldInfo
import taboolib.common.platform.function.getDataFolder
import taboolib.common.platform.function.submit
import taboolib.common.platform.function.submitAsync
import java.io.File
import java.util.Random
import java.util.concurrent.CompletableFuture
import kotlin.math.floor

object DungeonMapService {

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    private val emptyChunkGenerator = object : ChunkGenerator() {
        override fun isParallelCapable(): Boolean = true

        override fun canSpawn(world: World, x: Int, z: Int): Boolean = true

        override fun getDefaultPopulators(world: World): MutableList<BlockPopulator> = mutableListOf()

        override fun generateChunkData(world: World, random: Random, x: Int, z: Int, biome: BiomeGrid): ChunkData {
            return createChunkData(world)
        }

        override fun shouldGenerateNoise(): Boolean = false

        override fun shouldGenerateNoise(worldInfo: WorldInfo, random: Random, chunkX: Int, chunkZ: Int): Boolean = false

        override fun shouldGenerateSurface(): Boolean = false

        override fun shouldGenerateSurface(worldInfo: WorldInfo, random: Random, chunkX: Int, chunkZ: Int): Boolean = false

        override fun shouldGenerateBedrock(): Boolean = false

        override fun shouldGenerateCaves(): Boolean = false

        override fun shouldGenerateCaves(worldInfo: WorldInfo, random: Random, chunkX: Int, chunkZ: Int): Boolean = false

        override fun shouldGenerateDecorations(): Boolean = false

        override fun shouldGenerateDecorations(worldInfo: WorldInfo, random: Random, chunkX: Int, chunkZ: Int): Boolean = false

        override fun shouldGenerateMobs(): Boolean = false

        override fun shouldGenerateMobs(worldInfo: WorldInfo, random: Random, chunkX: Int, chunkZ: Int): Boolean = false

        override fun shouldGenerateStructures(): Boolean = false

        override fun shouldGenerateStructures(worldInfo: WorldInfo, random: Random, chunkX: Int, chunkZ: Int): Boolean = false
    }

    fun importWorldAsync(worldName: String): CompletableFuture<DungeonOperationResult> {
        val future = CompletableFuture<DungeonOperationResult>()
        if (!Bukkit.isPrimaryThread()) {
            submit { startWorldImport(worldName, future) }
        } else {
            startWorldImport(worldName, future)
        }
        return future
    }

    private fun startWorldImport(worldName: String, future: CompletableFuture<DungeonOperationResult>) {
        val source = File(Bukkit.getWorldContainer(), worldName)
        if (!source.exists() || !source.isDirectory) {
            future.complete(DungeonOperationResult.failure("找不到世界目录：${source.path}"))
            return
        }

        val target = getTemplateFolder(worldName)
        if (target.exists()) {
            val configMessage = createDefaultDungeonConfig(worldName)
            future.complete(DungeonOperationResult.success("地图模板 maps/$worldName 已存在，$configMessage"))
            return
        }

        // 先在主线程刷新已加载世界，再将大量文件复制移到异步线程。
        Bukkit.getWorld(worldName)?.save()
        submitAsync {
            val copyResult = runCatching { FileCopy.copyChunkWorldDirectory(source, target) }
                .onFailure { runCatching { FileCopy.deleteDirectory(target) } }
            submit {
                val result = copyResult.fold(
                    onSuccess = {
                        val configMessage = createDefaultDungeonConfig(worldName)
                        DungeonOperationResult.success("地图 $worldName 的区块数据已导入到 ${target.path}，$configMessage")
                    },
                    onFailure = { throwable ->
                        DungeonOperationResult.failure("导入地图失败：${throwable.message ?: throwable.javaClass.simpleName}")
                    },
                )
                future.complete(result)
            }
        }
    }

    @Suppress("DEPRECATION")
    fun createInstanceWorldAsync(definition: DungeonDefinition, instanceId: String): CompletableFuture<Result<DungeonWorldInstance>> {
        val future = CompletableFuture<Result<DungeonWorldInstance>>()
        val template = getTemplateFolder(definition.mapWorld)
        if (!template.exists() || !template.isDirectory) {
            future.complete(Result.failure(IllegalStateException("找不到地图模板 maps/${definition.mapWorld}，请先使用 /sd import ${definition.mapWorld} 导入。")))
            return future
        }

        val worldName = buildInstanceWorldName(instanceId)
        val target = File(Bukkit.getWorldContainer(), worldName)
        if (target.exists()) {
            future.complete(Result.failure(IllegalStateException("实例世界目录已存在：${target.path}")))
            return future
        }

        val totalStart = System.nanoTime()
        submitAsync {
            val asyncStart = System.nanoTime()
            val copied = runCatching {
                val templateStats = FileCopy.collectChunkWorldTemplateStats(template)
                val copyStart = System.nanoTime()
                FileCopy.copyChunkWorldDirectory(template, target)
                CopiedWorldData(
                    templateStats = templateStats,
                    asyncMillis = elapsedMillis(asyncStart),
                    copyMillis = elapsedMillis(copyStart),
                )
            }.getOrElse { throwable ->
                runCatching { FileCopy.deleteDirectory(target) }
                completeOnMain(future, Result.failure(throwable))
                return@submitAsync
            }

            submit {
                val mainThreadStart = System.nanoTime()
                val result = runCatching {
                    val loadStart = System.nanoTime()
                    val world = loadInstanceWorld(worldName)
                    val loadMillis = elapsedMillis(loadStart)
                    if (!world.name.equals(worldName, ignoreCase = true)) {
                        error("实例世界名异常：期望 $worldName，实际 ${world.name}")
                    }
                    world.setAutoSave(false)

                    val preloadStart = System.nanoTime()
                    val preloadedChunks = preloadKeyChunks(world, definition)
                    val preloadMillis = elapsedMillis(preloadStart)
                    val stats = DungeonWorldCreateStats(
                        templateFileCount = copied.templateStats.fileCount,
                        templateBytes = copied.templateStats.bytes,
                        templateRegionFiles = copied.templateStats.regionFiles,
                        asyncMillis = copied.asyncMillis,
                        mainThreadMillis = elapsedMillis(mainThreadStart),
                        copyMillis = copied.copyMillis,
                        loadMillis = loadMillis,
                        preloadMillis = preloadMillis,
                        totalMillis = elapsedMillis(totalStart),
                        preloadedChunks = preloadedChunks,
                    )
                    DungeonWorldInstance(world.name, target, stats)
                }
                result.onFailure {
                    destroyInstanceWorld(worldName, target, asyncDelete = true)
                }
                future.complete(result)
            }
        }
        return future
    }

    fun collectTemplateStats(definition: DungeonDefinition): Result<FileCopy.TemplateStats> {
        val template = getTemplateFolder(definition.mapWorld)
        if (!template.exists() || !template.isDirectory) {
            return Result.failure(IllegalStateException("找不到地图模板 maps/${definition.mapWorld}"))
        }
        return runCatching { FileCopy.collectChunkWorldTemplateStats(template) }
    }

    @Suppress("DEPRECATION")
    fun destroyInstanceWorld(worldName: String?, folder: File?, asyncDelete: Boolean = true, deleteFolder: Boolean = true) {
        if (worldName.isNullOrBlank() || folder == null) {
            return
        }
        if (!Bukkit.isPrimaryThread()) {
            submit {
                destroyInstanceWorld(worldName, folder, asyncDelete, deleteFolder)
            }
            return
        }
        val world = Bukkit.getWorld(worldName)
        if (world != null) {
            world.setAutoSave(false)
            if (!Bukkit.unloadWorld(world, false)) {
                Bukkit.getLogger().warning("[SoulDungeon] 实例世界 $worldName 卸载失败，已跳过目录删除以避免损坏正在使用的世界。")
                return
            }
        }
        if (!deleteFolder) {
            return
        }
        if (asyncDelete) {
            submitAsync {
                FileCopy.deleteDirectory(folder)
            }
        } else {
            FileCopy.deleteDirectory(folder)
        }
    }

    private fun loadInstanceWorld(worldName: String): World {
        val creator = WorldCreator(worldName)
        creator.generator(emptyChunkGenerator)
        creator.generateStructures(false)
        return Bukkit.createWorld(creator)
            ?: error("Bukkit 无法加载实例世界：$worldName")
    }

    private fun preloadKeyChunks(world: World, definition: DungeonDefinition): Int {
        val chunks = linkedSetOf<Pair<Int, Int>>()
        val preloadRadius = SoulDungeonSettings.chunkPreloadRadius
        addPreloadArea(chunks, definition.spawn.x, definition.spawn.z, preloadRadius)
        definition.stages.values.forEach { stage ->
            stage.spawnRules.forEach { rule ->
                addPreloadArea(chunks, rule.point.x, rule.point.z, preloadRadius)
            }
        }

        var loaded = 0
        chunks.forEach { (chunkX, chunkZ) ->
            if (world.loadChunk(chunkX, chunkZ, false)) {
                loaded++
            }
        }
        return loaded
    }

    private fun addPreloadArea(chunks: MutableSet<Pair<Int, Int>>, x: Double, z: Double, radius: Int) {
        val centerX = blockToChunk(x)
        val centerZ = blockToChunk(z)
        val safeRadius = radius.coerceAtLeast(0)
        for (offsetX in -safeRadius..safeRadius) {
            for (offsetZ in -safeRadius..safeRadius) {
                chunks += centerX + offsetX to centerZ + offsetZ
            }
        }
    }

    private fun blockToChunk(value: Double): Int {
        return floor(value).toInt() shr 4
    }

    private fun completeOnMain(future: CompletableFuture<Result<DungeonWorldInstance>>, result: Result<DungeonWorldInstance>) {
        if (Bukkit.isPrimaryThread()) {
            future.complete(result)
        } else {
            submit {
                future.complete(result)
            }
        }
    }

    private fun createDefaultDungeonConfig(worldName: String): String {
        val dungeonFolder = File(getDataFolder(), "dungeons/$worldName")
        val optionFile = File(dungeonFolder, "option.yml")
        if (optionFile.exists()) {
            return "副本默认配置已存在，未覆盖：dungeons/$worldName/option.yml"
        }

        dungeonFolder.mkdirs()
        optionFile.writeText(buildDefaultDungeonConfig(worldName), Charsets.UTF_8)
        return "已创建副本默认配置：dungeons/$worldName/option.yml"
    }

    private fun buildDefaultDungeonConfig(worldName: String): String {
        val spawn = Bukkit.getWorld(worldName)?.spawnLocation
        val x = spawn?.x ?: 0.0
        val y = spawn?.y ?: 80.0
        val z = spawn?.z ?: 0.0
        val yaw = spawn?.yaw ?: 0f
        val pitch = spawn?.pitch ?: 0f
        return """
            # 副本显示名，用于命令提示和消息展示。
            display-name: ${worldName.yamlQuote()}
            # 副本介绍文本，/sd info 会按行显示。
            description:
              - "&7这是由 /sd import 自动创建的默认副本配置。"
              - "&7每次挑战都会基于 maps/${worldName} 创建独立实例世界。"

            map:
              # 地图模式。INSTANCE 表示每次挑战都基于模板创建独立实例世界。
              mode: INSTANCE
              # 地图模板世界名，对应插件目录下 maps/${worldName}。
              world: ${worldName.yamlQuote()}

            # 副本出生点，格式：world,x,y,z,yaw,pitch。INSTANCE 模式下 world 会自动替换为实例世界名。
            spawn: ${"$worldName,$x,$y,$z,$yaw,$pitch".yamlQuote()}
            # 离开副本后的固定返回点。删除该节点则返回玩家进入副本前的位置。
            # leave-location: ${"$worldName,$x,$y,$z,$yaw,$pitch".yamlQuote()}
        """.trimIndent() + "\n"
    }

    private fun elapsedMillis(started: Long): Double {
        return (System.nanoTime() - started) / 1_000_000.0
    }

    private fun String.yamlQuote(): String {
        return "\"${replace("\\", "\\\\").replace("\"", "\\\"")}\""
    }

    private fun getTemplateFolder(worldName: String): File {
        return File(getDataFolder(), "maps/$worldName")
    }

    private fun buildInstanceWorldName(instanceId: String): String {
        return "${SoulDungeonSettings.instanceWorldFolder}/$instanceId"
    }

    private data class CopiedWorldData(
        val templateStats: FileCopy.TemplateStats,
        val asyncMillis: Double,
        val copyMillis: Double,
    )
}
