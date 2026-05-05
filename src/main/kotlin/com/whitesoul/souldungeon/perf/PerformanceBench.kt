package com.whitesoul.souldungeon.perf

import com.whitesoul.souldungeon.dungeon.model.DungeonDefinition
import com.whitesoul.souldungeon.dungeon.model.DungeonLoadReport
import com.whitesoul.souldungeon.dungeon.service.DungeonMapService
import com.whitesoul.souldungeon.dungeon.service.DungeonRuntime
import com.whitesoul.souldungeon.dungeon.service.DungeonService
import com.whitesoul.souldungeon.util.FileCopy
import org.bukkit.Bukkit
import java.util.UUID
import kotlin.math.max

object PerformanceBench {

    private const val MAX_MAP_BENCH_TIMES = 20

    fun benchMap(definition: DungeonDefinition, rawTimes: Int, callback: (MapBenchReport) -> Unit) {
        val times = rawTimes.coerceIn(1, MAX_MAP_BENCH_TIMES)
        val started = System.nanoTime()
        val memoryBefore = MemorySnapshot.current()
        val templateStats = DungeonMapService.collectTemplateStats(definition).getOrDefault(FileCopy.TemplateStats())
        val rounds = arrayListOf<MapBenchRound>()

        fun complete() {
            callback(
                MapBenchReport(
                    dungeonId = definition.id,
                    templateWorld = definition.mapWorld,
                    requestedTimes = rawTimes,
                    actualTimes = times,
                    totalMillis = elapsedMillis(started),
                    memoryBefore = memoryBefore,
                    memoryAfter = MemorySnapshot.current(),
                    templateStats = templateStats,
                    rounds = rounds,
                )
            )
        }

        fun runRound(index: Int) {
            if (index >= times) {
                complete()
                return
            }

            val instanceId = "bench-${definition.id.lowercase()}-${UUID.randomUUID().toString().substring(0, 8)}"
            val createStart = System.nanoTime()
            DungeonMapService.createInstanceWorldAsync(definition, instanceId).thenAccept { result ->
                val worldInstance = result.getOrElse { throwable ->
                    rounds += MapBenchRound(
                        index = index + 1,
                        success = false,
                        worldName = instanceId,
                        createMillis = elapsedMillis(createStart),
                        asyncMillis = 0.0,
                        mainThreadMillis = 0.0,
                        copyMillis = 0.0,
                        loadMillis = 0.0,
                        preloadMillis = 0.0,
                        preloadedChunks = 0,
                        destroyMillis = 0.0,
                        error = throwable.message ?: throwable.javaClass.simpleName,
                    )
                    runRound(index + 1)
                    return@thenAccept
                }
                val createMillis = elapsedMillis(createStart)
                val destroyStart = System.nanoTime()
                DungeonMapService.destroyInstanceWorld(worldInstance.worldName, worldInstance.folder)
                val destroyMillis = elapsedMillis(destroyStart)
                val stats = worldInstance.createStats
                rounds += MapBenchRound(
                    index = index + 1,
                    success = true,
                    worldName = worldInstance.worldName,
                    createMillis = createMillis,
                    asyncMillis = stats.asyncMillis,
                    mainThreadMillis = stats.mainThreadMillis,
                    copyMillis = stats.copyMillis,
                    loadMillis = stats.loadMillis,
                    preloadMillis = stats.preloadMillis,
                    preloadedChunks = stats.preloadedChunks,
                    destroyMillis = destroyMillis,
                    error = null,
                )
                runRound(index + 1)
            }
        }

        runRound(0)
    }

    fun benchLoad(): LoadBenchReport {
        val memoryBefore = MemorySnapshot.current()
        val started = System.nanoTime()
        val report = DungeonService.reload()
        return LoadBenchReport(
            totalMillis = elapsedMillis(started),
            memoryBefore = memoryBefore,
            memoryAfter = MemorySnapshot.current(),
            report = report,
        )
    }

    fun runtimeStats(): RuntimeBenchReport {
        return RuntimeBenchReport(
            runningInstances = DungeonRuntime.runningInstances.size,
            trackedPlayers = DungeonRuntime.trackedPlayers,
            loadedWorlds = Bukkit.getWorlds().size,
            memory = MemorySnapshot.current(),
        )
    }

    private fun elapsedMillis(started: Long): Double {
        return (System.nanoTime() - started) / 1_000_000.0
    }

    data class MapBenchReport(
        val dungeonId: String,
        val templateWorld: String,
        val requestedTimes: Int,
        val actualTimes: Int,
        val totalMillis: Double,
        val memoryBefore: MemorySnapshot,
        val memoryAfter: MemorySnapshot,
        val templateStats: FileCopy.TemplateStats,
        val rounds: List<MapBenchRound>,
    ) {

        val successCount: Int = rounds.count { it.success }
        val failureCount: Int = rounds.count { !it.success }
        val createTimes: List<Double> = rounds.filter { it.success }.map { it.createMillis }
        val asyncTimes: List<Double> = rounds.filter { it.success }.map { it.asyncMillis }
        val mainThreadTimes: List<Double> = rounds.filter { it.success }.map { it.mainThreadMillis }
        val copyTimes: List<Double> = rounds.filter { it.success }.map { it.copyMillis }
        val loadTimes: List<Double> = rounds.filter { it.success }.map { it.loadMillis }
        val preloadTimes: List<Double> = rounds.filter { it.success }.map { it.preloadMillis }
        val destroyTimes: List<Double> = rounds.filter { it.success }.map { it.destroyMillis }

        fun averageCreateMillis(): Double {
            return createTimes.averageOrZero()
        }

        fun minCreateMillis(): Double {
            return createTimes.minOrNull() ?: 0.0
        }

        fun maxCreateMillis(): Double {
            return createTimes.maxOrNull() ?: 0.0
        }

        fun averageAsyncMillis(): Double {
            return asyncTimes.averageOrZero()
        }

        fun averageMainThreadMillis(): Double {
            return mainThreadTimes.averageOrZero()
        }

        fun averageCopyMillis(): Double {
            return copyTimes.averageOrZero()
        }

        fun averageLoadMillis(): Double {
            return loadTimes.averageOrZero()
        }

        fun averagePreloadMillis(): Double {
            return preloadTimes.averageOrZero()
        }

        fun averagePreloadedChunks(): Double {
            val chunks = rounds.filter { it.success }.map { it.preloadedChunks.toDouble() }
            return chunks.averageOrZero()
        }

        fun averageDestroyMillis(): Double {
            return destroyTimes.averageOrZero()
        }
    }

    data class MapBenchRound(
        val index: Int,
        val success: Boolean,
        val worldName: String,
        val createMillis: Double,
        val asyncMillis: Double,
        val mainThreadMillis: Double,
        val copyMillis: Double,
        val loadMillis: Double,
        val preloadMillis: Double,
        val preloadedChunks: Int,
        val destroyMillis: Double,
        val error: String?,
    )

    data class LoadBenchReport(
        val totalMillis: Double,
        val memoryBefore: MemorySnapshot,
        val memoryAfter: MemorySnapshot,
        val report: DungeonLoadReport,
    )

    data class RuntimeBenchReport(
        val runningInstances: Int,
        val trackedPlayers: Int,
        val loadedWorlds: Int,
        val memory: MemorySnapshot,
    )

    data class MemorySnapshot(
        val usedBytes: Long,
        val totalBytes: Long,
        val maxBytes: Long,
    ) {

        val freeBytes: Long
            get() = max(0, totalBytes - usedBytes)

        companion object {

            fun current(): MemorySnapshot {
                val runtime = Runtime.getRuntime()
                return MemorySnapshot(
                    usedBytes = runtime.totalMemory() - runtime.freeMemory(),
                    totalBytes = runtime.totalMemory(),
                    maxBytes = runtime.maxMemory(),
                )
            }
        }
    }

    private fun List<Double>.averageOrZero(): Double {
        return if (isEmpty()) 0.0 else average()
    }
}
