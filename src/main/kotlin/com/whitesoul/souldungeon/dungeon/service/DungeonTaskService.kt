package com.whitesoul.souldungeon.dungeon.service

import com.whitesoul.souldungeon.config.SoulDungeonSettings
import com.whitesoul.souldungeon.dungeon.model.DungeonInstance
import com.whitesoul.souldungeon.dungeon.model.DungeonOperationResult
import com.whitesoul.souldungeon.dungeon.model.DungeonState
import com.whitesoul.souldungeon.dungeon.script.DungeonScriptService
import com.whitesoul.souldungeon.util.Message
import org.bukkit.Bukkit
import taboolib.common.platform.function.submit
import taboolib.common.platform.service.PlatformExecutor

/**
 * 地牢任务系统（DungeonTask 对齐）。
 * 任务没有触发者，脚本一律以 @dungeon 语义执行。
 */
object DungeonTaskService {

    fun startAutoTasks(instance: DungeonInstance) {
        instance.definition.tasks.values
            .filter { it.autoStart }
            .forEach { task ->
                val result = startTask(instance, task.id)
                if (!result.success) {
                    DungeonScriptService.sendToPlayers(instance, "&c任务 ${task.id} 自动启动失败：${result.message}")
                    debug(instance, "任务 ${task.id} 自动启动失败：${result.message}")
                }
            }
    }

    fun startTask(instance: DungeonInstance, taskId: String): DungeonOperationResult {
        if (instance.state != DungeonState.RUNNING) {
            return DungeonOperationResult.failure("副本实例 ${instance.id} 当前不可启动任务。")
        }
        val task = instance.definition.tasks.entries.firstOrNull { it.key.equals(taskId, ignoreCase = true) }?.value
            ?: return DungeonOperationResult.failure("找不到任务：$taskId")
        if (task.id in instance.activeTasks) {
            return DungeonOperationResult.failure("任务 ${task.id} 已在运行中。")
        }
        val tasks = arrayListOf<PlatformExecutor.PlatformTask>()
        when (task.mode) {
            com.whitesoul.souldungeon.dungeon.model.task.DungeonTaskMode.TIMING -> {
                task.timingScripts.forEach { (seconds, script) ->
                    if (seconds < 0) {
                        return@forEach
                    }
                    val scheduled = submit(delay = seconds * 20L) {
                        val running = instance.activeTasks[task.id]
                        running?.remove(this)
                        if (running != null && running.isEmpty()) {
                            // 全部时间点已触发，任务结束，taskcontain 不再判定为运行中。
                            instance.activeTasks.remove(task.id)
                        }
                        if (instance.state != DungeonState.RUNNING) {
                            return@submit
                        }
                        debug(instance, "TIMING 任务 ${task.id} 触发（${seconds}s）。")
                        DungeonScriptService.execute(instance, script)
                    }
                    tasks += scheduled
                }
            }
            com.whitesoul.souldungeon.dungeon.model.task.DungeonTaskMode.CYCLE -> {
                val period = task.periodTicks.coerceAtLeast(1L)
                val scheduled = submit(period = period, delay = period) {
                    if (instance.state != DungeonState.RUNNING) {
                        return@submit
                    }
                    DungeonScriptService.execute(instance, task.cycleScript)
                }
                tasks += scheduled
            }
        }
        instance.activeTasks[task.id] = tasks
        debug(instance, "任务 ${task.id} 已启动（${task.mode.name}）。")
        return DungeonOperationResult.success("任务 ${task.id} 已启动。", instance)
    }

    fun stopTask(instance: DungeonInstance, taskId: String): DungeonOperationResult {
        val entry = instance.activeTasks.entries.firstOrNull { it.key.equals(taskId, ignoreCase = true) }
            ?: return DungeonOperationResult.failure("任务未在运行：$taskId")
        entry.value.forEach { it.cancel() }
        instance.activeTasks -= entry.key
        debug(instance, "任务 ${entry.key} 已停止。")
        return DungeonOperationResult.success("任务 ${entry.key} 已停止。", instance)
    }

    fun isRunning(instance: DungeonInstance, taskId: String): Boolean {
        return instance.activeTasks.keys.any { it.equals(taskId, ignoreCase = true) }
    }

    fun cleanup(instance: DungeonInstance) {
        instance.activeTasks.values.flatten().forEach { it.cancel() }
        instance.activeTasks.clear()
    }

    fun statusLines(instance: DungeonInstance): List<String> {
        val running = instance.activeTasks.keys
        return listOf(
            "&7运行任务：&f${if (running.isEmpty()) "无" else running.joinToString(", ")}",
        )
    }

    private fun debug(instance: DungeonInstance, message: String) {
        if (SoulDungeonSettings.debug) {
            Bukkit.getConsoleSender().sendMessage(Message.prefixed("&7[Task:${instance.id}] $message"))
        }
    }
}
