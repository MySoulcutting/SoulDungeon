package com.whitesoul.souldungeon.command

import com.whitesoul.souldungeon.config.SoulDungeonSettings
import com.whitesoul.souldungeon.dungeon.service.DungeonEditorService
import com.whitesoul.souldungeon.dungeon.service.DungeonInstancePool
import com.whitesoul.souldungeon.dungeon.service.DungeonMapService
import com.whitesoul.souldungeon.dungeon.service.DungeonMonsterService
import com.whitesoul.souldungeon.dungeon.service.DungeonRuntime
import com.whitesoul.souldungeon.dungeon.service.DungeonSchemService
import com.whitesoul.souldungeon.dungeon.service.DungeonService
import com.whitesoul.souldungeon.dungeon.service.DungeonStageService
import com.whitesoul.souldungeon.dungeon.service.DungeonTeamService
import com.whitesoul.souldungeon.dungeon.service.DungeonVisualizeService
import com.whitesoul.souldungeon.hook.WorldEditHook
import com.whitesoul.souldungeon.perf.PerformanceBench
import com.whitesoul.souldungeon.util.Message
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import taboolib.common.platform.ProxyCommandSender
import taboolib.common.platform.ProxyPlayer
import taboolib.common.platform.command.CommandBody
import taboolib.common.platform.command.CommandHeader
import taboolib.common.platform.command.PermissionDefault
import taboolib.common.platform.command.component.CommandComponentDynamic
import taboolib.common.platform.command.mainCommand
import taboolib.common.platform.command.subCommand
import taboolib.module.ui.openMenu
import taboolib.module.ui.type.Basic

@CommandHeader(
    name = "sd",
    aliases = ["souldungeon"],
    description = "SoulDungeon 主命令",
    permissionDefault = PermissionDefault.TRUE,
)
object SoulDungeonCommand {

    @CommandBody
    val main = mainCommand {
        execute<ProxyCommandSender> { sender, _, _ ->
            sendHelp(sender)
        }
    }

    @CommandBody
    val help = subCommand {
        execute<ProxyCommandSender> { sender, _, _ ->
            sendHelp(sender)
        }
    }

    @CommandBody
    val list = subCommand {
        execute<ProxyCommandSender> { sender, _, _ ->
            listDungeons(sender)
        }
    }

    @CommandBody
    val info = subCommand {
        dynamic("dungeon") {
            suggestionUncheck<ProxyCommandSender> { _, _ -> DungeonService.ids() }
            execute<ProxyCommandSender> { sender, context, _ ->
                infoDungeon(sender, context["dungeon"])
            }
        }
        execute<ProxyCommandSender> { sender, _, _ ->
            infoDungeon(sender, null)
        }
    }

    @CommandBody
    val start = subCommand {
        dynamic("dungeon") {
            suggestionUncheck<ProxyCommandSender> { _, _ -> DungeonService.ids() }
            dynamic("arg_0", optional = true) {
                buildStartArgumentTail(0)
            }
            execute<ProxyCommandSender> { sender, context, _ ->
                startDungeon(sender, context["dungeon"], emptyList())
            }
        }
        execute<ProxyCommandSender> { sender, _, _ ->
            startDungeon(sender, null, emptyList())
        }
    }

    @CommandBody
    val leave = subCommand {
        execute<ProxyCommandSender> { sender, _, _ ->
            leaveDungeon(sender)
        }
    }

    @CommandBody(permission = "souldungeon.team", permissionDefault = PermissionDefault.TRUE)
    val team = subCommand {
        literal("create") {
            execute<ProxyCommandSender> { sender, _, _ -> teamAction(sender, "队伍已创建。") { player -> DungeonTeamService.create(player) } }
        }
        literal("disband") {
            execute<ProxyCommandSender> { sender, _, _ -> teamAction(sender, "队伍已解散。") { player -> DungeonTeamService.disband(player) } }
        }
        literal("quit") {
            execute<ProxyCommandSender> { sender, _, _ -> teamAction(sender, "已退出队伍。") { player -> DungeonTeamService.quit(player) } }
        }
        literal("info") {
            execute<ProxyCommandSender> { sender, _, _ -> showTeamInfo(sender) }
        }
        literal("invite") {
            dynamic("player") {
                suggestionUncheck<ProxyCommandSender> { _, _ -> Bukkit.getOnlinePlayers().map { it.name } }
                execute<ProxyCommandSender> { sender, context, _ ->
                    teamAction(sender, "邀请已发送。") { player -> DungeonTeamService.invite(player, context["player"]) }
                }
            }
            execute<ProxyCommandSender> { sender, _, _ -> Message.send(sender, "&c用法：/sd team invite <玩家>") }
        }
        literal("accept") {
            dynamic("player", optional = true) {
                execute<ProxyCommandSender> { sender, context, _ ->
                    teamAction(sender, "已加入队伍。") { player -> DungeonTeamService.accept(player, context["player"]) }
                }
            }
            execute<ProxyCommandSender> { sender, _, _ -> teamAction(sender, "已加入队伍。") { player -> DungeonTeamService.accept(player, null) } }
        }
        literal("deny") {
            dynamic("player", optional = true) {
                execute<ProxyCommandSender> { sender, context, _ ->
                    teamAction(sender, "已拒绝邀请。") { player -> DungeonTeamService.deny(player, context["player"]) }
                }
            }
            execute<ProxyCommandSender> { sender, _, _ -> teamAction(sender, "已拒绝邀请。") { player -> DungeonTeamService.deny(player, null) } }
        }
        literal("kick") {
            dynamic("player") {
                execute<ProxyCommandSender> { sender, context, _ ->
                    teamAction(sender, "玩家已移出队伍。") { player -> DungeonTeamService.kick(player, context["player"]) }
                }
            }
            execute<ProxyCommandSender> { sender, _, _ -> Message.send(sender, "&c用法：/sd team kick <玩家>") }
        }
        literal("transfer") {
            dynamic("player") {
                execute<ProxyCommandSender> { sender, context, _ ->
                    teamAction(sender, "队长已转让。") { player -> DungeonTeamService.transfer(player, context["player"]) }
                }
            }
            execute<ProxyCommandSender> { sender, _, _ -> Message.send(sender, "&c用法：/sd team transfer <玩家>") }
        }
        execute<ProxyCommandSender> { sender, _, _ ->
            Message.send(sender, "&c用法：/sd team <create|disband|quit|invite|accept|deny|kick|transfer|info>")
        }
    }

    @CommandBody(permission = "souldungeon.editor", permissionDefault = PermissionDefault.OP)
    val editor = subCommand {
        literal("create") {
            dynamic("dungeon") {
                execute<ProxyCommandSender> { sender, context, _ ->
                    val player = sender.asPlayer() ?: return@execute
                    val result = DungeonEditorService.createDungeon(player, context["dungeon"])
                    Message.send(sender, if (result.startsWith("已创建")) "&a$result" else "&c$result")
                }
            }
            execute<ProxyCommandSender> { sender, _, _ -> Message.send(sender, "&c用法：/sd editor create <副本>") }
        }
        literal("edit") {
            dynamic("dungeon") {
                suggestionUncheck<ProxyCommandSender> { _, _ -> DungeonService.ids() }
                execute<ProxyCommandSender> { sender, context, _ ->
                    val player = sender.asPlayer() ?: return@execute
                    val definition = DungeonService.get(context["dungeon"])
                    if (definition == null) {
                        Message.send(sender, "&c找不到副本：${context["dungeon"]}")
                        return@execute
                    }
                    DungeonEditorService.markEditing(player, true)
                    val result = DungeonRuntime.start(player, definition, includeTeam = false)
                    if (!result.success) {
                        DungeonEditorService.markEditing(player, false)
                        Message.send(sender, "&c${result.message}")
                    } else {
                        Message.send(sender, "&e正在进入 ${definition.displayName} 的编辑实例……")
                    }
                }
            }
            execute<ProxyCommandSender> { sender, _, _ -> Message.send(sender, "&c用法：/sd editor edit <副本>") }
        }
        literal("exit") {
            execute<ProxyCommandSender> { sender, _, _ ->
                val player = sender.asPlayer() ?: return@execute
                DungeonEditorService.markEditing(player, false)
                val result = DungeonRuntime.leave(player)
                if (result.success) {
                    Message.send(sender, "&a已退出编辑模式。")
                    Message.send(sender, "&7注意：方块改动不会写回模板，需要保留建筑请用 &f/sd editor save&7。")
                } else {
                    Message.send(sender, "&c${result.message}")
                }
            }
        }
        literal("wand") {
            execute<ProxyCommandSender> { sender, _, _ ->
                sender.asPlayer()?.let { DungeonEditorService.giveWand(it) }
            }
        }
        literal("pos1") {
            execute<ProxyCommandSender> { sender, _, _ ->
                val player = sender.asPlayer() ?: return@execute
                Message.send(sender, "&a已设置 pos1：${DungeonEditorService.setPos(player, 1)}")
            }
        }
        literal("pos2") {
            execute<ProxyCommandSender> { sender, _, _ ->
                val player = sender.asPlayer() ?: return@execute
                Message.send(sender, "&a已设置 pos2：${DungeonEditorService.setPos(player, 2)}")
            }
        }
        literal("spawn") {
            execute<ProxyCommandSender> { sender, _, _ ->
                val player = sender.asPlayer() ?: return@execute
                val result = DungeonEditorService.saveSpawn(player)
                Message.send(sender, if (result.startsWith("已保存")) "&a$result" else "&c$result")
            }
        }
        literal("leave-point") {
            execute<ProxyCommandSender> { sender, _, _ ->
                val player = sender.asPlayer() ?: return@execute
                val result = DungeonEditorService.saveLeaveLocation(player)
                Message.send(sender, if (result.startsWith("已保存")) "&a$result" else "&c$result")
            }
        }
        literal("area") {
            literal("create") {
                dynamic("id") {
                    execute<ProxyCommandSender> { sender, context, _ ->
                        val player = sender.asPlayer() ?: return@execute
                        val result = DungeonEditorService.saveArea(player, context["id"])
                        Message.send(sender, if (result.startsWith("已保存")) "&a$result" else "&c$result")
                    }
                }
            }
            execute<ProxyCommandSender> { sender, _, _ -> Message.send(sender, "&c用法：/sd editor area create <区域ID>") }
        }
        literal("obstacle") {
            literal("create") {
                dynamic("id") {
                    execute<ProxyCommandSender> { sender, context, _ ->
                        val player = sender.asPlayer() ?: return@execute
                        val result = DungeonEditorService.saveObstacle(player, context["id"])
                        Message.send(sender, if (result.startsWith("已保存")) "&a$result" else "&c$result")
                    }
                }
            }
            execute<ProxyCommandSender> { sender, _, _ -> Message.send(sender, "&c用法：/sd editor obstacle create <障碍组ID>") }
        }
        literal("mob") {
            literal("add") {
                dynamic("stage") {
                    suggestionUncheck<ProxyCommandSender> { sender, _ -> suggestEditorStages(sender) }
                    dynamic("type") {
                        suggestionUncheck<ProxyCommandSender> { _, _ -> listOf("VANILLA", "MYTHIC") }
                        dynamic("mob") {
                            execute<ProxyCommandSender> { sender, context, _ ->
                                addEditorMob(sender, context["stage"], context["type"], context["mob"], 1)
                            }
                            dynamic("amount", optional = true) {
                                suggestionUncheck<ProxyCommandSender> { _, _ -> listOf("1", "2", "3", "5", "10") }
                                execute<ProxyCommandSender> { sender, context, _ ->
                                    addEditorMob(
                                        sender,
                                        context["stage"],
                                        context["type"],
                                        context["mob"],
                                        context["amount"].toIntOrNull() ?: 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            literal("list") {
                dynamic("stage") {
                    suggestionUncheck<ProxyCommandSender> { sender, _ -> suggestEditorStages(sender) }
                    execute<ProxyCommandSender> { sender, context, _ ->
                        val player = sender.asPlayer() ?: return@execute
                        DungeonEditorService.listMobSpawns(player, context["stage"]).forEach { Message.send(sender, it) }
                    }
                }
                execute<ProxyCommandSender> { sender, _, _ ->
                    Message.send(sender, "&c用法：/sd editor mob list <阶段>")
                }
            }
            literal("remove") {
                dynamic("stage") {
                    suggestionUncheck<ProxyCommandSender> { sender, _ -> suggestEditorStages(sender) }
                    dynamic("index") {
                        execute<ProxyCommandSender> { sender, context, _ ->
                            val player = sender.asPlayer() ?: return@execute
                            val result = DungeonEditorService.removeMobSpawn(
                                player,
                                context["stage"],
                                context["index"].toIntOrNull() ?: -1,
                            )
                            Message.send(sender, if (result.startsWith("已")) "&a$result" else "&c$result")
                        }
                    }
                }
                execute<ProxyCommandSender> { sender, _, _ ->
                    Message.send(sender, "&c用法：/sd editor mob remove <阶段> <序号>")
                }
            }
            execute<ProxyCommandSender> { sender, _, _ ->
                Message.send(sender, "&b刷怪点命令：")
                Message.send(sender, "&f/sd editor mob add <阶段> <VANILLA|MYTHIC> <怪物名> [数量] &7- 在当前位置写入刷怪点")
                Message.send(sender, "&f/sd editor mob list <阶段> &7- 查看刷怪点")
                Message.send(sender, "&f/sd editor mob remove <阶段> <序号> &7- 删除刷怪点")
            }
        }
        literal("stage") {
            literal("create") {
                dynamic("id") {
                    execute<ProxyCommandSender> { sender, context, _ ->
                        val player = sender.asPlayer() ?: return@execute
                        val result = DungeonEditorService.createStage(player, context["id"], null)
                        Message.send(sender, if (result.startsWith("已")) "&a$result" else "&c$result")
                    }
                    dynamic("next", optional = true) {
                        execute<ProxyCommandSender> { sender, context, _ ->
                            val player = sender.asPlayer() ?: return@execute
                            val result = DungeonEditorService.createStage(player, context["id"], context["next"])
                            Message.send(sender, if (result.startsWith("已")) "&a$result" else "&c$result")
                        }
                    }
                }
                execute<ProxyCommandSender> { sender, _, _ ->
                    Message.send(sender, "&c用法：/sd editor stage create <ID> [下一阶段]")
                }
            }
            literal("list") {
                execute<ProxyCommandSender> { sender, _, _ ->
                    val player = sender.asPlayer() ?: return@execute
                    DungeonEditorService.listStages(player).forEach { Message.send(sender, it) }
                }
            }
            literal("remove") {
                dynamic("id") {
                    suggestionUncheck<ProxyCommandSender> { sender, _ -> suggestEditorStages(sender) }
                    execute<ProxyCommandSender> { sender, context, _ ->
                        val player = sender.asPlayer() ?: return@execute
                        val result = DungeonEditorService.removeStage(player, context["id"])
                        Message.send(sender, if (result.startsWith("已")) "&a$result" else "&c$result")
                    }
                }
                execute<ProxyCommandSender> { sender, _, _ ->
                    Message.send(sender, "&c用法：/sd editor stage remove <ID>")
                }
            }
            execute<ProxyCommandSender> { sender, _, _ ->
                Message.send(sender, "&b阶段命令：")
                Message.send(sender, "&f/sd editor stage create <ID> [下一阶段] &7- 创建阶段骨架")
                Message.send(sender, "&f/sd editor stage list &7- 列出阶段与推进关系")
                Message.send(sender, "&f/sd editor stage remove <ID> &7- 删除阶段")
            }
        }
        literal("interact") {
            literal("create") {
                dynamic("id") {
                    dynamic("type") {
                        suggestionUncheck<ProxyCommandSender> { _, _ -> DungeonEditorService.supportedInteractTypes() }
                        execute<ProxyCommandSender> { sender, context, _ ->
                            val player = sender.asPlayer() ?: return@execute
                            val result = DungeonEditorService.createInteract(player, context["id"], context["type"])
                            Message.send(sender, if (result.startsWith("已")) "&a$result" else "&c$result")
                        }
                    }
                }
                execute<ProxyCommandSender> { sender, _, _ ->
                    Message.send(sender, "&c用法：/sd editor interact create <ID> <TYPE>")
                }
            }
            literal("list") {
                execute<ProxyCommandSender> { sender, _, _ ->
                    val player = sender.asPlayer() ?: return@execute
                    DungeonEditorService.listInteracts(player).forEach { Message.send(sender, it) }
                }
            }
            execute<ProxyCommandSender> { sender, _, _ ->
                Message.send(sender, "&b交互命令：")
                Message.send(sender, "&f/sd editor interact create <ID> <TYPE> &7- 按注视方块生成交互文件")
                Message.send(sender, "&f/sd editor interact list &7- 列出交互")
            }
        }
        literal("visualize") {
            dynamic("target", optional = true) {
                suggestionUncheck<ProxyCommandSender> { _, _ -> listOf("all", "off", "areas", "obstacles", "spawns") }
                execute<ProxyCommandSender> { sender, context, _ ->
                    val player = sender.asPlayer() ?: return@execute
                    val result = DungeonEditorService.visualize(player, parseVisualizeTargets(context["target"]))
                    Message.send(sender, "&a$result")
                }
            }
            execute<ProxyCommandSender> { sender, _, _ ->
                val player = sender.asPlayer() ?: return@execute
                val current = DungeonEditorService.currentVisualizeTargets(player)
                if (current.isEmpty()) {
                    Message.send(sender, "&7粒子可视化未开启。用法：/sd editor visualize <all|off|areas,obstacles,spawns>")
                } else {
                    Message.send(sender, "&7当前显示：&f${current.joinToString("、") { it.name.lowercase() }}")
                }
            }
        }
        literal("save") {
            execute<ProxyCommandSender> { sender, _, _ ->
                val player = sender.asPlayer() ?: return@execute
                val result = DungeonEditorService.saveWorldToTemplate(player)
                Message.send(sender, if (result.startsWith("已保存")) "&a$result" else "&c$result")
            }
        }
        literal("menu") {
            dynamic("dungeon") {
                suggestionUncheck<ProxyCommandSender> { _, _ -> DungeonService.ids() }
                execute<ProxyCommandSender> { sender, context, _ ->
                    val player = sender.asPlayer() ?: return@execute
                    openEditorMenu(player, context["dungeon"])
                }
            }
            execute<ProxyCommandSender> { sender, _, _ -> Message.send(sender, "&c用法：/sd editor menu <副本>") }
        }
        execute<ProxyCommandSender> { sender, _, _ ->
            Message.send(sender, "&b编辑器命令：")
            Message.send(sender, "&f/sd editor create <副本> &7- 创建副本骨架")
            Message.send(sender, "&f/sd editor edit <副本> &7- 进入编辑实例")
            Message.send(sender, "&f/sd editor exit &7- 退出编辑模式")
            Message.send(sender, "&f/sd editor wand|pos1|pos2 &7- 选区工具")
            Message.send(sender, "&f/sd editor stage create|list|remove &7- 阶段")
            Message.send(sender, "&f/sd editor mob add|list|remove &7- 刷怪点")
            Message.send(sender, "&f/sd editor interact create|list &7- 交互文件")
            Message.send(sender, "&f/sd editor visualize <all|off> &7- 粒子显示区域/障碍/刷怪点")
            Message.send(sender, "&f/sd editor area|obstacle create <ID> &7- 保存选区")
            Message.send(sender, "&f/sd editor spawn|leave-point &7- 保存出生点/返回点")
            Message.send(sender, "&f/sd editor menu <副本> &7- 编辑菜单")
        }
    }

    @CommandBody(permission = "souldungeon.admin")
    val reload = subCommand {
        execute<ProxyCommandSender> { sender, _, _ ->
            reload(sender)
        }
    }

    @CommandBody(permission = "souldungeon.admin")
    val `import` = subCommand {
        dynamic("world") {
            suggestionUncheck<ProxyCommandSender> { _, _ -> Bukkit.getWorlds().map { it.name } }
            execute<ProxyCommandSender> { sender, context, _ ->
                importMap(sender, context["world"])
            }
        }
        execute<ProxyCommandSender> { sender, _, _ ->
            importMap(sender, null)
        }
    }

    @CommandBody(permission = "souldungeon.admin")
    val instances = subCommand {
        execute<ProxyCommandSender> { sender, _, _ ->
            listInstances(sender)
        }
    }

    @CommandBody(permission = "souldungeon.admin")
    val stop = subCommand {
        dynamic("instance") {
            suggestionUncheck<ProxyCommandSender> { _, _ -> DungeonRuntime.runningInstances.map { it.id } }
            execute<ProxyCommandSender> { sender, context, _ ->
                stopInstance(sender, context["instance"])
            }
        }
        execute<ProxyCommandSender> { sender, _, _ ->
            stopInstance(sender, null)
        }
    }

    @CommandBody(permission = "souldungeon.admin")
    val complete = subCommand {
        execute<ProxyCommandSender> { sender, _, _ ->
            completeDungeon(sender)
        }
    }

    @CommandBody(permission = "souldungeon.admin")
    val fail = subCommand {
        execute<ProxyCommandSender> { sender, _, _ ->
            failDungeon(sender)
        }
    }

    @CommandBody(permission = "souldungeon.admin")
    val stage = subCommand {
        literal("enter") {
            dynamic("stage") {
                suggestionUncheck<ProxyCommandSender> { sender, _ -> suggestStages(sender) }
                execute<ProxyCommandSender> { sender, context, _ ->
                    enterStage(sender, context["stage"])
                }
            }
            execute<ProxyCommandSender> { sender, _, _ ->
                Message.send(sender, "&c用法：/sd stage enter <阶段>")
            }
        }
        literal("list") {
            execute<ProxyCommandSender> { sender, _, _ -> listStages(sender) }
        }
        execute<ProxyCommandSender> { sender, _, _ ->
            Message.send(sender, "&c用法：/sd stage <enter|list>")
        }
    }

    @CommandBody(permission = "souldungeon.admin")
    val mobs = subCommand {
        execute<ProxyCommandSender> { sender, _, _ ->
            showMobs(sender)
        }
    }

    @CommandBody
    val records = subCommand {
        dynamic("dungeon") {
            suggestionUncheck<ProxyCommandSender> { _, _ -> DungeonService.ids() }
            execute<ProxyCommandSender> { sender, context, _ ->
                if (!check(sender, "souldungeon.user")) {
                    return@execute
                }
                val lines = com.whitesoul.souldungeon.dungeon.service.DungeonRecordService.recordLines(context["dungeon"])
                if (lines.isEmpty()) {
                    Message.send(sender, "&7该副本暂无通关记录。")
                    return@execute
                }
                Message.send(sender, "&b副本通关记录：")
                lines.forEach { Message.send(sender, it) }
            }
        }
        execute<ProxyCommandSender> { sender, _, _ ->
            Message.send(sender, "&c用法：/sd records <副本>")
        }
    }

    @CommandBody(permission = "souldungeon.admin")
    val schem = subCommand {
        literal("import") {
            dynamic("file") {
                suggestionUncheck<ProxyCommandSender> { _, _ -> DungeonSchemService.availableSchematics() }
                execute<ProxyCommandSender> { sender, context, _ ->
                    importSchematic(sender, context["file"], context["file"])
                }
                dynamic("dungeon", optional = true) {
                    execute<ProxyCommandSender> { sender, context, _ ->
                        importSchematic(sender, context["file"], context["dungeon"])
                    }
                }
            }
            execute<ProxyCommandSender> { sender, _, _ ->
                Message.send(sender, "&c用法：/sd schem import <蓝图名> [副本ID]")
            }
        }
        literal("list") {
            execute<ProxyCommandSender> { sender, _, _ -> listSchematics(sender) }
        }
        execute<ProxyCommandSender> { sender, _, _ ->
            Message.send(sender, "&b蓝图命令：")
            Message.send(sender, "&f/sd schem import <蓝图名> [副本ID] &7- 把 .schem 导入为副本地图模板")
            Message.send(sender, "&f/sd schem list &7- 列出 schematics/ 下的蓝图")
        }
    }

    @CommandBody(permission = "souldungeon.admin")
    val doctor = subCommand {
        dynamic("dungeon") {
            suggestionUncheck<ProxyCommandSender> { _, _ -> DungeonService.ids() }
            execute<ProxyCommandSender> { sender, context, _ ->
                val definition = DungeonService.get(context["dungeon"])
                if (definition == null) {
                    Message.send(sender, "&c找不到副本：${context["dungeon"]}")
                    return@execute
                }
                val problems = com.whitesoul.souldungeon.dungeon.service.DungeonDoctorService.check(definition)
                if (problems.isEmpty()) {
                    Message.send(sender, "&a副本 ${definition.id} 配置检查通过，未发现问题。")
                    return@execute
                }
                val errors = problems.count { it.startsWith("ERROR") }
                val warns = problems.count { it.startsWith("WARN") }
                Message.send(sender, "&c副本 ${definition.id} 检查发现 $errors 个错误，$warns 个警告：")
                problems.take(15).forEach { Message.send(sender, if (it.startsWith("ERROR")) "&c$it" else "&e$it") }
                if (problems.size > 15) {
                    Message.send(sender, "&7...以及另外 ${problems.size - 15} 条问题")
                }
            }
        }
        execute<ProxyCommandSender> { sender, _, _ ->
            Message.send(sender, "&c用法：/sd doctor <副本>")
        }
    }

    @CommandBody(permission = "souldungeon.admin")
    val bench = subCommand {
        literal("map") {
            dynamic("dungeon") {
                suggestionUncheck<ProxyCommandSender> { _, _ -> DungeonService.ids() }
                execute<ProxyCommandSender> { sender, context, _ ->
                    benchMap(sender, context["dungeon"], 1)
                }
                dynamic("times", optional = true) {
                    suggestionUncheck<ProxyCommandSender> { _, _ -> listOf("1", "3", "5", "10", "20") }
                    execute<ProxyCommandSender> { sender, context, times ->
                        benchMap(sender, context["dungeon"], times.toIntOrNull() ?: 1)
                    }
                }
            }
        }
        literal("load") {
            execute<ProxyCommandSender> { sender, _, _ ->
                benchLoad(sender)
            }
        }
        literal("runtime") {
            execute<ProxyCommandSender> { sender, _, _ ->
                benchRuntime(sender)
            }
        }
        execute<ProxyCommandSender> { sender, _, _ ->
            Message.send(sender, "&c用法：/sd bench <map|load|runtime>")
        }
    }


    private fun sendHelp(sender: ProxyCommandSender) {
        Message.send(sender, "&bSoulDungeon &7v1.2.0 命令帮助")
        Message.send(sender, "&f/sd list &7- 查看可挑战副本")
        Message.send(sender, "&f/sd info <副本> &7- 查看副本信息")
        Message.send(sender, "&f/sd start <副本> [参数...] &7- 开始副本（队伍一起进入）")
        Message.send(sender, "&f/sd leave &7- 离开当前副本")
        Message.send(sender, "&f/sd records <副本> &7- 查看通关记录")
        Message.send(sender, "&f/sd team <create|invite|accept|...> &7- 队伍命令")
        if (sender.hasPermission("souldungeon.admin")) {
            Message.send(sender, "&f/sd reload &7- 重载配置")
            Message.send(sender, "&f/sd import <世界名> &7- 导入地图模板")
            Message.send(sender, "&f/sd instances &7- 查看运行实例")
            Message.send(sender, "&f/sd stop <实例> &7- 停止运行实例")
            Message.send(sender, "&f/sd complete &7- 将当前副本判定为通关")
            Message.send(sender, "&f/sd fail &7- 将当前副本判定为失败")
            Message.send(sender, "&f/sd stage <enter|list> &7- 查看或切换阶段")
            Message.send(sender, "&f/sd mobs &7- 查看当前副本怪物状态")
            Message.send(sender, "&f/sd doctor <副本> &7- 检查副本配置")
            Message.send(sender, "&f/sd bench <map|load|runtime> &7- 性能测试")
        }
        if (sender.hasPermission("souldungeon.editor")) {
            Message.send(sender, "&f/sd editor <edit|area|obstacle|...> &7- 在线编辑器")
        }
    }

    private fun openEditorMenu(player: Player, dungeonId: String) {
        val definition = DungeonService.get(dungeonId)
        if (definition == null) {
            Message.send(player, "&c找不到副本：$dungeonId")
            return
        }
        player.openMenu<Basic>("&8副本编辑 &f- ${definition.displayName}") {
            rows(3)
            set(
                11,
                org.bukkit.inventory.ItemStack(org.bukkit.Material.GOLDEN_AXE).let { item ->
                    val meta = item.itemMeta!!
                    meta.setDisplayName("&b获取选区工具".color())
                    item.itemMeta = meta
                    item
                },
            ) { player.performCommand("sd editor wand") }
            set(
                13,
                org.bukkit.inventory.ItemStack(org.bukkit.Material.NETHER_STAR).let { item ->
                    val meta = item.itemMeta!!
                    meta.setDisplayName("&a保存出生点到脚下".color())
                    item.itemMeta = meta
                    item
                },
            ) { player.performCommand("sd editor spawn") }
            set(
                15,
                org.bukkit.inventory.ItemStack(org.bukkit.Material.OAK_DOOR).let { item ->
                    val meta = item.itemMeta!!
                    meta.setDisplayName("&c退出编辑模式".color())
                    item.itemMeta = meta
                    item
                },
            ) { player.performCommand("sd editor exit") }
        }
    }

    private fun String.color(): String {
        return org.bukkit.ChatColor.translateAlternateColorCodes('&', this)
    }

    private fun listDungeons(sender: ProxyCommandSender) {
        if (!check(sender, "souldungeon.user")) {
            return
        }
        val dungeons = DungeonService.dungeons
        if (dungeons.isEmpty()) {
            Message.send(sender, "&c当前没有已加载的副本。")
            return
        }
        Message.send(sender, "&7已加载副本：")
        dungeons.forEach { definition ->
            Message.send(sender, "&f- ${definition.id} &7(${definition.displayName}&7)")
        }
    }

    private fun infoDungeon(sender: ProxyCommandSender, id: String?) {
        if (!check(sender, "souldungeon.user")) {
            return
        }
        if (id.isNullOrBlank()) {
            Message.send(sender, "&c用法：/sd info <副本>")
            return
        }
        val definition = DungeonService.get(id)
        if (definition == null) {
            Message.send(sender, "&c找不到副本：$id")
            return
        }
        Message.send(sender, "&b${definition.displayName} &7(${definition.id})")
        definition.description.forEach { line -> Message.send(sender, line) }
        Message.send(sender, "&7地图模式：&f${definition.mapMode.name} &7世界：&f${definition.mapWorld}")
        Message.send(sender, "&7阶段：&f${definition.stages.size}")
        Message.send(sender, "&7脚本组：&f${definition.scripts.size}")
    }

    private fun startDungeon(sender: ProxyCommandSender, id: String?, args: List<String>) {
        if (!check(sender, "souldungeon.start")) {
            return
        }
        val player = sender.asPlayer() ?: return
        if (id.isNullOrBlank()) {
            Message.send(sender, "&c用法：/sd start <副本> [启动参数...]")
            return
        }
        val definition = DungeonService.get(id)
        if (definition == null) {
            Message.send(sender, "&c找不到副本：$id")
            return
        }
        val result = DungeonRuntime.start(player, definition, args)
        if (!result.success) {
            Message.send(sender, "&c${result.message}")
        }
    }

    private fun leaveDungeon(sender: ProxyCommandSender) {
        if (!check(sender, "souldungeon.leave")) {
            return
        }
        val player = sender.asPlayer() ?: return
        val result = DungeonRuntime.leave(player)
        if (!result.success) {
            Message.send(sender, "&c${result.message}")
        }
    }

    private fun teamAction(sender: ProxyCommandSender, successMessage: String, action: (Player) -> Result<*>) {
        val player = sender.asPlayer() ?: return
        val result = action(player)
        result.onSuccess {
            Message.send(sender, "&a$successMessage")
        }.onFailure { throwable ->
            Message.send(sender, "&c${throwable.message ?: "操作失败。"}")
        }
    }

    private fun showTeamInfo(sender: ProxyCommandSender) {
        val player = sender.asPlayer() ?: return
        val team = DungeonTeamService.teamOf(player)
        if (team == null) {
            Message.send(sender, "&7你当前没有队伍，使用 &f/sd team create &7创建。")
            return
        }
        Message.send(sender, "&b队伍成员（${team.members.size}/${SoulDungeonSettings.teamMaxSize}）：")
        team.members.forEach { uuid ->
            val name = Bukkit.getOfflinePlayer(uuid).name ?: uuid.toString().substring(0, 8)
            val tag = if (uuid == team.leader) "&6[队长] " else "&7"
            val online = if (Bukkit.getPlayer(uuid) != null) "&a在线" else "&8离线"
            Message.send(sender, "$tag&f$name $online")
        }
    }

    private fun reload(sender: ProxyCommandSender) {
        if (!check(sender, "souldungeon.admin")) {
            return
        }
        SoulDungeonSettings.reload()
        val report = DungeonService.reload()
        DungeonInstancePool.reload(DungeonService.dungeons)
        Message.send(sender, "&a重载完成：加载 ${report.loaded} 个副本，失败 ${report.failed} 个。")
        report.errors.take(5).forEach { error -> Message.send(sender, "&c- $error") }
    }

    private fun importMap(sender: ProxyCommandSender, worldName: String?) {
        if (!check(sender, "souldungeon.admin")) {
            return
        }
        if (worldName.isNullOrBlank()) {
            Message.send(sender, "&c用法：/sd import <世界名>")
            return
        }
        Message.send(sender, "&e正在异步导入地图 $worldName，完成后会自动重载副本配置。")
        DungeonMapService.importWorldAsync(worldName).thenAccept { result ->
            if (result.success) {
                val report = DungeonService.reload()
                DungeonInstancePool.reload(DungeonService.dungeons)
                Message.send(sender, "&a${result.message}")
                Message.send(sender, "&7副本配置已重载：加载 ${report.loaded} 个副本，失败 ${report.failed} 个。")
                report.errors.take(5).forEach { error -> Message.send(sender, "&c- $error") }
            } else {
                Message.send(sender, "&c${result.message}")
            }
        }
    }

    private fun importSchematic(sender: ProxyCommandSender, fileName: String, dungeonId: String?) {
        if (!check(sender, "souldungeon.admin")) {
            return
        }
        if (!WorldEditHook.isAvailable()) {
            Message.send(sender, "&c未安装或未启用 WorldEdit / FastAsyncWorldEdit，无法导入 .schem。")
            return
        }
        val targetId = dungeonId?.trim()?.takeIf { it.isNotEmpty() }
            ?: fileName.trim().lowercase()
        Message.send(sender, "&e正在导入蓝图 $fileName，大蓝图会短暂卡顿……")
        DungeonSchemService.importAsync(fileName, targetId).thenAccept { result ->
            if (result.success) {
                val report = DungeonService.reload()
                DungeonInstancePool.reload(DungeonService.dungeons)
                Message.send(sender, "&a${result.message}")
                Message.send(sender, "&7副本配置已重载：加载 ${report.loaded} 个副本，失败 ${report.failed} 个。")
                report.errors.take(5).forEach { error -> Message.send(sender, "&c- $error") }
            } else {
                Message.send(sender, "&c${result.message}")
            }
        }
    }

    private fun listSchematics(sender: ProxyCommandSender) {
        if (!check(sender, "souldungeon.admin")) {
            return
        }
        val schematics = DungeonSchemService.availableSchematics()
        if (schematics.isEmpty()) {
            Message.send(sender, "&7没有找到 .schem 蓝图。")
            Message.send(sender, "&7把 WorldEdit 保存的 .schem 放到：&f${DungeonSchemService.schematicFolder.path}")
            return
        }
        Message.send(sender, "&b可用蓝图（${schematics.size}）")
        schematics.forEach { name -> Message.send(sender, "&7- &f$name") }
    }

    private fun listInstances(sender: ProxyCommandSender) {
        if (!check(sender, "souldungeon.admin")) {
            return
        }
        val instances = DungeonRuntime.runningInstances
        if (instances.isEmpty()) {
            Message.send(sender, "&7当前没有运行中的副本实例。")
            return
        }
        Message.send(sender, "&7运行实例：")
        instances.forEach { instance ->
            Message.send(sender, "&f- ${instance.id} &7副本：${instance.definition.id}，状态：${instance.state.name}，玩家：${instance.players.size}，怪物：${instance.trackedMobs.size}，耗时：${instance.elapsedSeconds()}s")
        }
    }

    private fun stopInstance(sender: ProxyCommandSender, instanceId: String?) {
        if (!check(sender, "souldungeon.admin")) {
            return
        }
        if (instanceId.isNullOrBlank()) {
            Message.send(sender, "&c用法：/sd stop <实例>")
            return
        }
        val result = DungeonRuntime.stop(instanceId)
        Message.send(sender, if (result.success) "&a${result.message}" else "&c${result.message}")
    }

    private fun completeDungeon(sender: ProxyCommandSender) {
        if (!check(sender, "souldungeon.admin")) {
            return
        }
        val player = sender.asPlayer() ?: return
        val result = DungeonRuntime.complete(player)
        Message.send(sender, if (result.success) "&a${result.message}" else "&c${result.message}")
    }

    private fun failDungeon(sender: ProxyCommandSender) {
        if (!check(sender, "souldungeon.admin")) {
            return
        }
        val player = sender.asPlayer() ?: return
        val result = DungeonRuntime.fail(player)
        Message.send(sender, if (result.success) "&a${result.message}" else "&c${result.message}")
    }

    private fun enterStage(sender: ProxyCommandSender, stageId: String?) {
        if (!check(sender, "souldungeon.admin")) {
            return
        }
        val player = sender.asPlayer() ?: return
        if (stageId.isNullOrBlank()) {
            Message.send(sender, "&c用法：/sd stage enter <阶段>")
            return
        }
        val instance = DungeonRuntime.getInstance(player)
        if (instance == null) {
            Message.send(sender, "&c你当前不在副本中。")
            return
        }
        val result = DungeonStageService.enterStage(instance, stageId)
        Message.send(sender, if (result.success) "&a${result.message}" else "&c${result.message}")
    }

    private fun listStages(sender: ProxyCommandSender) {
        if (!check(sender, "souldungeon.admin")) {
            return
        }
        val player = sender.asPlayer() ?: return
        val instance = DungeonRuntime.getInstance(player)
        if (instance == null) {
            Message.send(sender, "&c你当前不在副本中。")
            return
        }
        val stages = instance.definition.stages
        if (stages.isEmpty()) {
            Message.send(sender, "&7该副本未配置 stages.yml。")
            return
        }
        Message.send(sender, "&b阶段列表（当前：&f${instance.currentStage ?: "无"}&b）")
        stages.values.forEach { stage ->
            val marker = if (stage.id == instance.currentStage) "&a▶" else "&7-"
            val spawn = if (stage.spawnRules.isEmpty()) "无刷怪" else "${stage.spawnRules.size} 个刷怪点"
            Message.send(sender, "$marker &f${stage.id} &7($spawn → ${stage.next ?: "结束"})")
        }
    }

    private fun showMobs(sender: ProxyCommandSender) {
        if (!check(sender, "souldungeon.admin")) {
            return
        }
        val player = sender.asPlayer() ?: return
        val instance = DungeonRuntime.getInstance(player)
        if (instance == null) {
            Message.send(sender, "&c你当前不在副本中。")
            return
        }
        Message.send(sender, "&b实例 ${instance.id} 怪物状态")
        DungeonMonsterService.statusLines(instance).forEach { line -> Message.send(sender, line) }
    }

    private fun suggestStages(sender: ProxyCommandSender): List<String> {
        if (sender is ProxyPlayer) {
            val player: Player = sender.cast()
            val instance = DungeonRuntime.getInstance(player)
            if (instance != null) {
                return instance.definition.stages.keys.toList()
            }
        }
        return DungeonService.dungeons
            .flatMap { it.stages.keys }
            .distinct()
            .sorted()
    }

    private fun addEditorMob(sender: ProxyCommandSender, stageId: String, typeName: String, mobName: String, amount: Int) {
        val player = sender.asPlayer() ?: return
        val result = DungeonEditorService.addMobSpawn(player, stageId, typeName, mobName, amount, 0.0)
        Message.send(sender, if (result.startsWith("已")) "&a$result" else "&c$result")
    }

    private fun suggestEditorStages(sender: ProxyCommandSender): List<String> {
        if (sender is ProxyPlayer) {
            val player: Player = sender.cast()
            val instance = DungeonRuntime.getInstance(player)
            if (instance != null) {
                return instance.definition.stages.keys.toList()
            }
        }
        return DungeonService.dungeons
            .flatMap { it.stages.keys }
            .distinct()
            .sorted()
    }

    /** 解析 /sd editor visualize 的参数：all、off，或逗号分隔的 areas/obstacles/spawns。 */
    private fun parseVisualizeTargets(raw: String?): Set<DungeonVisualizeService.Target> {
        val value = raw?.trim()?.lowercase().orEmpty()
        return when (value) {
            "", "off", "none", "false" -> emptySet()
            "all" -> DungeonVisualizeService.Target.entries.toSet()
            else -> value.split(',')
                .mapNotNull { token ->
                    DungeonVisualizeService.Target.entries.firstOrNull { it.name.equals(token.trim(), ignoreCase = true) }
                }
                .toSet()
        }
    }

    private fun benchMap(sender: ProxyCommandSender, dungeonId: String, times: Int) {
        if (!check(sender, "souldungeon.admin")) {
            return
        }
        val definition = DungeonService.get(dungeonId)
        if (definition == null) {
            Message.send(sender, "&c找不到副本：$dungeonId")
            return
        }
        Message.send(sender, "&7开始地图实例性能测试：副本 &f${definition.id}&7，次数 &f${times.coerceIn(1, 20)}&7。")
        PerformanceBench.benchMap(definition, times) { report ->
            Message.send(sender, "&b[Bench:Map] &7副本：&f${report.dungeonId} &7模板：&f${report.templateWorld}")
            Message.send(sender, "&7模板统计：文件=&f${report.templateStats.fileCount} &7region=&f${report.templateStats.regionFiles} &7体积=&f${report.templateStats.bytes.formatBytes()}")
            Message.send(sender, "&7成功/失败：&a${report.successCount}&7/&c${report.failureCount} &7总耗时：&f${report.totalMillis.formatMs()}")
            Message.send(sender, "&7创建总耗时：avg=&f${report.averageCreateMillis().formatMs()} &7min=&f${report.minCreateMillis().formatMs()} &7max=&f${report.maxCreateMillis().formatMs()}")
            Message.send(sender, "&7线程耗时：异步avg=&f${report.averageAsyncMillis().formatMs()} &7主线程avg=&f${report.averageMainThreadMillis().formatMs()}")
            Message.send(sender, "&7分项耗时：复制avg=&f${report.averageCopyMillis().formatMs()} &7加载avg=&f${report.averageLoadMillis().formatMs()} &7预加载avg=&f${report.averagePreloadMillis().formatMs()} &7区块avg=&f${"%.1f".format(report.averagePreloadedChunks())}")
            Message.send(sender, "&7销毁耗时：avg=&f${report.averageDestroyMillis().formatMs()} &7内存变化：&f${report.memoryBefore.usedBytes.formatBytes()} -> ${report.memoryAfter.usedBytes.formatBytes()}")
            report.rounds.filter { !it.success }.take(5).forEach { round ->
                Message.send(sender, "&c#${round.index} ${round.worldName}: ${round.error}")
            }
        }
    }

    private fun benchLoad(sender: ProxyCommandSender) {
        if (!check(sender, "souldungeon.admin")) {
            return
        }
        val report = PerformanceBench.benchLoad()
        DungeonInstancePool.reload(DungeonService.dungeons)
        Message.send(sender, "&b[Bench:Load] &7耗时：&f${report.totalMillis.formatMs()} &7加载：&a${report.report.loaded} &7失败：&c${report.report.failed}")
        Message.send(sender, "&7内存变化：&f${report.memoryBefore.usedBytes.formatBytes()} -> ${report.memoryAfter.usedBytes.formatBytes()}")
        report.report.errors.take(5).forEach { error -> Message.send(sender, "&c- $error") }
    }

    private fun benchRuntime(sender: ProxyCommandSender) {
        if (!check(sender, "souldungeon.admin")) {
            return
        }
        val report = PerformanceBench.runtimeStats()
        Message.send(sender, "&b[Bench:Runtime] &7运行实例：&f${report.runningInstances} &7追踪玩家：&f${report.trackedPlayers} &7已加载世界：&f${report.loadedWorlds}")
        Message.send(sender, "&7内存：used=&f${report.memory.usedBytes.formatBytes()} &7total=&f${report.memory.totalBytes.formatBytes()} &7max=&f${report.memory.maxBytes.formatBytes()}")
    }

    private fun Double.formatMs(): String {
        return "%.2fms".format(this)
    }

    private fun Long.formatBytes(): String {
        val mb = this / 1024.0 / 1024.0
        return "%.2fMB".format(mb)
    }

    private fun check(sender: ProxyCommandSender, permission: String): Boolean {
        if (sender.hasPermission(permission) || sender.hasPermission("souldungeon.admin")) {
            return true
        }
        Message.send(sender, "&c你缺少权限：$permission")
        return false
    }

    private fun ProxyCommandSender.asPlayer(): Player? {
        if (this !is ProxyPlayer) {
            Message.send(this, "&c该命令只能由玩家执行。")
            return null
        }
        return cast()
    }

    private fun CommandComponentDynamic.buildStartArgumentTail(index: Int) {
        execute<ProxyCommandSender> { sender, context, _ ->
            val args = (0..index).mapNotNull { argumentIndex -> context.getOrNull("arg_$argumentIndex") }
            startDungeon(sender, context["dungeon"], args)
        }
        if (index + 1 < MAX_START_ARGUMENTS) {
            dynamic("arg_${index + 1}", optional = true) {
                buildStartArgumentTail(index + 1)
            }
        }
    }

    private const val MAX_START_ARGUMENTS = 10

}
