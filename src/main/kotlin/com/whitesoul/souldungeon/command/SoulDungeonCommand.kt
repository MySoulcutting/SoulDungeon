package com.whitesoul.souldungeon.command

import com.whitesoul.souldungeon.config.SoulDungeonSettings
import com.whitesoul.souldungeon.dungeon.service.DungeonInstancePool
import com.whitesoul.souldungeon.dungeon.service.DungeonMapService
import com.whitesoul.souldungeon.dungeon.service.DungeonMonsterService
import com.whitesoul.souldungeon.dungeon.service.DungeonRuntime
import com.whitesoul.souldungeon.dungeon.service.DungeonService
import com.whitesoul.souldungeon.perf.PerformanceBench
import com.whitesoul.souldungeon.util.Message
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import taboolib.common.platform.ProxyCommandSender
import taboolib.common.platform.ProxyPlayer
import taboolib.common.platform.command.CommandBody
import taboolib.common.platform.command.CommandHeader
import taboolib.common.platform.command.PermissionDefault
import taboolib.common.platform.command.mainCommand
import taboolib.common.platform.command.subCommand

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
            execute<ProxyCommandSender> { sender, context, _ ->
                startDungeon(sender, context["dungeon"])
            }
        }
        execute<ProxyCommandSender> { sender, _, _ ->
            startDungeon(sender, null)
        }
    }

    @CommandBody
    val leave = subCommand {
        execute<ProxyCommandSender> { sender, _, _ ->
            leaveDungeon(sender)
        }
    }

    @CommandBody
    val reload = subCommand {
        execute<ProxyCommandSender> { sender, _, _ ->
            reload(sender)
        }
    }

    @CommandBody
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

    @CommandBody
    val instances = subCommand {
        execute<ProxyCommandSender> { sender, _, _ ->
            listInstances(sender)
        }
    }

    @CommandBody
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

    @CommandBody
    val complete = subCommand {
        execute<ProxyCommandSender> { sender, _, _ ->
            completeDungeon(sender)
        }
    }

    @CommandBody
    val fail = subCommand {
        execute<ProxyCommandSender> { sender, _, _ ->
            failDungeon(sender)
        }
    }

    @CommandBody(permission = "souldungeon.admin")
    val group = subCommand {
        literal("start") {
            dynamic("group") {
                suggestionUncheck<ProxyCommandSender> { sender, _ -> suggestMonsterGroups(sender) }
                execute<ProxyCommandSender> { sender, context, _ ->
                    operateMonsterGroup(sender, context["group"], start = true)
                }
            }
            execute<ProxyCommandSender> { sender, _, _ ->
                Message.send(sender, "&c用法：/sd group start <怪物组>")
            }
        }
        literal("stop") {
            dynamic("group") {
                suggestionUncheck<ProxyCommandSender> { sender, _ -> suggestMonsterGroups(sender) }
                execute<ProxyCommandSender> { sender, context, _ ->
                    operateMonsterGroup(sender, context["group"], start = false)
                }
            }
            execute<ProxyCommandSender> { sender, _, _ ->
                Message.send(sender, "&c用法：/sd group stop <怪物组>")
            }
        }
        execute<ProxyCommandSender> { sender, _, _ ->
            Message.send(sender, "&c用法：/sd group <start|stop> <怪物组>")
        }
    }

    @CommandBody(permission = "souldungeon.admin")
    val mobs = subCommand {
        execute<ProxyCommandSender> { sender, _, _ ->
            showMobs(sender)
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
        Message.send(sender, "&bSoulDungeon &7v0.2.0 命令帮助")
        Message.send(sender, "&f/sd list &7- 查看可挑战副本")
        Message.send(sender, "&f/sd info <副本> &7- 查看副本信息")
        Message.send(sender, "&f/sd start <副本> &7- 开始副本")
        Message.send(sender, "&f/sd leave &7- 离开当前副本")
        if (sender.hasPermission("souldungeon.admin")) {
            Message.send(sender, "&f/sd reload &7- 重载配置")
            Message.send(sender, "&f/sd import <世界名> &7- 导入地图模板")
            Message.send(sender, "&f/sd instances &7- 查看运行实例")
            Message.send(sender, "&f/sd stop <实例> &7- 停止运行实例")
            Message.send(sender, "&f/sd complete &7- 将当前副本判定为通关")
            Message.send(sender, "&f/sd fail &7- 将当前副本判定为失败")
            Message.send(sender, "&f/sd group <start|stop> <怪物组> &7- 调试怪物组")
            Message.send(sender, "&f/sd mobs &7- 查看当前副本怪物状态")
            Message.send(sender, "&f/sd bench <map|load|runtime> &7- 性能测试")
        }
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
        Message.send(sender, "&7怪物组：&f${definition.monsterGroups.size}")
        Message.send(sender, "&7脚本组：&f${definition.scripts.size}")
    }

    private fun startDungeon(sender: ProxyCommandSender, id: String?) {
        if (!check(sender, "souldungeon.start")) {
            return
        }
        val player = sender.asPlayer() ?: return
        if (id.isNullOrBlank()) {
            Message.send(sender, "&c用法：/sd start <副本>")
            return
        }
        val definition = DungeonService.get(id)
        if (definition == null) {
            Message.send(sender, "&c找不到副本：$id")
            return
        }
        val result = DungeonRuntime.start(player, definition)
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
        val result = DungeonMapService.importWorld(worldName)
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
            Message.send(sender, "&f- ${instance.id} &7副本：${instance.definition.id}，玩家：${instance.players.size}，怪物：${instance.trackedMobs.size}，运行：${instance.elapsedSeconds()}s")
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

    private fun operateMonsterGroup(sender: ProxyCommandSender, groupId: String?, start: Boolean) {
        if (!check(sender, "souldungeon.admin")) {
            return
        }
        val player = sender.asPlayer() ?: return
        if (groupId.isNullOrBlank()) {
            Message.send(sender, if (start) "&c用法：/sd group start <怪物组>" else "&c用法：/sd group stop <怪物组>")
            return
        }
        val instance = DungeonRuntime.getInstance(player)
        if (instance == null) {
            Message.send(sender, "&c你当前不在副本中。")
            return
        }
        val result = if (start) {
            DungeonMonsterService.startGroup(instance, groupId)
        } else {
            DungeonMonsterService.stopGroup(instance, groupId)
        }
        Message.send(sender, if (result.success) "&a${result.message}" else "&c${result.message}")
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

    private fun suggestMonsterGroups(sender: ProxyCommandSender): List<String> {
        if (sender is ProxyPlayer) {
            val player: Player = sender.cast()
            val instance = DungeonRuntime.getInstance(player)
            if (instance != null) {
                return instance.definition.monsterGroups.keys.toList()
            }
        }
        return DungeonService.dungeons
            .flatMap { it.monsterGroups.keys }
            .distinct()
            .sorted()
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

}
