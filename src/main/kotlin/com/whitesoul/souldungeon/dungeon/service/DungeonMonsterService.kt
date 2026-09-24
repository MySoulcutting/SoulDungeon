package com.whitesoul.souldungeon.dungeon.service

import com.whitesoul.souldungeon.config.SoulDungeonSettings
import com.whitesoul.souldungeon.dungeon.model.DungeonInstance
import com.whitesoul.souldungeon.dungeon.model.DungeonOperationResult
import com.whitesoul.souldungeon.dungeon.model.DungeonState
import com.whitesoul.souldungeon.dungeon.model.monster.DungeonMonsterSpawnRule
import com.whitesoul.souldungeon.dungeon.model.monster.DungeonMonsterType
import com.whitesoul.souldungeon.dungeon.model.monster.DungeonTrackedMob
import com.whitesoul.souldungeon.dungeon.model.stage.DungeonStageDefinition
import com.whitesoul.souldungeon.dungeon.script.DungeonScriptService
import com.whitesoul.souldungeon.hook.MythicMobsHook
import com.whitesoul.souldungeon.util.Message
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.entity.Entity
import org.bukkit.entity.EntityType
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import java.util.Locale
import java.util.UUID
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * 阶段刷怪与怪物追踪服务。
 *
 * 刷怪不再有独立的"怪物组"概念：阶段进入时按自己的 spawn 列表生成怪物，
 * 生成的怪物记录 ownerStageId，击杀数写入 instance.stageKillCounts，
 * 由 DungeonStageService 的条件轮询判定阶段能否推进。
 */
object DungeonMonsterService {

    /** 按阶段的 spawn 列表生成怪物，并重置该阶段的击杀计数。 */
    fun spawnForStage(instance: DungeonInstance, stage: DungeonStageDefinition): DungeonOperationResult {
        if (instance.state != DungeonState.RUNNING) {
            return DungeonOperationResult.failure("副本实例 ${instance.id} 当前不可刷怪。")
        }
        if (stage.spawnRules.isEmpty()) {
            return DungeonOperationResult.success("阶段 ${stage.id} 没有刷怪点。", instance)
        }
        instance.stageKillCounts[stage.id] = linkedMapOf()

        val errors = arrayListOf<String>()
        var spawned = 0
        stage.spawnRules.forEach { rule ->
            repeat(rule.amount) {
                spawnMob(instance, stage.id, rule)
                    .onSuccess { spawned++ }
                    .onFailure { throwable -> errors += throwable.message ?: throwable.javaClass.simpleName }
            }
        }
        if (spawned == 0) {
            return DungeonOperationResult.failure(errors.firstOrNull() ?: "阶段 ${stage.id} 没有成功生成任何怪物。")
        }
        if (errors.isNotEmpty()) {
            DungeonScriptService.sendToPlayers(instance, "&e阶段 ${stage.id} 有 ${errors.size} 个怪物生成失败。")
            errors.take(3).forEach { debug(instance, "阶段 ${stage.id} 生成失败：$it") }
        }
        debug(instance, "阶段 ${stage.id} 已生成 $spawned 个怪物。")
        return DungeonOperationResult.success("阶段 ${stage.id} 已生成 $spawned 个怪物。", instance)
    }

    /** 移除指定阶段生成的存活怪物。击杀计数保留，供条件判定与占位符继续读取。 */
    fun clearStageMobs(instance: DungeonInstance, stageId: String): Int {
        return removeMobs(instance) { it.ownerStageId.equals(stageId, ignoreCase = true) }
    }

    /** 移除本实例追踪的全部怪物。 */
    fun clearAllMobs(instance: DungeonInstance): Int {
        return removeMobs(instance) { true }
    }

    fun handleMobDeath(entityId: UUID, killer: Player? = null): Boolean {
        val instance = DungeonRuntime.findInstanceTracking(entityId)
            ?: return false
        val trackedMob = instance.trackedMobs.remove(entityId) ?: return false

        // 副本级击杀统计（<mob:...> 占位符与 $condition kill 的 dungeon 作用域使用）
        val normalized = trackedMob.normalizedMobName
        instance.killTotals[normalized] = (instance.killTotals[normalized] ?: 0) + 1

        // KILL / ENTITY_DEATH 交互
        val entity = Bukkit.getEntity(entityId)
        if (entity != null) {
            DungeonInteractService.handleKill(instance, entity, killer, trackedMob.mobName)
        }

        // 阶段级击杀统计，供 $condition kill 的 stage 作用域（默认）使用
        val stageKills = instance.stageKillCounts.getOrPut(trackedMob.ownerStageId) { linkedMapOf() }
        val newCount = (stageKills[normalized] ?: 0) + 1
        stageKills[normalized] = newCount
        debug(instance, "怪物死亡：${trackedMob.mobName}（阶段 ${trackedMob.ownerStageId} 第 $newCount 只）")
        return true
    }

    fun cleanup(instance: DungeonInstance) {
        instance.scheduledScriptTasks.toList().forEach { task -> task.cancel() }
        instance.scheduledScriptTasks.clear()

        val trackedIds = instance.trackedMobs.keys.toList()
        if (SoulDungeonSettings.monsterRemoveOnCleanup) {
            trackedIds.forEach { entityId ->
                val entity = Bukkit.getEntity(entityId)
                if (entity != null && !entity.isDead) {
                    entity.remove()
                }
            }
        }
        val removed = instance.trackedMobs.size
        instance.trackedMobs.clear()
        instance.stageKillCounts.clear()
        if (removed > 0) {
            debug(instance, "副本清理时移除 $removed 个追踪怪物。")
        }
    }

    fun statusLines(instance: DungeonInstance): List<String> {
        val lines = arrayListOf<String>()
        val stageId = instance.currentStage
        lines += "&7当前阶段：&f${stageId ?: "无"}"
        lines += "&7追踪怪物：&f${instance.trackedMobs.size}"
        val stage = stageId?.let { id -> instance.definition.stages[id] }
        if (stage == null || stage.conditions.isEmpty()) {
            lines += "&7阶段条件：&f无"
        } else {
            lines += "&7阶段条件："
            stage.conditions.forEach { condition -> lines += "&f- ${condition.raw}" }
        }
        return lines
    }

    private fun spawnMob(instance: DungeonInstance, stageId: String, rule: DungeonMonsterSpawnRule): Result<Entity> {
        return runCatching {
            val point = rule.point
            val worldName = instance.worldName ?: instance.definition.mapWorld
            val world = Bukkit.getWorld(worldName)
                ?: error("刷怪点 ${point.id} 的世界 $worldName 未加载。")
            val baseLocation = Location(world, point.x, point.y, point.z)
            val location = randomize(baseLocation, if (rule.radius > 0.0) rule.radius else point.randomRadius)
            val entity = when (rule.type) {
                DungeonMonsterType.VANILLA -> spawnVanilla(rule, location)
                DungeonMonsterType.MYTHIC -> spawnMythic(rule, location)
            }
            if (entity !is LivingEntity) {
                entity.remove()
                error("怪物 ${rule.mobName} 不是 LivingEntity，无法追踪击杀。")
            }
            instance.trackedMobs[entity.uniqueId] = DungeonTrackedMob(
                entityId = entity.uniqueId,
                mobName = rule.mobName,
                type = rule.type,
                ownerStageId = stageId,
            )
            entity
        }
    }

    private fun spawnVanilla(rule: DungeonMonsterSpawnRule, location: Location): Entity {
        val type = runCatching { EntityType.valueOf(rule.mobName.uppercase(Locale.ROOT)) }
            .getOrElse { error("未知原版实体类型：${rule.mobName}") }
        val world = location.world ?: error("刷怪位置所在世界未加载。")
        return world.spawnEntity(location, type)
    }

    private fun spawnMythic(rule: DungeonMonsterSpawnRule, location: Location): Entity {
        if (!SoulDungeonSettings.mythicMobsHookEnabled) {
            error("MythicMobs hook 已在 config.yml 中关闭。")
        }
        return MythicMobsHook.spawn(rule.mobName, location, rule.level).getOrThrow()
    }

    private fun randomize(location: Location, radius: Double): Location {
        if (radius <= 0.0) {
            return location
        }
        val angle = Random.nextDouble(0.0, PI * 2.0)
        val distance = sqrt(Random.nextDouble()) * radius
        return location.clone().add(cos(angle) * distance, 0.0, sin(angle) * distance)
    }

    private fun removeMobs(instance: DungeonInstance, predicate: (DungeonTrackedMob) -> Boolean): Int {
        val entityIds = instance.trackedMobs.values.filter(predicate).map { it.entityId }
        entityIds.forEach { entityId ->
            val entity = Bukkit.getEntity(entityId)
            if (entity != null && !entity.isDead) {
                entity.remove()
            }
            instance.trackedMobs -= entityId
        }
        return entityIds.size
    }

    private fun debug(instance: DungeonInstance, message: String) {
        if (SoulDungeonSettings.debug) {
            Bukkit.getConsoleSender().sendMessage(Message.prefixed("&7[Monster:${instance.id}] $message"))
        }
    }
}
