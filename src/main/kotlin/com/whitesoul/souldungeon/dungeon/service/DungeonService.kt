package com.whitesoul.souldungeon.dungeon.service

import com.whitesoul.souldungeon.config.SoulDungeonSettings
import com.whitesoul.souldungeon.dungeon.model.DungeonDefinition
import com.whitesoul.souldungeon.dungeon.model.DungeonLoadReport
import com.whitesoul.souldungeon.dungeon.model.DungeonLocation
import com.whitesoul.souldungeon.dungeon.model.DungeonMapMode
import com.whitesoul.souldungeon.dungeon.model.stage.DungeonStageDefinition
import com.whitesoul.souldungeon.dungeon.script.DungeonActionParser
import com.whitesoul.souldungeon.dungeon.script.DungeonConditionService
import com.whitesoul.souldungeon.dungeon.script.DungeonParsedAction
import com.whitesoul.souldungeon.dungeon.script.DungeonScriptService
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

    /**
     * 只重载一个副本。解析失败时保留内存中的旧定义，避免在线编辑影响其他副本。
     */
    fun reloadOne(id: String): Result<DungeonDefinition> {
        val normalized = id.normalizeId()
        val current = dungeonMap[normalized]
        val folder = current?.file?.parentFile ?: File(File(getDataFolder(), "dungeons"), normalized)
        val optionFile = File(folder, "option.yml")
        if (!optionFile.exists()) {
            return Result.failure(IllegalStateException("找不到副本配置：dungeons/${folder.name}/option.yml"))
        }
        return runCatching { loadDefinition(folder.name, optionFile) }.onSuccess { definition ->
            dungeonMap[normalized] = definition
        }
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
        val definition = DungeonDefinition(
            id = id,
            displayName = config.getString("display-name", id) ?: id,
            description = config.getStringList("description"),
            mapMode = DungeonMapMode.parse(config.getString("map.mode", DungeonMapMode.INSTANCE.name)),
            mapWorld = mapWorld,
            spawn = spawn,
            leaveLocation = leaveLocation,
            file = file,
            scripts = loadScripts(config),
            areas = loadAreas(config),
            tasks = loadTasks(File(file.parentFile, "task.yml")),
            interacts = loadInteracts(File(file.parentFile, "interacts")),
            obstacles = loadObstacles(config),
            initScript = parseScriptList("init-script", config.getStringList("init-script")),
            startConditions = parseConditionList("start-condition", config.getStringList("start-condition")),
            startScript = parseScriptList("start-script", config.getStringList("start-script")),
            completeScript = parseScriptList("complete-script", config.getStringList("complete-script")),
            failScript = parseScriptList("fail-script", config.getStringList("fail-script")),
            rewardGroups = loadRewardGroups(config),
            stages = loadStages(File(file.parentFile, "stages.yml")),
            reviveEnabled = config.getBoolean("revive.enable", true),
            allDeathTimeoutSeconds = config.getInt("revive.all-death-timeout", 10).coerceAtLeast(0),
            dailyLimit = config.getInt("daily-limit", 0).coerceAtLeast(0),
        )
        val obstacleBlocks = definition.obstacles.values.fold(0L) { total, area ->
            val count = area.estimatedBlockCount()
            if (Long.MAX_VALUE - total < count) Long.MAX_VALUE else total + count
        }
        if (obstacleBlocks > SoulDungeonSettings.obstacleSnapshotMaxBlocks) {
            error("障碍区域估算共 $obstacleBlocks 个方块，超过配置上限 ${SoulDungeonSettings.obstacleSnapshotMaxBlocks}")
        }
        validateActionScopes(definition)
        return definition
    }

    /**
     * 加载 stages.yml。顶层每个节点即一个阶段，声明顺序就是推进顺序，第一个阶段在副本开始时自动进入。
     * 需要等待外部触发时，把第一阶段的 condition 写成 $data 判断，由交互或任务脚本写入该变量。
     */
    private fun loadStages(file: File): Map<String, DungeonStageDefinition> {
        if (!file.exists()) {
            return emptyMap()
        }
        val config = Configuration.loadFromFile(file)
        val stages = linkedMapOf<String, DungeonStageDefinition>()
        config.getKeys(false).forEach { id ->
            validateNodeId("stages", id)
            val stageSection = config.getConfigurationSection(id)
                ?: error("stages.$id 必须是配置节点")
            val conditions = stageSection.getStringList("condition")
                .mapIndexed { index, raw ->
                    val action = DungeonActionParser.parse(raw)
                    if (action.name !in DungeonConditionService.supportedConditions) {
                        error("stages.$id.condition[$index] 暂不支持条件 ${'$'}${action.name}")
                    }
                    action
                }
            stages[id] = DungeonStageDefinition(
                id = id,
                spawnRules = DungeonSpawnRuleParser.parseList("stages.$id.spawn", stageSection.getStringList("spawn")),
                startScript = parseScriptList("stages.$id.start", stageSection.getStringList("start")),
                conditions = conditions,
                endScript = parseScriptList("stages.$id.end-script", stageSection.getStringList("end-script")),
                next = stageSection.getString("next")?.trim()?.takeIf { it.isNotEmpty() },
            )
        }
        return stages
    }

    /** 加载 option.yml 的 scripts 段：可被 $script、$delay、$condition 引用的顶层脚本组。 */
    private fun loadScripts(config: Configuration): Map<String, List<DungeonParsedAction>> {
        val section = config.getConfigurationSection("scripts") ?: return emptyMap()
        val scripts = linkedMapOf<String, List<DungeonParsedAction>>()
        section.getKeys(false).forEach { id ->
            scripts[id] = parseScriptList("option.yml scripts.$id", section.getStringList(id))
        }
        return scripts
    }

    private fun loadAreas(config: Configuration): Map<String, com.whitesoul.souldungeon.dungeon.model.DungeonArea> {
        val section = config.getConfigurationSection("areas") ?: return emptyMap()
        val areas = linkedMapOf<String, com.whitesoul.souldungeon.dungeon.model.DungeonArea>()
        section.getKeys(false).forEach { id ->
            validateNodeId("areas", id)
            val raw = section.getString(id)
                ?: error("areas.$id 必须直接填写区域字符串，格式为 x1,y1,z1/x2,y2,z2")
            val area = com.whitesoul.souldungeon.dungeon.model.DungeonArea.parse(id, raw)
                ?: error("areas.$id 节点无效，格式应为 x1,y1,z1/x2,y2,z2")
            areas[id] = area
        }
        return areas
    }

    private fun loadRewardGroups(config: Configuration): Map<String, List<com.whitesoul.souldungeon.dungeon.script.DungeonParsedAction>> {
        val section = config.getConfigurationSection("rewards") ?: return emptyMap()
        val groups = linkedMapOf<String, List<com.whitesoul.souldungeon.dungeon.script.DungeonParsedAction>>()
        section.getKeys(false).forEach { id ->
            groups[id] = parseScriptList("option.yml rewards.$id", section.getStringList(id))
        }
        return groups
    }

    private fun loadTasks(file: File): Map<String, com.whitesoul.souldungeon.dungeon.model.task.DungeonTaskDefinition> {
        if (!file.exists()) {
            return emptyMap()
        }
        val config = Configuration.loadFromFile(file)
        val autoStart = config.getStringList("auto-start").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val section = config.getConfigurationSection("tasks") ?: return emptyMap()
        val tasks = linkedMapOf<String, com.whitesoul.souldungeon.dungeon.model.task.DungeonTaskDefinition>()
        section.getKeys(false).forEach { id ->
            val taskSection = section.getConfigurationSection(id)
                ?: error("tasks.$id 必须是配置节点")
            val mode = com.whitesoul.souldungeon.dungeon.model.task.DungeonTaskMode.parse(taskSection.getString("mode", "TIMING"))
            val periodTicks = (taskSection.getDouble("period", 5.0) * 20).toLong().coerceAtLeast(1L)
            val timingScripts = linkedMapOf<Long, List<com.whitesoul.souldungeon.dungeon.script.DungeonParsedAction>>()
            val cycleScript: List<com.whitesoul.souldungeon.dungeon.script.DungeonParsedAction>
            when (mode) {
                com.whitesoul.souldungeon.dungeon.model.task.DungeonTaskMode.TIMING -> {
                    taskSection.getConfigurationSection("script")?.getKeys(false)?.forEach { timeKey ->
                        val seconds = timeKey.toLongOrNull()
                            ?: error("tasks.$id.script.$timeKey 的时间键必须是整数秒数")
                        timingScripts[seconds] = parseScriptList("tasks.$id.script.$timeKey", taskSection.getStringList("script.$timeKey"))
                    }
                    cycleScript = emptyList()
                }
                com.whitesoul.souldungeon.dungeon.model.task.DungeonTaskMode.CYCLE -> {
                    cycleScript = parseScriptList("tasks.$id.script", taskSection.getStringList("script"))
                }
            }
            tasks[id] = com.whitesoul.souldungeon.dungeon.model.task.DungeonTaskDefinition(
                id = id,
                mode = mode,
                periodTicks = periodTicks,
                timingScripts = timingScripts,
                cycleScript = cycleScript,
                autoStart = id in autoStart,
            )
        }
        return tasks
    }

    private fun loadInteracts(folder: File): Map<String, com.whitesoul.souldungeon.dungeon.model.interact.DungeonInteractDefinition> {
        if (!folder.exists() || !folder.isDirectory) {
            return emptyMap()
        }
        val interacts = linkedMapOf<String, com.whitesoul.souldungeon.dungeon.model.interact.DungeonInteractDefinition>()
        folder.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".yml", ignoreCase = true) }
            ?.sortedBy { it.name }
            ?.forEach { file ->
                val config = Configuration.loadFromFile(file)
                val name = file.name.removeSuffix(".yml").removeSuffix(".YML")
                val type = com.whitesoul.souldungeon.dungeon.model.interact.DungeonInteractType.parse(config.getString("type"))
                val parameter = linkedMapOf<String, String>()
                config.getConfigurationSection("parameter")?.getKeys(false)?.forEach { key ->
                    config.getString("parameter.$key")?.let { parameter[key] = it }
                }
                interacts[name] = com.whitesoul.souldungeon.dungeon.model.interact.DungeonInteractDefinition(
                    name = name,
                    type = type,
                    parameter = parameter,
                    first = config.getBoolean("first", false),
                    autoStart = config.getBoolean("auto-start", false),
                    script = parseScriptList("interacts/${file.name}.script", config.getStringList("script")),
                )
            }
        return interacts
    }

    private fun loadObstacles(config: Configuration): Map<String, com.whitesoul.souldungeon.dungeon.model.DungeonArea> {
        val section = config.getConfigurationSection("obstacles") ?: return emptyMap()
        val obstacles = linkedMapOf<String, com.whitesoul.souldungeon.dungeon.model.DungeonArea>()
        section.getKeys(false).forEach { id ->
            validateNodeId("obstacles", id)
            val raw = section.getString(id)
                ?: error("option.yml obstacles.$id 必须直接填写区域字符串，格式为 x1,y1,z1/x2,y2,z2")
            val area = com.whitesoul.souldungeon.dungeon.model.DungeonArea.parse(id, raw)
                ?: error("option.yml obstacles.$id 节点无效，格式应为 x1,y1,z1/x2,y2,z2")
            obstacles[id] = area
        }
        return obstacles
    }

    private fun parseScriptList(path: String, rawList: List<String>): List<com.whitesoul.souldungeon.dungeon.script.DungeonParsedAction> {
        return DungeonActionParser.parseList(rawList).onEachIndexed { index, action ->
            if (action.name !in DungeonScriptService.supportedActions) {
                error("$path[$index] 暂不支持 ${'$'}${action.name} 动作")
            }
        }
    }

    private val startConditionActions = setOf("permission", "team", "item", "level")

    private fun parseConditionList(path: String, rawList: List<String>): List<com.whitesoul.souldungeon.dungeon.script.DungeonParsedAction> {
        return DungeonActionParser.parseList(rawList).onEachIndexed { index, action ->
            if (action.name !in startConditionActions) {
                error("$path[$index] 暂不支持启动条件 ${'$'}${action.name}，可用：${startConditionActions.joinToString("/")}")
            }
        }
    }

    private fun validateActionScopes(definition: DungeonDefinition) {
        val areaIds = definition.areas.keys.map { it.normalizeId() }.toSet()
        definition.locatedActions().forEach { (path, action) ->
            action.target?.let { target ->
                if (target !in supportedTargets) {
                    error("$path 使用了未知目标 @$target，可用：${supportedTargets.joinToString("/")}")
                }
            }
            action.area?.let { area ->
                if (area.normalizeId() !in areaIds) {
                    error("$path 引用了不存在的区域 ~[$area]")
                }
            }
        }
    }

    private fun validateNodeId(path: String, id: String) {
        if (!id.matches(nodeIdPattern)) {
            error("$path.$id 的 ID 无效，只能包含字母、数字、下划线和连字符")
        }
    }

    private val supportedTargets = linkedSetOf("player", "dungeon", "self", "system", "console")
    private val nodeIdPattern = Regex("[A-Za-z0-9_-]+")

    private fun String.normalizeId(): String {
        return lowercase(Locale.ROOT)
    }
}

internal data class LocatedDungeonAction(
    val path: String,
    val action: com.whitesoul.souldungeon.dungeon.script.DungeonParsedAction,
)

/** 返回副本中所有可执行脚本，供加载校验与 doctor 共用。 */
internal fun DungeonDefinition.locatedActions(): Sequence<LocatedDungeonAction> = sequence {
    fun entries(path: String, actions: List<com.whitesoul.souldungeon.dungeon.script.DungeonParsedAction>) =
        actions.mapIndexed { index, action -> LocatedDungeonAction("$path[$index]", action) }

    yieldAll(entries("option.yml init-script", initScript))
    yieldAll(entries("option.yml start-script", startScript))
    yieldAll(entries("option.yml complete-script", completeScript))
    yieldAll(entries("option.yml fail-script", failScript))
    scripts.forEach { (id, actions) -> yieldAll(entries("option.yml scripts.$id", actions)) }
    tasks.forEach { (id, task) ->
        yieldAll(entries("task.yml tasks.$id.script", task.cycleScript))
        task.timingScripts.forEach { (second, actions) ->
            yieldAll(entries("task.yml tasks.$id.script.$second", actions))
        }
    }
    interacts.forEach { (id, interact) -> yieldAll(entries("interacts/$id.yml script", interact.script)) }
    rewardGroups.forEach { (id, actions) -> yieldAll(entries("option.yml rewards.$id", actions)) }
    stages.forEach { (id, stage) ->
        yieldAll(entries("stages.yml $id.start", stage.startScript))
        yieldAll(entries("stages.yml $id.end-script", stage.endScript))
    }
}
