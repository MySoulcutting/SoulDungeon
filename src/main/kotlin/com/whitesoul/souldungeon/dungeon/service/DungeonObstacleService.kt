package com.whitesoul.souldungeon.dungeon.service

import com.whitesoul.souldungeon.config.SoulDungeonSettings
import com.whitesoul.souldungeon.dungeon.model.DungeonInstance
import com.whitesoul.souldungeon.dungeon.model.DungeonOperationResult
import com.whitesoul.souldungeon.util.Message
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.block.BlockState
import taboolib.common.platform.function.submit

/**
 * 障碍物组系统（Obstacle 对齐）。
 * 实例创建时对全部障碍组区域做方块快照，delete 置空、restore 从快照恢复。
 */
object DungeonObstacleService {

    data class ObstacleSnapshot(
        val blocks: List<SnapshottedBlock>,
    ) {
        data class SnapshottedBlock(val state: BlockState)
    }

    /**
     * 实例启动时快照全部障碍组区域的方块。
     */
    fun snapshotAllBatched(instance: DungeonInstance, callback: (DungeonOperationResult) -> Unit) {
        val worldName = instance.worldName ?: run {
            callback(DungeonOperationResult.failure("实例世界未加载。"))
            return
        }
        val world = Bukkit.getWorld(worldName) ?: run {
            callback(DungeonOperationResult.failure("实例世界未加载。"))
            return
        }
        val limit = SoulDungeonSettings.obstacleSnapshotMaxBlocks
        var total = 0L
        instance.definition.obstacles.values.forEach { area ->
            val count = blockCount(world, area)
            if (count > limit - total) {
                callback(DungeonOperationResult.failure("障碍组快照共超过 $limit 个方块，已拒绝启动以避免主线程卡顿和内存溢出。"))
                return
            }
            total += count
        }

        val jobs = arrayListOf<SnapshotJob>()
        instance.definition.obstacles.forEach { (id, area) ->
            forEachCoordinate(world, area) { x, y, z -> jobs += SnapshotJob(id, x, y, z) }
        }
        if (jobs.isEmpty()) {
            callback(DungeonOperationResult.success("没有需要快照的障碍方块。", instance))
            return
        }

        val snapshots = linkedMapOf<String, MutableList<ObstacleSnapshot.SnapshottedBlock>>()
        var cursor = 0
        fun scheduleBatch() {
            val scheduled = submit(delay = 1) {
                instance.scheduledScriptTasks.remove(this)
                if (DungeonRuntime.getInstance(instance.id) !== instance || instance.state == com.whitesoul.souldungeon.dungeon.model.DungeonState.CLOSED) {
                    return@submit
                }
                val end = (cursor + SNAPSHOT_BLOCKS_PER_TICK).coerceAtMost(jobs.size)
                while (cursor < end) {
                    val job = jobs[cursor++]
                    snapshots.getOrPut(job.groupId) { arrayListOf() } +=
                        ObstacleSnapshot.SnapshottedBlock(world.getBlockAt(job.x, job.y, job.z).state)
                }
                if (cursor < jobs.size) {
                    scheduleBatch()
                } else {
                    snapshots.forEach { (id, blocks) -> instance.obstacleSnapshots[id] = ObstacleSnapshot(blocks) }
                    callback(DungeonOperationResult.success("已分批快照 $total 个障碍方块。", instance))
                }
            }
            instance.scheduledScriptTasks += scheduled
        }
        scheduleBatch()
    }

    fun delete(instance: DungeonInstance, groupId: String): DungeonOperationResult {
        val (id, area) = findObstacle(instance, groupId)
            ?: return DungeonOperationResult.failure("找不到障碍组：$groupId")
        val worldName = instance.worldName ?: return DungeonOperationResult.failure("实例世界未加载。")
        val world = Bukkit.getWorld(worldName) ?: return DungeonOperationResult.failure("实例世界未加载。")
        val air = Material.AIR.createBlockData()
        var count = 0
        forEachBlock(world, area) { x, y, z ->
            if (world.getBlockData(x, y, z).material != Material.AIR) {
                world.setBlockData(x, y, z, air)
                count++
            }
        }
        debug(instance, "障碍组 $id 已清除 $count 个方块。")
        return DungeonOperationResult.success("障碍组 $id 已清除 $count 个方块。", instance)
    }

    fun restore(instance: DungeonInstance, groupId: String): DungeonOperationResult {
        val (id, _) = findObstacle(instance, groupId)
            ?: return DungeonOperationResult.failure("找不到障碍组：$groupId")
        val snapshot = instance.obstacleSnapshots[id]
            ?: instance.obstacleSnapshots.entries.firstOrNull { it.key.equals(id, ignoreCase = true) }?.value
            ?: return DungeonOperationResult.failure("障碍组 $id 没有方块快照（实例启动时快照失败或区域为空）。")
        val worldName = instance.worldName ?: return DungeonOperationResult.failure("实例世界未加载。")
        if (Bukkit.getWorld(worldName) == null) {
            return DungeonOperationResult.failure("实例世界未加载。")
        }
        snapshot.blocks.forEach { block -> block.state.update(true, false) }
        debug(instance, "障碍组 $id 已恢复 ${snapshot.blocks.size} 个方块。")
        return DungeonOperationResult.success("障碍组 $id 已恢复 ${snapshot.blocks.size} 个方块。", instance)
    }

    /**
     * 设置单个临时方块，副本结束后随实例世界一同销毁。
     */
    fun setBlock(instance: DungeonInstance, x: Int, y: Int, z: Int, material: Material): DungeonOperationResult {
        val worldName = instance.worldName ?: return DungeonOperationResult.failure("实例世界未加载。")
        val world = Bukkit.getWorld(worldName) ?: return DungeonOperationResult.failure("实例世界未加载。")
        val block = world.getBlockAt(x, y, z)
        val key = "$x,$y,$z"
        instance.temporaryBlockSnapshots.putIfAbsent(key, block.state)
        block.type = material
        return DungeonOperationResult.success("已设置方块 $x,$y,$z = ${material.name}", instance)
    }

    fun cleanup(instance: DungeonInstance) {
        if (instance.definition.mapMode == com.whitesoul.souldungeon.dungeon.model.DungeonMapMode.STATIC) {
            instance.temporaryBlockSnapshots.values.forEach { state -> runCatching { state.update(true, false) } }
            instance.obstacleSnapshots.values
                .flatMap { it.blocks }
                .distinctBy { block -> block.state.x to (block.state.y to block.state.z) }
                .forEach { block -> runCatching { block.state.update(true, false) } }
        }
        instance.temporaryBlockSnapshots.clear()
        instance.obstacleSnapshots.clear()
    }

    private fun findObstacle(instance: DungeonInstance, groupId: String): Pair<String, com.whitesoul.souldungeon.dungeon.model.DungeonArea>? {
        val direct = instance.definition.obstacles[groupId]
        if (direct != null) {
            return groupId to direct
        }
        val entry = instance.definition.obstacles.entries.firstOrNull { it.key.equals(groupId, ignoreCase = true) }
        return entry?.toPair()
    }

    private inline fun forEachBlock(
        world: World,
        area: com.whitesoul.souldungeon.dungeon.model.DungeonArea,
        block: (Int, Int, Int) -> Unit,
    ) {
        forEachCoordinate(world, area, block)
    }

    private inline fun forEachCoordinate(
        world: World,
        area: com.whitesoul.souldungeon.dungeon.model.DungeonArea,
        block: (Int, Int, Int) -> Unit,
    ) {
        val minY = area.minY.toInt().coerceAtLeast(world.minHeight)
        val maxY = area.maxY.toInt().coerceAtMost(world.maxHeight - 1)
        val minX = kotlin.math.floor(area.minX).toInt()
        val maxX = kotlin.math.floor(area.maxX).toInt()
        val minZ = kotlin.math.floor(area.minZ).toInt()
        val maxZ = kotlin.math.floor(area.maxZ).toInt()
        for (x in minX..maxX) {
            for (y in minY..maxY) {
                for (z in minZ..maxZ) {
                    block(x, y, z)
                }
            }
        }
    }

    private fun blockCount(world: World, area: com.whitesoul.souldungeon.dungeon.model.DungeonArea): Long {
        val minY = area.minY.toInt().coerceAtLeast(world.minHeight)
        val maxY = area.maxY.toInt().coerceAtMost(world.maxHeight - 1)
        if (minY > maxY) {
            return 0L
        }
        val sizeX = kotlin.math.floor(area.maxX).toInt().toLong() - kotlin.math.floor(area.minX).toInt().toLong() + 1L
        val sizeY = maxY.toLong() - minY.toLong() + 1L
        val sizeZ = kotlin.math.floor(area.maxZ).toInt().toLong() - kotlin.math.floor(area.minZ).toInt().toLong() + 1L
        return saturatedMultiply(saturatedMultiply(sizeX.coerceAtLeast(0L), sizeY.coerceAtLeast(0L)), sizeZ.coerceAtLeast(0L))
    }

    private fun saturatedMultiply(left: Long, right: Long): Long {
        if (left == 0L || right == 0L) {
            return 0L
        }
        return if (left > Long.MAX_VALUE / right) Long.MAX_VALUE else left * right
    }

    private fun debug(instance: DungeonInstance, message: String) {
        if (SoulDungeonSettings.debug) {
            Bukkit.getConsoleSender().sendMessage(Message.prefixed("&7[Obstacle:${instance.id}] $message"))
        }
    }

    private data class SnapshotJob(val groupId: String, val x: Int, val y: Int, val z: Int)

    private const val SNAPSHOT_BLOCKS_PER_TICK = 2_000
}
