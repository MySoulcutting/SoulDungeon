package com.whitesoul.souldungeon.dungeon.service

import com.whitesoul.souldungeon.config.SoulDungeonSettings
import com.whitesoul.souldungeon.dungeon.model.DungeonDefinition
import com.whitesoul.souldungeon.dungeon.model.DungeonMapMode
import com.whitesoul.souldungeon.dungeon.model.interact.DungeonInteractType
import com.whitesoul.souldungeon.dungeon.model.monster.DungeonMonsterType
import com.whitesoul.souldungeon.dungeon.script.DungeonParsedAction
import taboolib.common.platform.function.getDataFolder
import org.bukkit.Bukkit
import org.bukkit.Material
import java.io.File
import java.util.Locale

/**
 * 配置检查器：/sd doctor <副本>
 * 检查配置引用完整性、地图模板、交互参数等，输出 ERROR / WARN 列表。
 */
object DungeonDoctorService {

    fun check(definition: DungeonDefinition): List<String> {
        val problems = arrayListOf<String>()
        checkMapTemplate(definition, problems)
        checkScriptReferences(definition, problems)
        checkStartConditions(definition, problems)
        checkInteracts(definition, problems)
        checkStages(definition, problems)
        checkTasks(definition, problems)
        checkObstacles(definition, problems)
        return problems
    }

    private fun checkMapTemplate(definition: DungeonDefinition, problems: MutableList<String>) {
        if (definition.mapMode == DungeonMapMode.STATIC) {
            if (Bukkit.getWorld(definition.mapWorld) == null) {
                problems += "ERROR option.yml(map.world): 静态世界 ${definition.mapWorld} 未加载"
            }
        } else {
            val template = File(getDataFolder(), "maps/${definition.mapWorld}")
            if (!template.exists() || !template.isDirectory) {
                problems += "ERROR option.yml(map.world): 找不到地图模板 maps/${definition.mapWorld}，请执行 /sd import ${definition.mapWorld}"
            }
        }
        if (definition.leaveLocation == null) {
            problems += "WARN option.yml(leave-location): 未配置返回点，玩家离开后将返回进本前位置"
        }
        if (definition.dailyLimit < 0) {
            problems += "ERROR option.yml(daily-limit): 不能为负数"
        }
    }

    private fun checkScriptReferences(definition: DungeonDefinition, problems: MutableList<String>) {
        val scriptIds = definition.scripts.keys.map { it.lowercase(Locale.ROOT) }.toSet()
        val taskIds = definition.tasks.keys.map { it.lowercase(Locale.ROOT) }.toSet()
        val interactIds = definition.interacts.keys.map { it.lowercase(Locale.ROOT) }.toSet()
        val obstacleIds = definition.obstacles.keys.map { it.lowercase(Locale.ROOT) }.toSet()
        val rewardIds = definition.rewardGroups.keys.map { it.lowercase(Locale.ROOT) }.toSet()
        val stageIds = definition.stages.keys.map { it.lowercase(Locale.ROOT) }.toSet()

        fun requireParam(location: String, action: DungeonParsedAction, key: String): String? {
            val value = action.param(key)?.trim()?.takeIf { it.isNotEmpty() }
            if (value == null) {
                problems += "ERROR $location: ${'$'}${action.name} 缺少参数 $key"
            }
            return value
        }

        fun checkReference(location: String, action: DungeonParsedAction, key: String, values: Set<String>, type: String) {
            val value = requireParam(location, action, key)?.lowercase(Locale.ROOT) ?: return
            if (value !in values) {
                problems += "ERROR $location: ${'$'}${action.name} 引用了不存在的$type $value"
            }
        }

        fun checkAction(location: String, action: DungeonParsedAction) {
            when (action.name) {
                "delay" -> {
                    checkReference(location, action, "script", scriptIds, "脚本组")
                    requireParam(location, action, "time")?.let { value ->
                        if (value.toLongOrNull() == null) problems += "ERROR $location: ${'$'}delay.time 必须是整数 tick"
                    }
                }
                "script" -> checkReference(location, action, "name", scriptIds, "脚本组")
                "task" -> checkReference(location, action, "name", taskIds, "任务")
                "interact" -> checkReference(location, action, "name", interactIds, "交互")
                "obstacle" -> checkReference(location, action, "group", obstacleIds, "障碍组")
                "reward" -> checkReference(location, action, "group", rewardIds, "奖励组")
                "stage" -> {
                    val next = requireParam(location, action, "next")
                    if (next != null && !next.equals("complete", true) && !next.equals("fail", true) &&
                        next.lowercase(Locale.ROOT) !in stageIds
                    ) {
                        problems += "ERROR $location: ${'$'}stage.next 引用了不存在的阶段 $next"
                    }
                    action.param("clear-mobs")?.lowercase(Locale.ROOT)?.let { value ->
                        if (value != "stage" && value != "all" && value != "true" && value != "false" && value != "none") {
                            problems += "ERROR $location: ${'$'}stage.clear-mobs 只能取 stage 或 all，当前值 $value"
                        }
                    }
                }
                "condition" -> {
                    val type = action.param("type")?.lowercase(Locale.ROOT)
                        ?: action.param("condition")?.lowercase(Locale.ROOT)
                    if (type == null) {
                        problems += "ERROR $location: ${'$'}condition 缺少参数 type"
                    } else if (type !in com.whitesoul.souldungeon.dungeon.script.DungeonConditionService.supportedConditions) {
                        problems += "ERROR $location: ${'$'}condition 使用了未知条件 $type"
                    } else {
                        checkCondition(location, action.copy(name = type), definition, problems)
                    }
                    listOf("then", "else").forEach { key ->
                        action.param(key)?.lowercase(Locale.ROOT)?.let { script ->
                            if (script !in scriptIds) problems += "ERROR $location: ${'$'}condition.$key 引用了不存在的脚本组 $script"
                        }
                    }
                }
                "money" -> {
                    problems += "WARN $location: ${'$'}money 需要 Vault 与经济插件，未安装时该动作会失败"
                }
                else -> Unit
            }
        }

        definition.locatedActions().forEach { (location, action) -> checkAction(location, action) }
        checkImmediateScriptCycles(definition, problems)
    }

    private fun checkStartConditions(definition: DungeonDefinition, problems: MutableList<String>) {
        definition.startConditions.forEachIndexed { index, action ->
            val path = "option.yml start-condition[$index]"
            when (action.name) {
                "permission" -> if (action.param("node").isNullOrBlank()) problems += "ERROR $path: ${'$'}permission 缺少 node"
                "team" -> {
                    val min = action.param("min")?.toIntOrNull() ?: 1
                    val max = action.param("max")?.toIntOrNull() ?: Int.MAX_VALUE
                    if (min < 1 || max < min) problems += "ERROR $path: 队伍人数范围无效 min=$min, max=$max"
                }
                "item" -> {
                    val material = action.param("material") ?: action.param("name")
                    if (material.isNullOrBlank() || Material.matchMaterial(material) == null) {
                        problems += "ERROR $path: 物品 material/name 缺失或无效"
                    }
                    val amount = action.param("amount")?.toIntOrNull() ?: 1
                    if (amount <= 0) problems += "ERROR $path: amount 必须大于 0"
                }
                "level" -> if ((action.param("min")?.toIntOrNull() ?: -1) < 0) problems += "ERROR $path: min 必须是非负整数"
            }
        }
    }

    private fun checkInteracts(definition: DungeonDefinition, problems: MutableList<String>) {
        definition.interacts.values.forEach { interact ->
            val location = "interacts/${interact.name}.yml"
            when (interact.type) {
                DungeonInteractType.BLOCK_INTERACT -> {
                    val loc = interact.parameter["location"]
                    val region = interact.parameter["region"]
                    if (loc.isNullOrBlank() && region.isNullOrBlank()) {
                        problems += "WARN $location: BLOCK_INTERACT 未配置 location 或 region，将匹配副本内任意方块"
                    }
                    loc?.let {
                        if (it.split(',').size != 3) {
                            problems += "ERROR $location: BLOCK_INTERACT location 格式应为 x,y,z"
                        }
                    }
                }
                DungeonInteractType.WALK -> {
                    val point = interact.parameter["location"] ?: interact.parameter["point"]
                    val area = interact.parameter["area"]
                    if (point.isNullOrBlank() && area.isNullOrBlank()) {
                        problems += "ERROR $location: WALK 未配置 location 或 area"
                    }
                    area?.let {
                        if (definition.areas.keys.none { id -> id.equals(it, ignoreCase = true) }) {
                            problems += "ERROR $location: WALK 引用了未定义的区域 $it"
                        }
                    }
                }
                DungeonInteractType.AREA, DungeonInteractType.ENTITY_AREA -> {
                    val area = interact.parameter["area"]
                    if (area.isNullOrBlank()) {
                        problems += "ERROR $location: ${interact.type.name} 未配置 area"
                    } else if (definition.areas.keys.none { id -> id.equals(area, ignoreCase = true) }) {
                        problems += "ERROR $location: ${interact.type.name} 引用了未定义的区域 $area"
                    }
                }
                DungeonInteractType.COMMAND -> {
                    if (interact.parameter["command"].isNullOrBlank()) {
                        problems += "ERROR $location: COMMAND 未配置 command"
                    }
                }
                else -> Unit
            }
            if (interact.script.isEmpty()) {
                problems += "WARN $location: 交互脚本为空"
            }
        }
    }

    private fun checkStages(definition: DungeonDefinition, problems: MutableList<String>) {
        if (definition.stages.isEmpty()) {
            return
        }
        definition.stages.values.forEach { stage ->
            val next = stage.next
            if (next != null && !next.equals("complete", true) && !next.equals("fail", true) &&
                definition.stages.keys.none { it.equals(next, ignoreCase = true) }
            ) {
                problems += "ERROR stages.yml ${stage.id}.next: 引用了不存在的阶段 $next，可用：complete/fail 或已定义的阶段 ID"
            }
            if (stage.conditions.isEmpty()) {
                problems += "WARN stages.yml ${stage.id}: 未配置 condition，进入后立即进入下一阶段"
            }
            stage.conditions.forEachIndexed { index, condition ->
                val location = "stages.yml ${stage.id}.condition[$index]"
                checkCondition(location, condition, definition, problems)
                checkKillScope(location, condition, problems)
            }
            stage.spawnRules.forEachIndexed { index, rule ->
                val location = "stages.yml ${stage.id}.spawn[$index]"
                if (rule.type == DungeonMonsterType.MYTHIC && !SoulDungeonSettings.mythicMobsHookEnabled) {
                    problems += "ERROR $location: 使用了 MYTHIC 怪物，但 config.yml 中 hooks.mythic-mobs 已关闭"
                }
                if (rule.point.y < -64 || rule.point.y > 320) {
                    problems += "WARN $location: 刷怪点 y=${rule.point.y} 超出世界高度范围"
                }
            }
        }
    }

    /** $kill / $kill-any 的 scope 只接受 stage（默认）与 dungeon。 */
    private fun checkKillScope(location: String, condition: DungeonParsedAction, problems: MutableList<String>) {
        if (condition.name != "kill" && condition.name != "kill-any") {
            return
        }
        val scope = condition.param("scope") ?: return
        if (!scope.equals("stage", ignoreCase = true) && !scope.equals("dungeon", ignoreCase = true)) {
            problems += "ERROR $location: ${'$'}${condition.name} 的 scope 只能取 stage 或 dungeon，当前值 $scope"
        }
    }

    private fun checkTasks(definition: DungeonDefinition, problems: MutableList<String>) {
        definition.tasks.values.forEach { task ->
            if (task.mode == com.whitesoul.souldungeon.dungeon.model.task.DungeonTaskMode.CYCLE && task.cycleScript.isEmpty()) {
                problems += "WARN task.yml tasks.${task.id}: CYCLE 任务脚本为空"
            }
            if (task.mode == com.whitesoul.souldungeon.dungeon.model.task.DungeonTaskMode.TIMING && task.timingScripts.isEmpty()) {
                problems += "WARN task.yml tasks.${task.id}: TIMING 任务没有时间点脚本"
            }
        }
    }

    private fun checkObstacles(definition: DungeonDefinition, problems: MutableList<String>) {
        var total = 0L
        definition.obstacles.forEach { (id, area) ->
            if (area.minY == area.maxY && area.minX == area.maxX && area.minZ == area.maxZ) {
                problems += "WARN option.yml obstacles.$id: 区域只有单个方块"
            }
            val count = area.estimatedBlockCount()
            total = if (Long.MAX_VALUE - total < count) Long.MAX_VALUE else total + count
        }
        if (total > SoulDungeonSettings.obstacleSnapshotMaxBlocks) {
            problems += "ERROR option.yml: 障碍区域估算共 $total 个方块，超过 performance.obstacle-snapshot.max-blocks-per-instance=${SoulDungeonSettings.obstacleSnapshotMaxBlocks}"
        }
    }

    private fun checkImmediateScriptCycles(definition: DungeonDefinition, problems: MutableList<String>) {
        val nodes = linkedMapOf<String, List<DungeonParsedAction>>()
        definition.scripts.forEach { (id, actions) -> nodes["script:${id.lowercase(Locale.ROOT)}"] = actions }
        definition.rewardGroups.forEach { (id, actions) -> nodes["reward:${id.lowercase(Locale.ROOT)}"] = actions }
        val edges = nodes.mapValues { (_, actions) ->
            actions.flatMap { action ->
                when (action.name) {
                    "script" -> listOfNotNull(action.param("name")?.let { "script:${it.lowercase(Locale.ROOT)}" })
                    "reward" -> listOfNotNull(action.param("group")?.let { "reward:${it.lowercase(Locale.ROOT)}" })
                    "condition" -> listOfNotNull(action.param("then"), action.param("else")).map { "script:${it.lowercase(Locale.ROOT)}" }
                    else -> emptyList()
                }
            }.filter { it in nodes }
        }
        val visited = hashSetOf<String>()
        val active = linkedSetOf<String>()
        val reported = hashSetOf<String>()
        fun visit(node: String) {
            if (!visited.add(node)) return
            active += node
            edges[node].orEmpty().forEach { next ->
                if (next in active) {
                    val cycle = (active.dropWhile { it != next } + next).joinToString(" -> ")
                    if (reported.add(cycle)) problems += "ERROR scripts: 检测到立即递归调用 $cycle"
                } else {
                    visit(next)
                }
            }
            active -= node
        }
        nodes.keys.forEach(::visit)
    }

    private fun checkCondition(
        location: String,
        action: DungeonParsedAction,
        definition: DungeonDefinition,
        problems: MutableList<String>,
    ) {
        fun require(key: String): String? {
            return action.param(key)?.takeIf { it.isNotBlank() } ?: run {
                problems += "ERROR $location: 条件 ${'$'}${action.name} 缺少参数 $key"
                null
            }
        }
        when (action.name) {
            "kill" -> require("mob")
            "kill-any" -> if (action.param("mobname").isNullOrBlank() && action.param("mob").isNullOrBlank()) {
                problems += "ERROR $location: 条件 ${'$'}kill-any 缺少 mobname/mob"
            }
            "taskcontain", "task" -> require("name")?.let { id ->
                if (definition.tasks.keys.none { it.equals(id, ignoreCase = true) }) {
                    problems += "ERROR $location: 条件引用了不存在的任务 $id"
                }
            }
            "data-condition", "data" -> {
                require("key")
                require("value")
            }
            "team-condition", "team" -> {
                val min = action.param("min")?.toIntOrNull() ?: 1
                val max = action.param("max")?.toIntOrNull() ?: Int.MAX_VALUE
                if (min < 1 || max < min) problems += "ERROR $location: 队伍人数范围无效 min=$min, max=$max"
            }
            "area" -> require("area")?.let { id ->
                if (definition.areas.keys.none { it.equals(id, ignoreCase = true) }) {
                    problems += "ERROR $location: 条件引用了不存在的区域 $id"
                }
            }
        }
        action.param("amount")?.let { amount ->
            if ((amount.toIntOrNull() ?: 0) <= 0) problems += "ERROR $location: amount 必须是正整数"
        }
    }
}
