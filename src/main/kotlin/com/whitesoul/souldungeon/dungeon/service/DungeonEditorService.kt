package com.whitesoul.souldungeon.dungeon.service

import com.whitesoul.souldungeon.dungeon.model.DungeonInstance
import com.whitesoul.souldungeon.dungeon.model.DungeonLocation
import com.whitesoul.souldungeon.dungeon.model.DungeonMapMode
import com.whitesoul.souldungeon.dungeon.model.interact.DungeonInteractType
import com.whitesoul.souldungeon.dungeon.model.monster.DungeonMonsterType
import com.whitesoul.souldungeon.util.FileCopy
import com.whitesoul.souldungeon.util.Message
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import taboolib.common.platform.function.getDataFolder
import taboolib.module.configuration.Configuration
import java.io.File
import java.nio.file.Files
import java.util.UUID

/**
 * 在线编辑器服务（DungeonEditor 对齐）。
 * 提供选区工具、区域/障碍组/出生点写入与编辑实例管理。
 */
object DungeonEditorService {

    const val WAND_NAME = "§bSoulDungeon §7编辑选区工具"

    private const val EDIT_INSTANCE_HINT = "请先进入编辑实例：/sd editor edit <副本>"

    private val selections = linkedMapOf<UUID, Selection>()
    private val editors = linkedSetOf<UUID>()

    data class Selection(var pos1: Location?, var pos2: Location?) {

        fun complete(): Boolean {
            return pos1 != null && pos2 != null
        }

        fun serialize(): String? {
            val first = pos1 ?: return null
            val second = pos2 ?: return null
            return "${fmt(first.x)},${fmt(first.y)},${fmt(first.z)}/${fmt(second.x)},${fmt(second.y)},${fmt(second.z)}"
        }

        private fun fmt(value: Double): String {
            return if (value == value.toLong().toDouble()) value.toLong().toString() else value.toString()
        }
    }

    fun isEditing(player: Player): Boolean {
        return player.uniqueId in editors
    }

    fun markEditing(player: Player, editing: Boolean) {
        if (editing) {
            editors += player.uniqueId
        } else {
            editors -= player.uniqueId
            selections -= player.uniqueId
            DungeonVisualizeService.stop(player)
        }
    }

    /**
     * 玩家离开副本/退出服务器时清除编辑标记，避免残留的编辑状态放行后续副本的破坏操作。
     */
    fun clearEditing(uuid: UUID) {
        editors -= uuid
        selections -= uuid
        DungeonVisualizeService.stop(uuid)
    }

    fun selection(player: Player): Selection {
        return selections.getOrPut(player.uniqueId) { Selection(null, null) }
    }

    fun setPos(player: Player, position: Int, location: Location? = null): String {
        val selection = selection(player)
        val target = (location ?: player.location).block.location.add(0.5, 0.0, 0.5)
        if (position == 1) {
            selection.pos1 = target
        } else {
            selection.pos2 = target
        }
        return "${target.x}, ${target.y}, ${target.z}"
    }

    fun isWand(itemStack: ItemStack?): Boolean {
        if (itemStack == null || itemStack.type == Material.AIR) {
            return false
        }
        val meta = itemStack.itemMeta ?: return false
        return itemStack.type == Material.GOLDEN_AXE && meta.hasDisplayName() && meta.displayName == WAND_NAME
    }

    fun giveWand(player: Player) {
        val wand = ItemStack(Material.GOLDEN_AXE)
        val meta = wand.itemMeta ?: return
        meta.setDisplayName(WAND_NAME)
        meta.lore = listOf(
            "§7左键方块/空气 §f- §7设置 pos1",
            "§7右键方块/空气 §f- §7设置 pos2",
            "§7然后使用 §f/sd editor area create <ID> §7保存区域",
        )
        wand.itemMeta = meta
        player.inventory.addItem(wand)
        Message.send(player, "&a已给你编辑选区工具（金斧）。")
    }

    fun createDungeon(player: Player, id: String): String {
        val normalized = id.lowercase()
        if (normalized.isBlank() || !normalized.matches(Regex("[a-z0-9_-]+"))) {
            return "副本 ID 只能包含小写字母、数字、下划线和连字符。"
        }
        if (DungeonService.get(normalized) != null) {
            return "副本已存在：$normalized"
        }
        val folder = File(File(getDataFolder(), "dungeons"), normalized)
        folder.mkdirs()
        val optionFile = File(folder, "option.yml")
        if (!optionFile.exists()) {
            val spawn = player.location
            optionFile.writeText(
                """
                display-name: "$normalized"
                description:
                  - "&7由编辑器创建的副本。"

                map:
                  mode: INSTANCE
                  world: "${normalized}_map"

                spawn: "${normalized}_map,${fmt(spawn.x)},${fmt(spawn.y)},${fmt(spawn.z)},${fmt(spawn.yaw.toDouble())},${fmt(spawn.pitch.toDouble())}"

                revive:
                  enable: true
                  all-death-timeout: 10
                """.trimIndent() + "\n",
                Charsets.UTF_8,
            )
        }
        return DungeonService.reloadOne(normalized).fold(
            onSuccess = { definition ->
                DungeonInstancePool.reloadDefinition(definition)
                "已创建副本骨架：dungeons/$normalized（请把地图模板放入 maps/${normalized}_map 或修改 map.world）"
            },
            onFailure = { throwable -> "副本文件已创建，但加载失败：${throwable.message ?: throwable.javaClass.simpleName}" },
        )
    }

    fun saveArea(player: Player, id: String): String {
        validateNodeId(id)?.let { return it }
        val selection = selection(player)
        if (!selection.complete()) {
            return "请先用选区工具或 /sd editor pos1|pos2 选择两个角点。"
        }
        val instance = DungeonRuntime.getInstance(player)
            ?: return EDIT_INSTANCE_HINT
        val optionFile = instance.definition.file
        val config = Configuration.loadFromFile(optionFile)
        config.set("areas.$id", selection.serialize())
        config.saveToFile()
        return reloadAfterSave(instance.definition.id)
            ?: "已保存区域 $id 到 ${optionFile.name}（${selection.serialize()}）"
    }

    fun saveObstacle(player: Player, id: String): String {
        validateNodeId(id)?.let { return it }
        val selection = selection(player)
        if (!selection.complete()) {
            return "请先用选区工具或 /sd editor pos1|pos2 选择两个角点。"
        }
        val instance = DungeonRuntime.getInstance(player)
            ?: return EDIT_INSTANCE_HINT
        val optionFile = instance.definition.file
        val config = Configuration.loadFromFile(optionFile)
        config.set("obstacles.$id", selection.serialize())
        config.saveToFile()
        return reloadAfterSave(instance.definition.id)
            ?: "已保存障碍组 $id 到 option.yml（${selection.serialize()}）"
    }

    fun saveSpawn(player: Player): String {
        val instance = DungeonRuntime.getInstance(player)
            ?: return EDIT_INSTANCE_HINT
        val location = player.location
        val world = instance.definition.mapWorld
        val config = Configuration.loadFromFile(instance.definition.file)
        config.set("spawn", serializeLocation(location, world))
        config.saveToFile()
        return reloadAfterSave(instance.definition.id)
            ?: "已保存出生点：${serializeLocation(location, world)}"
    }

    fun saveLeaveLocation(player: Player): String {
        val instance = DungeonRuntime.getInstance(player)
            ?: return EDIT_INSTANCE_HINT
        val location = instance.returnLocations[player.uniqueId]
            ?: return "无法找到进入编辑实例前的位置，返回点未保存。"
        val config = Configuration.loadFromFile(instance.definition.file)
        config.set("leave-location", serializeLocation(location))
        config.saveToFile()
        return reloadAfterSave(instance.definition.id)
            ?: "已保存返回点：${serializeLocation(location)}"
    }

    // ---------- 阶段与刷怪点（stages.yml） ----------

    /**
     * 在当前站位为指定阶段写入一个刷怪点。阶段不存在时自动创建，便于从零搭建。
     */
    fun addMobSpawn(player: Player, stageId: String, typeName: String, mobName: String, amount: Int, radius: Double): String {
        validateNodeId(stageId)?.let { return it }
        if (mobName.isBlank()) {
            return "怪物名不能为空。"
        }
        val instance = DungeonRuntime.getInstance(player) ?: return EDIT_INSTANCE_HINT
        val type = runCatching { DungeonMonsterType.parse(typeName) }
            .getOrElse { throwable -> return throwable.message ?: "怪物类型无效。" }
        val location = player.location
        val rule = buildString {
            append("\$mob{type=${type.name};name=$mobName")
            append(";point=${fmt(location.x)},${fmt(location.y)},${fmt(location.z)}")
            append(";amount=${amount.coerceAtLeast(1)}")
            if (radius > 0.0) {
                append(";radius=${fmt(radius)}")
            }
            append("}")
        }
        val config = stagesConfig(instance)
        val path = "$stageId.spawn"
        val spawns = config.getStringList(path).toMutableList()
        spawns += rule
        config.set(path, spawns)
        config.saveToFile()
        return reloadAfterSave(instance.definition.id)
            ?: "已向阶段 $stageId 添加刷怪点：$mobName（该阶段共 ${spawns.size} 个）"
    }

    fun listMobSpawns(player: Player, stageId: String): List<String> {
        val instance = DungeonRuntime.getInstance(player) ?: return listOf("&c$EDIT_INSTANCE_HINT")
        val stage = instance.definition.stages.entries
            .firstOrNull { it.key.equals(stageId, ignoreCase = true) }?.value
            ?: return listOf("&c找不到阶段：$stageId")
        if (stage.spawnRules.isEmpty()) {
            return listOf("&7阶段 ${stage.id} 还没有刷怪点。站到目标位置后执行 /sd editor mob add ${stage.id} <VANILLA|MYTHIC> <怪物名>。")
        }
        return buildList {
            add("&b阶段 ${stage.id} 的刷怪点（${stage.spawnRules.size}）")
            stage.spawnRules.forEachIndexed { index, rule ->
                add("&7${index + 1}. &f${rule.mobName} &7${rule.type.name} ×${rule.amount} @ ${rule.point.id}")
            }
        }
    }

    fun removeMobSpawn(player: Player, stageId: String, index: Int): String {
        validateNodeId(stageId)?.let { return it }
        val instance = DungeonRuntime.getInstance(player) ?: return EDIT_INSTANCE_HINT
        val config = stagesConfig(instance)
        val path = "$stageId.spawn"
        val spawns = config.getStringList(path).toMutableList()
        if (index < 1 || index > spawns.size) {
            return "序号超出范围：阶段 $stageId 有 ${spawns.size} 个刷怪点。"
        }
        val removed = spawns.removeAt(index - 1)
        config.set(path, spawns)
        config.saveToFile()
        return reloadAfterSave(instance.definition.id)
            ?: "已从阶段 $stageId 删除刷怪点 [$index]：$removed"
    }

    fun createStage(player: Player, stageId: String, next: String?): String {
        validateNodeId(stageId)?.let { return it }
        val instance = DungeonRuntime.getInstance(player) ?: return EDIT_INSTANCE_HINT
        val config = stagesConfig(instance)
        if (config.contains(stageId)) {
            return "阶段已存在：$stageId"
        }
        config.set("$stageId.spawn", emptyList<String>())
        config.set("$stageId.condition", emptyList<String>())
        config.set("$stageId.start", emptyList<String>())
        config.set("$stageId.end-script", emptyList<String>())
        if (!next.isNullOrBlank()) {
            config.set("$stageId.next", next)
        }
        config.saveToFile()
        return reloadAfterSave(instance.definition.id)
            ?: "已创建阶段 $stageId。下一步：/sd editor mob add $stageId <VANILLA|MYTHIC> <怪物名>"
    }

    fun listStages(player: Player): List<String> {
        val instance = DungeonRuntime.getInstance(player) ?: return listOf("&c$EDIT_INSTANCE_HINT")
        val stages = instance.definition.stages
        if (stages.isEmpty()) {
            return listOf("&7该副本还没有阶段，用 /sd editor stage create <ID> 创建。")
        }
        return buildList {
            add("&b阶段列表（按声明顺序推进，第一个自动进入）")
            stages.values.forEach { stage ->
                val spawn = if (stage.spawnRules.isEmpty()) "无刷怪" else "${stage.spawnRules.size} 个刷怪点"
                add("&7- &f${stage.id} &7($spawn → ${stage.next ?: "通关"})")
            }
        }
    }

    fun removeStage(player: Player, stageId: String): String {
        validateNodeId(stageId)?.let { return it }
        val instance = DungeonRuntime.getInstance(player) ?: return EDIT_INSTANCE_HINT
        val config = stagesConfig(instance)
        if (!config.contains(stageId)) {
            return "找不到阶段：$stageId"
        }
        config.set(stageId, null)
        config.saveToFile()
        return reloadAfterSave(instance.definition.id) ?: "已删除阶段 $stageId。"
    }

    // ---------- 交互（interacts/<ID>.yml） ----------

    /**
     * 按交互类型生成参数骨架。BLOCK_INTERACT 取玩家注视的方块，其余取玩家站立方块。
     */
    fun createInteract(player: Player, id: String, typeName: String): String {
        validateNodeId(id)?.let { return it }
        val instance = DungeonRuntime.getInstance(player) ?: return EDIT_INSTANCE_HINT
        val type = runCatching { DungeonInteractType.parse(typeName) }
            .getOrElse { throwable -> return throwable.message ?: "交互类型无效。" }
        val folder = File(instance.definition.file.parentFile, "interacts")
        folder.mkdirs()
        val file = File(folder, "$id.yml")
        if (file.exists()) {
            return "交互已存在：interacts/$id.yml，请先改名或删除。"
        }
        file.writeText(interactTemplate(type, interactAnchor(player)), Charsets.UTF_8)
        return reloadAfterSave(instance.definition.id)
            ?: "已创建交互 interacts/$id.yml（${type.name}），请按需修改参数与脚本。"
    }

    fun listInteracts(player: Player): List<String> {
        val instance = DungeonRuntime.getInstance(player) ?: return listOf("&c$EDIT_INSTANCE_HINT")
        val interacts = instance.definition.interacts.values
        if (interacts.isEmpty()) {
            return listOf("&7该副本还没有交互，用 /sd editor interact create <ID> <TYPE> 创建。")
        }
        return buildList {
            add("&b交互列表（${interacts.size}）")
            interacts.forEach { interact -> add("&7- &f${interact.name} &7${interact.type.name}") }
        }
    }

    fun supportedInteractTypes(): List<String> = DungeonInteractType.entries.map { it.name }

    /** 切换粒子可视化。targets 为空表示关闭。 */
    fun visualize(player: Player, targets: Set<DungeonVisualizeService.Target>): String {
        if (targets.isEmpty()) {
            DungeonVisualizeService.stop(player)
            return "已关闭粒子可视化。"
        }
        DungeonVisualizeService.start(player, targets)
        return "已显示：${targets.joinToString("、") { it.name.lowercase() }}。"
    }

    fun currentVisualizeTargets(player: Player): Set<DungeonVisualizeService.Target> {
        return DungeonVisualizeService.activeTargets(player)
    }

    /**
     * 把当前编辑实例的方块写回地图模板。
     *
     * 编辑器此前的保存只覆盖配置（区域、障碍、刷怪点等），方块改动会随实例世界一起销毁。
     * 这条命令把实例世界目录复制回 `maps/<副本ID>`，旧模板自动备份到 `maps/.backup/<副本ID>`。
     */
    fun saveWorldToTemplate(player: Player): String {
        val instance = DungeonRuntime.getInstance(player) ?: return EDIT_INSTANCE_HINT
        if (!isEditing(player)) {
            return "只有编辑模式可以保存地图：/sd editor edit <副本>"
        }
        val definition = instance.definition
        if (definition.mapMode != DungeonMapMode.INSTANCE) {
            return "副本 ${definition.id} 使用 STATIC 模式，方块改动本来就保留在世界里，不需要写回模板。"
        }
        val worldName = instance.worldName ?: return "找不到当前实例世界。"
        val world = Bukkit.getWorld(worldName) ?: return "找不到当前实例世界：$worldName"
        val template = File(getDataFolder(), "maps/${definition.mapWorld}")
        val staging = File(getDataFolder(), "maps/.staging-${definition.mapWorld}")
        val backup = File(getDataFolder(), "maps/.backup/${definition.mapWorld}")

        // region 文件是原地随机写的，不先落盘就复制会拿到撕裂的区块数据。
        DungeonMapService.flushWorldData()

        val copied = runCatching {
            FileCopy.deleteDirectory(staging)
            val sourceFolder = world.worldFolder
            val expected = FileCopy.collectChunkWorldTemplateStats(sourceFolder)
            FileCopy.copyChunkWorldDirectory(sourceFolder, staging)
            val actual = FileCopy.collectChunkWorldTemplateStats(staging)
            if (expected.fileCount != actual.fileCount || expected.bytes != actual.bytes) {
                error(
                    "复制结果与实例世界不一致（文件数 ${expected.fileCount} → ${actual.fileCount}，" +
                        "字节 ${expected.bytes} → ${actual.bytes}）"
                )
            }
            actual
        }.getOrElse { throwable ->
            runCatching { FileCopy.deleteDirectory(staging) }
            return "保存地图失败：${throwable.message ?: throwable.javaClass.simpleName}"
        }

        // 先把现有模板挪到备份，再让暂存目录就位；任一步失败都能回退。
        val replaced = runCatching {
            if (template.exists()) {
                FileCopy.deleteDirectory(backup)
                backup.parentFile?.mkdirs()
                Files.move(template.toPath(), backup.toPath())
            }
            Files.move(staging.toPath(), template.toPath())
        }
        if (replaced.isFailure) {
            runCatching { FileCopy.deleteDirectory(staging) }
            return "替换模板失败：${replaced.exceptionOrNull()?.message ?: "未知错误"}（旧模板可能已移到 ${backup.path}）"
        }

        // 模板变了，空闲实例池必须按新模板重建。即使配置重载失败也要重建，
        // 否则实例池会继续用旧模板预热，保存看起来"没生效"。
        val poolNote = DungeonService.reloadOne(definition.id).fold(
            onSuccess = { reloaded ->
                DungeonInstancePool.reloadDefinition(reloaded)
                ""
            },
            onFailure = { throwable ->
                DungeonInstancePool.reloadDefinition(definition)
                "（注意：副本配置重载失败——${throwable.message ?: "未知错误"}，" +
                    "实例池已按旧配置重建，建议执行 /sd doctor ${definition.id}）"
            },
        )

        return "已保存地图到 maps/${definition.mapWorld}" +
            "（${copied.fileCount} 个文件，其中 ${copied.regionFiles} 个 region），" +
            "旧模板备份在 maps/.backup/${definition.mapWorld}。当前这份实例不会变，重进副本即可看到新内容。$poolNote"
    }

    private fun stagesConfig(instance: DungeonInstance): Configuration {
        return Configuration.loadFromFile(File(instance.definition.file.parentFile, "stages.yml"))
    }

    /** BLOCK_INTERACT 用玩家注视的方块，其余用玩家站立方块。 */
    private fun interactAnchor(player: Player): Location {
        val target = player.getTargetBlockExact(6)
        return (target ?: player.location.block).location
    }

    private fun interactTemplate(type: DungeonInteractType, anchor: Location): String {
        val blockPoint = "${anchor.blockX},${anchor.blockY},${anchor.blockZ}"
        val parameters = when (type) {
            DungeonInteractType.BLOCK_INTERACT -> listOf(
                "location: \"$blockPoint\"",
                "action: \"RIGHT\"",
                "permission: \"none\"",
            )
            DungeonInteractType.BREAK,
            DungeonInteractType.PLACE,
            DungeonInteractType.PLAYER_DROP,
            -> listOf(
                "type: \"STONE\"",
                "permission: \"none\"",
            )
            DungeonInteractType.WALK -> listOf(
                "location: \"$blockPoint\"",
                "radius: 1.5",
            )
            DungeonInteractType.AREA,
            DungeonInteractType.ENTITY_AREA,
            -> listOf(
                "area: \"example_area\"",
                "player-size: \">0\"",
            )
            DungeonInteractType.COMMAND -> listOf("command: \"example\"")
            DungeonInteractType.KILL,
            DungeonInteractType.ENTITY_DEATH,
            -> listOf("mob: \"ZOMBIE\"")
            DungeonInteractType.PLAYER_DEATH,
            DungeonInteractType.CUSTOM,
            -> listOf("# 该类型没有必需参数，按需补充")
        }
        return buildString {
            appendLine("# 由 /sd editor interact create 生成，请按需修改参数与脚本。")
            appendLine("type: ${type.name}")
            appendLine("# 是否仅触发一次")
            appendLine("first: false")
            appendLine("# 副本启动时自动启用（否则需 \$interact{name=...;operation=start} 启动）")
            appendLine("auto-start: true")
            appendLine()
            appendLine("parameter:")
            parameters.forEach { appendLine("  $it") }
            appendLine()
            appendLine("script:")
            appendLine("  - \"\$message{text=&e交互已触发。} @self\"")
        }
    }

    private fun reloadAfterSave(dungeonId: String): String? {
        return DungeonService.reloadOne(dungeonId).fold(
            onSuccess = { definition ->
                DungeonInstancePool.reloadDefinition(definition)
                null
            },
            onFailure = { throwable ->
                "配置已经写入，但重载副本 $dungeonId 失败：${throwable.message ?: throwable.javaClass.simpleName}"
            },
        )
    }

    private fun serializeLocation(location: Location, world: String): String {
        val yaw = location.yaw.toDouble()
        val pitch = location.pitch.toDouble()
        return "$world,${fmt(location.x)},${fmt(location.y)},${fmt(location.z)},${fmt(yaw)},${fmt(pitch)}"
    }

    private fun serializeLocation(location: DungeonLocation): String {
        return "${location.world},${fmt(location.x)},${fmt(location.y)},${fmt(location.z)},${fmt(location.yaw.toDouble())},${fmt(location.pitch.toDouble())}"
    }

    private fun validateNodeId(id: String): String? {
        return if (id.matches(Regex("[A-Za-z0-9_-]+"))) null else "ID 只能包含字母、数字、下划线和连字符。"
    }

    private fun fmt(value: Double): String {
        return if (value == value.toLong().toDouble()) value.toLong().toString() else value.toString()
    }
}
