package com.whitesoul.souldungeon.dungeon.service

import com.whitesoul.souldungeon.dungeon.model.DungeonDefinition
import com.whitesoul.souldungeon.dungeon.model.DungeonLoadReport
import com.whitesoul.souldungeon.dungeon.model.DungeonLocation
import com.whitesoul.souldungeon.dungeon.model.DungeonMapMode
import taboolib.common.platform.function.getDataFolder
import taboolib.common.platform.function.releaseResourceFolder
import taboolib.module.configuration.Configuration
import java.io.File
import java.util.Locale

object DungeonService {

    private val dungeonMap = linkedMapOf<String, DungeonDefinition>()

    val dungeons: List<DungeonDefinition>
        get() = dungeonMap.values.toList()

    fun get(id: String): DungeonDefinition? {
        return dungeonMap[id.normalizeId()]
    }

    fun ids(): List<String> {
        return dungeonMap.keys.toList()
    }

    fun reload(): DungeonLoadReport {
        releaseDefaults()
        dungeonMap.clear()

        val dungeonFolder = File(getDataFolder(), "dungeons")
        if (!dungeonFolder.exists()) {
            dungeonFolder.mkdirs()
        }

        val errors = arrayListOf<String>()
        val folders = dungeonFolder.listFiles()
            ?.filter { it.isDirectory }
            ?.sortedBy { it.name }
            ?: emptyList()

        folders.forEach { folder ->
            val optionFile = File(folder, "option.yml")
            if (!optionFile.exists()) {
                return@forEach
            }
            val result = runCatching { loadDefinition(folder.name, optionFile) }
            result.onSuccess { definition ->
                dungeonMap[definition.id.normalizeId()] = definition
            }.onFailure { throwable ->
                errors += "${folder.name}: ${throwable.message ?: throwable.javaClass.simpleName}"
            }
        }

        return DungeonLoadReport(dungeonMap.size, errors.size, errors)
    }

    private fun releaseDefaults() {
        getDataFolder().mkdirs()
        releaseResourceFolder("dungeons")
    }

    private fun loadDefinition(id: String, file: File): DungeonDefinition {
        val config = Configuration.loadFromFile(file)
        val spawn = DungeonLocation.parse(config.getString("spawn"))
            ?: error("spawn 节点无效，格式应为 world,x,y,z,yaw,pitch")
        val leaveLocation = DungeonLocation.parse(config.getString("leave-location"))
        val mapWorld = config.getString("map.world", spawn.world) ?: spawn.world
        val monsterConfig = DungeonMonsterConfigLoader.load(File(file.parentFile, "monster.yml"))
        return DungeonDefinition(
            id = id,
            displayName = config.getString("display-name", id) ?: id,
            description = config.getStringList("description"),
            mapMode = DungeonMapMode.parse(config.getString("map.mode", DungeonMapMode.INSTANCE.name)),
            mapWorld = mapWorld,
            spawn = spawn,
            leaveLocation = leaveLocation,
            file = file,
            monsterGroups = monsterConfig.groups,
            scripts = monsterConfig.scripts,
        )
    }

    private fun String.normalizeId(): String {
        return lowercase(Locale.ROOT)
    }
}
