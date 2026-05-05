package com.whitesoul.souldungeon.dungeon.service

import com.whitesoul.souldungeon.dungeon.model.DungeonDefinition
import com.whitesoul.souldungeon.dungeon.model.DungeonOperationResult
import com.whitesoul.souldungeon.dungeon.model.DungeonWorldInstance
import com.whitesoul.souldungeon.util.FileCopy
import org.bukkit.Bukkit
import org.bukkit.WorldCreator
import taboolib.common.platform.function.getDataFolder
import taboolib.common.platform.function.submitAsync
import java.io.File

object DungeonMapService {

    fun importWorld(worldName: String): DungeonOperationResult {
        val source = File(Bukkit.getWorldContainer(), worldName)
        if (!source.exists() || !source.isDirectory) {
            return DungeonOperationResult.failure("找不到世界目录：${source.path}")
        }

        val target = getTemplateFolder(worldName)
        if (target.exists()) {
            val configMessage = createDefaultDungeonConfig(worldName)
            return DungeonOperationResult.success("地图模板 maps/$worldName 已存在，$configMessage")
        }

        return runCatching {
            FileCopy.copyChunkWorldDirectory(source, target)
            val configMessage = createDefaultDungeonConfig(worldName)
            DungeonOperationResult.success("地图 $worldName 的区块数据已导入到 ${target.path}，$configMessage")
        }.getOrElse { throwable ->
            DungeonOperationResult.failure("导入地图失败：${throwable.message ?: throwable.javaClass.simpleName}")
        }
    }

    fun createInstanceWorld(definition: DungeonDefinition, instanceId: String): Result<DungeonWorldInstance> {
        val template = getTemplateFolder(definition.mapWorld)
        if (!template.exists() || !template.isDirectory) {
            return Result.failure(IllegalStateException("找不到地图模板 maps/${definition.mapWorld}，请先使用 /sd import ${definition.mapWorld} 导入。"))
        }

        val worldName = instanceId
        val target = File(Bukkit.getWorldContainer(), worldName)
        if (target.exists()) {
            return Result.failure(IllegalStateException("实例世界目录已存在：${target.path}"))
        }

        return runCatching {
            FileCopy.copyChunkWorldDirectory(template, target)
            val world = Bukkit.createWorld(WorldCreator(worldName))
                ?: error("Bukkit 无法加载实例世界：$worldName")
            world.setAutoSave(false)
            if (!world.name.equals(worldName, ignoreCase = true)) {
                error("实例世界名异常：期望 $worldName，实际 ${world.name}")
            }
            DungeonWorldInstance(world.name, target)
        }.onFailure {
            destroyInstanceWorld(worldName, target, asyncDelete = false)
        }
    }

    fun destroyInstanceWorld(worldName: String?, folder: File?, asyncDelete: Boolean = true) {
        if (worldName.isNullOrBlank() || folder == null) {
            return
        }
        val world = Bukkit.getWorld(worldName)
        if (world != null) {
            world.setAutoSave(false)
            Bukkit.unloadWorld(world, false)
        }
        if (asyncDelete) {
            submitAsync {
                FileCopy.deleteDirectory(folder)
            }
        } else {
            FileCopy.deleteDirectory(folder)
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

            reward:
              # 通关后由控制台执行的命令，支持 <player>、<player:uuid>、<dungeon>、<instance>、<time> 等占位符。
              commands:
                - ${"say <player> 完成了副本 $worldName".yamlQuote()}
        """.trimIndent() + "\n"
    }

    private fun String.yamlQuote(): String {
        return "\"${replace("\\", "\\\\").replace("\"", "\\\"")}\""
    }

    private fun getTemplateFolder(worldName: String): File {
        return File(getDataFolder(), "maps/$worldName")
    }
}
