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
        val world = Bukkit.getWorld(worldName)
        // 世界的实际目录不一定等于 worldContainer/<世界名>（自定义目录、多世界插件）。
        val source = world?.worldFolder ?: File(Bukkit.getWorldContainer(), worldName)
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

        // 复制前必须让区块数据真正落盘，否则异步复制可能读到写了一半的 region 文件。
        flushWorldData()
        submitAsync {
            val outcome = runCatching {
                val sourceStats = FileCopy.collectChunkWorldTemplateStats(source)
                FileCopy.copyChunkWorldDirectory(source, target)
                val targetStats = FileCopy.collectChunkWorldTemplateStats(target)
                if (sourceStats.fileCount == targetStats.fileCount && sourceStats.bytes == targetStats.bytes) {
                    ImportOutcome.Verified(targetStats)
                } else {
                    FileCopy.deleteDirectory(target)
                    ImportOutcome.Failed(
                        "导入地图失败：复制结果与源世界不一致（文件数 ${sourceStats.fileCount} → ${targetStats.fileCount}，" +
                            "字节 ${sourceStats.bytes} → ${targetStats.bytes}），已回滚。请先执行 /save-all flush 后重试。"
                    )
                }
            }.getOrElse { throwable ->
                runCatching { FileCopy.deleteDirectory(target) }
                ImportOutcome.Failed("导入地图失败：${throwable.message ?: throwable.javaClass.simpleName}")
            }

            submit {
                val result = when (outcome) {
                    is ImportOutcome.Verified -> {
                        val configMessage = createDefaultDungeonConfig(worldName)
                        DungeonOperationResult.success(
                            "地图 $worldName 已导入到 ${target.path}" +
                                "（${outcome.stats.fileCount} 个文件，其中 ${outcome.stats.regionFiles} 个 region），$configMessage"
                        )
                    }

                    is ImportOutcome.Failed -> DungeonOperationResult.failure(outcome.message)
                }
                future.complete(result)
            }
        }
    }

    /**
     * 强制把区块数据写入磁盘。
     *
     * `World#save()` 只触发保存，并不保证返回时数据已经写完；而 region 文件是原地随机写的，
     * 边写边复制会得到撕裂的区块数据（副本里表现为地形碎片与虚空）。
     * `/save-all flush` 是原版命令，会阻塞到写入完成，代价是短暂冻结服务器。
     *
     * 这里不用 `World#save(boolean flush)`：编译期依赖的 Bukkit API 只有无参 `save()`。
     * 命令不可用时退回普通 `save()`，由导入后的文件数与字节数校验兜底。
     */
    internal fun flushWorldData() {
        val dispatched = runCatching {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "save-all flush")
        }.getOrElse { throwable ->
            Bukkit.getLogger().warning("[SoulDungeon] 执行 save-all flush 失败：${throwable.message}")
            false
        }
        if (!dispatched) {
            Bukkit.getLogger().warning("[SoulDungeon] save-all flush 不可用，退回 World#save()，导入结果将由文件校验兜底。")
            Bukkit.getWorlds().forEach { it.save() }
        }
    }

    private sealed interface ImportOutcome {

        data class Verified(val stats: FileCopy.TemplateStats) : ImportOutcome

        data class Failed(val message: String) : ImportOutcome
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
                    val world = createEmptyWorld(worldName)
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

    /**
     * 用空区块生成器创建或加载一个世界。
     *
     * 实例世界的地形完全来自模板的 region 数据，空生成器保证缺失区块不会生成多余地形；
     * `.schem` 导入也用同一个生成器来承接粘贴。
     */
    internal fun createEmptyWorld(worldName: String): World {
        val creator = WorldCreator(worldName)
        creator.generator(emptyChunkGenerator)
        creator.generateStructures(false)
        return Bukkit.createWorld(creator)
            ?: error("Bukkit 无法创建世界：$worldName")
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
        // loadChunk(..., generate = false) 失败说明模板里没有这些区块的数据，
        // 玩家走到那里只会看到虚空，所以明确告警而不是静默跳过。
        val failed = chunks.size - loaded
        if (failed > 0) {
            Bukkit.getLogger().warning(
                "[SoulDungeon] 实例世界 ${world.name} 有 $failed/${chunks.size} 个关键区块未加载成功，" +
                    "地图模板 maps/${definition.mapWorld} 可能缺少这些区块的数据。"
            )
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
        val spawn = Bukkit.getWorld(worldName)?.spawnLocation
        return writeDefaultDungeonConfig(
            dungeonId = worldName,
            spawnWorld = worldName,
            x = spawn?.x ?: 0.0,
            y = spawn?.y ?: 80.0,
            z = spawn?.z ?: 0.0,
            yaw = spawn?.yaw ?: 0f,
            pitch = spawn?.pitch ?: 0f,
        )
    }

    /**
     * 写入副本骨架配置，已存在时不覆盖。
     *
     * `.schem` 导入会在临时世界卸载之后调用它，所以出生点由调用方直接给出，而不是从已加载的世界读取。
     */
    internal fun writeDefaultDungeonConfig(
        dungeonId: String,
        spawnWorld: String,
        x: Double,
        y: Double,
        z: Double,
        yaw: Float,
        pitch: Float,
    ): String {
        val dungeonFolder = File(getDataFolder(), "dungeons/$dungeonId")
        val optionFile = File(dungeonFolder, "option.yml")
        if (optionFile.exists()) {
            return "副本默认配置已存在，未覆盖：dungeons/$dungeonId/option.yml"
        }
        dungeonFolder.mkdirs()
        val spawnText = "$spawnWorld,$x,$y,$z,$yaw,$pitch".yamlQuote()
        optionFile.writeText(buildDefaultDungeonConfig(dungeonId, spawnText), Charsets.UTF_8)
        return "已创建副本默认配置：dungeons/$dungeonId/option.yml"
    }

    private fun buildDefaultDungeonConfig(dungeonId: String, spawnText: String): String {
        return """
            # 副本显示名，用于命令提示和消息展示。
            display-name: ${dungeonId.yamlQuote()}
            # 副本介绍文本，/sd info 会按行显示。
            description:
              - "&7这是由 /sd import 或 /sd schem import 自动创建的默认副本配置。"
              - "&7每次挑战都会基于 maps/${dungeonId} 创建独立实例世界。"

            map:
              # 地图模式。INSTANCE 表示每次挑战都基于模板创建独立实例世界。
              mode: INSTANCE
              # 地图模板世界名，对应插件目录下 maps/${dungeonId}。
              world: ${dungeonId.yamlQuote()}

            # 副本出生点，格式：world,x,y,z,yaw,pitch。INSTANCE 模式下 world 会自动替换为实例世界名。
            spawn: $spawnText
            # 离开副本后的固定返回点。删除该节点则返回玩家进入副本前的位置。
            # leave-location: $spawnText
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
