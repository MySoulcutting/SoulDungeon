package com.whitesoul.souldungeon.dungeon.service

import com.whitesoul.souldungeon.config.SoulDungeonSettings
import com.whitesoul.souldungeon.dungeon.event.DungeonStageChangeEvent
import com.whitesoul.souldungeon.dungeon.model.DungeonEndReason
import com.whitesoul.souldungeon.dungeon.model.DungeonInstance
import com.whitesoul.souldungeon.dungeon.model.DungeonOperationResult
import com.whitesoul.souldungeon.dungeon.model.DungeonState
import com.whitesoul.souldungeon.dungeon.model.stage.DungeonStageDefinition
import com.whitesoul.souldungeon.dungeon.script.DungeonConditionService
import com.whitesoul.souldungeon.dungeon.script.DungeonScriptService
import com.whitesoul.souldungeon.util.Message
import org.bukkit.Bukkit
import taboolib.common.platform.service.PlatformExecutor

/**
 * 阶段系统服务：副本唯一的流程调度器。
 *
 * 进入阶段时执行 start 脚本并按 spawn 刷怪，此后每秒轮询一次阶段条件
 * （条件引擎支持 kill/kill-any/data/area/taskcontain 等），全部成立则执行
 * end-script 并按 next 跳转。next 可写阶段 ID，或 complete / fail。
 *
 * 轮询会带来最多 1 秒的推进延迟，换来的是单一调度器与统一的条件语义。
 */
object DungeonStageService {

    private const val CHECK_PERIOD_TICKS = 20L

    private val watchers = linkedMapOf<String, PlatformExecutor.PlatformTask>()

    fun startStages(instance: DungeonInstance) {
        val first = instance.definition.stages.keys.firstOrNull() ?: return
        watchers[instance.id] = taboolib.common.platform.function.submit(period = CHECK_PERIOD_TICKS) {
            val current = DungeonRuntime.getInstance(instance.id)
            if (current == null || current.state != DungeonState.RUNNING) {
                watchers.remove(instance.id)?.cancel()
                return@submit
            }
            checkCurrentStage(current)
        }
        enterStage(instance, first)
    }

    fun currentStage(instance: DungeonInstance): DungeonStageDefinition? {
        val id = instance.currentStage ?: return null
        return instance.definition.stages[id]
            ?: instance.definition.stages.entries.firstOrNull { it.key.equals(id, ignoreCase = true) }?.value
    }

    fun enterStage(instance: DungeonInstance, stageId: String): DungeonOperationResult {
        val entry = instance.definition.stages.entries.firstOrNull { it.key.equals(stageId, ignoreCase = true) }
            ?: return DungeonOperationResult.failure("找不到阶段：$stageId")
        val fromStage = instance.currentStage
        val canonicalId = entry.key
        val stage = entry.value
        instance.currentStage = canonicalId
        Bukkit.getPluginManager().callEvent(DungeonStageChangeEvent(instance, fromStage, canonicalId))
        debug(instance, "进入阶段：$canonicalId")
        DungeonScriptService.execute(instance, stage.startScript)
        if (instance.state != DungeonState.RUNNING) {
            return DungeonOperationResult.success("阶段 $canonicalId 的启动脚本已结束副本。", instance)
        }
        val spawnResult = DungeonMonsterService.spawnForStage(instance, stage)
        if (!spawnResult.success) {
            debug(instance, "阶段 $canonicalId 刷怪失败：${spawnResult.message}")
            DungeonScriptService.sendToPlayers(instance, "&c阶段 $canonicalId 刷怪失败：${spawnResult.message}")
        }
        return DungeonOperationResult.success("已进入阶段 $canonicalId。", instance)
    }

    fun checkCurrentStage(instance: DungeonInstance) {
        val stage = currentStage(instance) ?: return
        if (stage.conditions.isEmpty()) {
            advance(instance, stage)
            return
        }
        val passed = stage.conditions.all { condition ->
            DungeonConditionService.evaluate(instance, condition, null)
        }
        if (passed) {
            advance(instance, stage)
        }
    }

    fun cleanup(instance: DungeonInstance) {
        watchers.remove(instance.id)?.cancel()
        instance.currentStage = null
    }

    private fun advance(instance: DungeonInstance, stage: DungeonStageDefinition) {
        debug(instance, "阶段 ${stage.id} 条件完成。")
        DungeonScriptService.execute(instance, stage.endScript)
        if (instance.state != DungeonState.RUNNING) {
            return
        }
        val next = stage.next
        when {
            next.isNullOrBlank() || next.equals("complete", ignoreCase = true) ->
                DungeonRuntime.end(instance, DungeonEndReason.COMPLETE)
            next.equals("fail", ignoreCase = true) || next.equals("failure", ignoreCase = true) ->
                DungeonRuntime.end(instance, DungeonEndReason.FAILURE)
            else -> {
                val result = enterStage(instance, next)
                if (!result.success) {
                    DungeonScriptService.sendToPlayers(instance, "&c阶段流程配置错误：${result.message}")
                    DungeonRuntime.end(instance, DungeonEndReason.FAILURE)
                }
            }
        }
    }

    private fun debug(instance: DungeonInstance, message: String) {
        if (SoulDungeonSettings.debug) {
            Bukkit.getConsoleSender().sendMessage(Message.prefixed("&7[Stage:${instance.id}] $message"))
        }
    }
}
