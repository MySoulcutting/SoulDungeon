package com.whitesoul.souldungeon.dungeon.model

import org.bukkit.Location
import org.bukkit.util.Vector

/**
 * 地牢区域，由两个对角点构成的立方体。
 */
data class DungeonArea(
    val id: String,
    val x1: Double,
    val y1: Double,
    val z1: Double,
    val x2: Double,
    val y2: Double,
    val z2: Double,
) {

    val minX: Double = kotlin.math.min(x1, x2)
    val maxX: Double = kotlin.math.max(x1, x2)
    val minY: Double = kotlin.math.min(y1, y2)
    val maxY: Double = kotlin.math.max(y1, y2)
    val minZ: Double = kotlin.math.min(z1, z2)
    val maxZ: Double = kotlin.math.max(z1, z2)

    fun contains(location: Location): Boolean {
        val position: Vector = location.toVector()
        return position.x in minX..maxX && position.y in minY..maxY && position.z in minZ..maxZ
    }

    fun serialize(): String {
        return "${fmt(x1)},${fmt(y1)},${fmt(z1)}/${fmt(x2)},${fmt(y2)},${fmt(z2)}"
    }

    fun estimatedBlockCount(): Long {
        val sizeX = (kotlin.math.floor(maxX).toInt().toLong() - kotlin.math.floor(minX).toInt().toLong() + 1L).coerceAtLeast(0L)
        val sizeY = (maxY.toInt().toLong() - minY.toInt().toLong() + 1L).coerceAtLeast(0L)
        val sizeZ = (kotlin.math.floor(maxZ).toInt().toLong() - kotlin.math.floor(minZ).toInt().toLong() + 1L).coerceAtLeast(0L)
        return saturatedMultiply(saturatedMultiply(sizeX, sizeY), sizeZ)
    }

    private fun saturatedMultiply(left: Long, right: Long): Long {
        if (left == 0L || right == 0L) {
            return 0L
        }
        return if (left > Long.MAX_VALUE / right) Long.MAX_VALUE else left * right
    }

    private fun fmt(value: Double): String {
        return if (value == value.toLong().toDouble()) value.toLong().toString() else value.toString()
    }

    companion object {

        /**
         * 解析 "x1,y1,z1/x2,y2,z2" 格式的区域。
         */
        fun parse(id: String, raw: String?): DungeonArea? {
            if (raw.isNullOrBlank()) {
                return null
            }
            val corners = raw.split('/')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            if (corners.size != 2) {
                return null
            }
            val first = parseCorner(corners[0]) ?: return null
            val second = parseCorner(corners[1]) ?: return null
            return DungeonArea(
                id = id,
                x1 = first.first,
                y1 = first.second,
                z1 = first.third,
                x2 = second.first,
                y2 = second.second,
                z2 = second.third,
            )
        }

        private fun parseCorner(raw: String): Triple<Double, Double, Double>? {
            val parts = raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.size != 3) {
                return null
            }
            val x = parts[0].toDoubleOrNull() ?: return null
            val y = parts[1].toDoubleOrNull() ?: return null
            val z = parts[2].toDoubleOrNull() ?: return null
            return Triple(x, y, z)
        }
    }
}
