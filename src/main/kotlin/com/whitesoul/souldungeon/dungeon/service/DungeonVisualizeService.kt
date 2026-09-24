package com.whitesoul.souldungeon.dungeon.service

import com.whitesoul.souldungeon.dungeon.model.DungeonArea
import com.whitesoul.souldungeon.dungeon.model.DungeonInstance
import com.whitesoul.souldungeon.dungeon.model.monster.DungeonMonsterPoint
import org.bukkit.Particle
import org.bukkit.entity.Player
import taboolib.common.platform.function.submit
import taboolib.common.platform.service.PlatformExecutor
import java.util.UUID
import kotlin.math.sqrt

/**
 * 编辑器的粒子可视化。
 *
 * 编辑者进入编辑实例后自动开启（默认只画刷怪点），每 10 tick 沿区域/障碍的立方体棱边
 * 与刷怪点画一圈粒子。粒子通过 Player#spawnParticle 发送，只对该玩家可见，
 * 因此不需要生成与回收实体。退出编辑模式或离开实例时任务被取消。
 */
object DungeonVisualizeService {

    /** 可视化目标。 */
    enum class Target {
        AREAS,
        OBSTACLES,
        SPAWNS,
    }

    private const val PERIOD_TICKS = 10L
    private const val LINE_STEP = 1.5
    private const val MAX_POINTS_PER_EDGE = 80

    private data class Session(
        val targets: MutableSet<Target>,
        val task: PlatformExecutor.PlatformTask,
    )

    private val sessions = linkedMapOf<UUID, Session>()

    fun isActive(player: Player): Boolean = player.uniqueId in sessions

    fun activeTargets(player: Player): Set<Target> = sessions[player.uniqueId]?.targets?.toSet().orEmpty()

    /** 开启可视化。已开启时替换为目标集合；集合为空等同于关闭。 */
    fun start(player: Player, targets: Set<Target>) {
        stop(player)
        if (targets.isEmpty()) {
            return
        }
        val chosen = targets.toMutableSet()
        val task = submit(period = PERIOD_TICKS) {
            val instance = DungeonRuntime.getInstance(player)
            if (instance == null || !DungeonEditorService.isEditing(player)) {
                stop(player)
                return@submit
            }
            draw(player, instance, chosen)
        }
        sessions[player.uniqueId] = Session(chosen, task)
    }

    fun stop(player: Player) = stop(player.uniqueId)

    fun stop(uuid: UUID) {
        sessions.remove(uuid)?.task?.cancel()
    }

    fun stopAll() {
        sessions.values.forEach { it.task.cancel() }
        sessions.clear()
    }

    private fun draw(player: Player, instance: DungeonInstance, targets: Set<Target>) {
        if (Target.AREAS in targets) {
            instance.definition.areas.values.forEach { area -> drawArea(player, area) }
        }
        if (Target.OBSTACLES in targets) {
            instance.definition.obstacles.values.forEach { area -> drawArea(player, area) }
        }
        if (Target.SPAWNS in targets) {
            instance.definition.stages.values.forEach { stage ->
                stage.spawnRules.forEach { rule -> drawSpawnPoint(player, rule.point) }
            }
        }
    }

    /** 画立方体的 12 条棱。 */
    private fun drawArea(player: Player, area: DungeonArea) {
        val xs = doubleArrayOf(area.minX, area.maxX)
        val ys = doubleArrayOf(area.minY, area.maxY)
        val zs = doubleArrayOf(area.minZ, area.maxZ)
        for (x in xs) {
            for (y in ys) {
                drawLine(player, x, y, area.minZ, x, y, area.maxZ)
            }
        }
        for (x in xs) {
            for (z in zs) {
                drawLine(player, x, area.minY, z, x, area.maxY, z)
            }
        }
        for (y in ys) {
            for (z in zs) {
                drawLine(player, area.minX, y, z, area.maxX, y, z)
            }
        }
    }

    /** 画刷怪点的地面方框与一根竖线，便于判断实际站位与朝向。 */
    private fun drawSpawnPoint(player: Player, point: DungeonMonsterPoint) {
        val radius = 0.6
        val y = point.y
        drawLine(player, point.x - radius, y, point.z - radius, point.x + radius, y, point.z - radius)
        drawLine(player, point.x - radius, y, point.z + radius, point.x + radius, y, point.z + radius)
        drawLine(player, point.x - radius, y, point.z - radius, point.x - radius, y, point.z + radius)
        drawLine(player, point.x + radius, y, point.z - radius, point.x + radius, y, point.z + radius)
        drawLine(player, point.x, y, point.z, point.x, y + 1.5, point.z)
    }

    private fun drawLine(
        player: Player,
        x1: Double,
        y1: Double,
        z1: Double,
        x2: Double,
        y2: Double,
        z2: Double,
    ) {
        val dx = x2 - x1
        val dy = y2 - y1
        val dz = z2 - z1
        val length = sqrt(dx * dx + dy * dy + dz * dz)
        val steps = (length / LINE_STEP).toInt().coerceIn(1, MAX_POINTS_PER_EDGE)
        for (index in 0..steps) {
            val ratio = index.toDouble() / steps
            player.spawnParticle(
                Particle.END_ROD,
                x1 + dx * ratio,
                y1 + dy * ratio,
                z1 + dz * ratio,
                1,
                0.0,
                0.0,
                0.0,
                0.0,
            )
        }
    }
}
