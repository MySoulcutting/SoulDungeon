package com.whitesoul.souldungeon.dungeon.model

import org.bukkit.Bukkit
import org.bukkit.Location as BukkitLocation

data class DungeonLocation(
    val world: String,
    val x: Double,
    val y: Double,
    val z: Double,
    val yaw: Float = 0f,
    val pitch: Float = 0f,
) {

    fun toBukkitLocation(): BukkitLocation? {
        val bukkitWorld = Bukkit.getWorld(world) ?: return null
        return BukkitLocation(bukkitWorld, x, y, z, yaw, pitch)
    }

    fun serialize(): String {
        return "$world,$x,$y,$z,$yaw,$pitch"
    }

    fun withWorld(world: String): DungeonLocation {
        return copy(world = world)
    }

    companion object {

        fun fromBukkit(location: BukkitLocation): DungeonLocation {
            return DungeonLocation(
                world = location.world?.name ?: "world",
                x = location.x,
                y = location.y,
                z = location.z,
                yaw = location.yaw,
                pitch = location.pitch,
            )
        }

        fun parse(raw: String?): DungeonLocation? {
            if (raw.isNullOrBlank()) {
                return null
            }
            val parts = raw.split(',').map { it.trim() }
            if (parts.size < 4) {
                return null
            }
            val x = parts.getOrNull(1)?.toDoubleOrNull() ?: return null
            val y = parts.getOrNull(2)?.toDoubleOrNull() ?: return null
            val z = parts.getOrNull(3)?.toDoubleOrNull() ?: return null
            val yaw = parts.getOrNull(4)?.toFloatOrNull() ?: 0f
            val pitch = parts.getOrNull(5)?.toFloatOrNull() ?: 0f
            return DungeonLocation(parts[0], x, y, z, yaw, pitch)
        }
    }
}
