package com.whitesoul.souldungeon.dungeon.event

import com.whitesoul.souldungeon.dungeon.model.DungeonEndReason
import com.whitesoul.souldungeon.dungeon.model.DungeonInstance
import org.bukkit.entity.Player
import org.bukkit.event.Cancellable
import org.bukkit.event.Event
import org.bukkit.event.HandlerList

/**
 * 开发者事件 API。
 * 所有事件实现 [DungeonInstanceHolder]，便于统一获取实例。
 */
interface DungeonInstanceHolder {
    val instance: DungeonInstance
}

/** 副本开始（实例创建、玩家即将进入）。可取消。 */
class DungeonStartEvent(override val instance: DungeonInstance) : Event(), Cancellable, DungeonInstanceHolder {

    private var cancelled = false

    override fun getHandlers(): HandlerList {
        return handlerList
    }

    override fun isCancelled(): Boolean {
        return cancelled
    }

    override fun setCancelled(value: Boolean) {
        cancelled = value
    }

    companion object {

        @JvmStatic
        val handlerList = HandlerList()
    }
}

/** 副本结束（含原因）。不可取消。 */
class DungeonEndEvent(
    override val instance: DungeonInstance,
    val reason: DungeonEndReason,
) : Event(), DungeonInstanceHolder {

    override fun getHandlers(): HandlerList {
        return handlerList
    }

    companion object {

        @JvmStatic
        val handlerList = HandlerList()
    }
}

/** 副本通关（在 DungeonEndEvent 之后触发）。 */
class DungeonCompleteEvent(override val instance: DungeonInstance) : Event(), DungeonInstanceHolder {

    override fun getHandlers(): HandlerList {
        return handlerList
    }

    companion object {

        @JvmStatic
        val handlerList = HandlerList()
    }
}

/** 副本失败（在 DungeonEndEvent 之后触发）。 */
class DungeonFailEvent(override val instance: DungeonInstance) : Event(), DungeonInstanceHolder {

    override fun getHandlers(): HandlerList {
        return handlerList
    }

    companion object {

        @JvmStatic
        val handlerList = HandlerList()
    }
}

/** 玩家进入副本。可取消。 */
class DungeonPlayerJoinEvent(
    override val instance: DungeonInstance,
    val player: Player,
) : Event(), Cancellable, DungeonInstanceHolder {

    private var cancelled = false

    override fun getHandlers(): HandlerList {
        return handlerList
    }

    override fun isCancelled(): Boolean {
        return cancelled
    }

    override fun setCancelled(value: Boolean) {
        cancelled = value
    }

    companion object {

        @JvmStatic
        val handlerList = HandlerList()
    }
}

/** 玩家离开副本。 */
class DungeonPlayerLeaveEvent(
    override val instance: DungeonInstance,
    val player: Player,
) : Event(), DungeonInstanceHolder {

    override fun getHandlers(): HandlerList {
        return handlerList
    }

    companion object {

        @JvmStatic
        val handlerList = HandlerList()
    }
}

/** 交互触发。可取消（取消后交互脚本不会执行）。 */
class DungeonInteractTriggerEvent(
    override val instance: DungeonInstance,
    val interactName: String,
    val player: Player?,
) : Event(), Cancellable, DungeonInstanceHolder {

    private var cancelled = false

    override fun getHandlers(): HandlerList {
        return handlerList
    }

    override fun isCancelled(): Boolean {
        return cancelled
    }

    override fun setCancelled(value: Boolean) {
        cancelled = value
    }

    companion object {

        @JvmStatic
        val handlerList = HandlerList()
    }
}

/** 阶段变化。 */
class DungeonStageChangeEvent(
    override val instance: DungeonInstance,
    val fromStage: String?,
    val toStage: String,
) : Event(), DungeonInstanceHolder {

    override fun getHandlers(): HandlerList {
        return handlerList
    }

    companion object {

        @JvmStatic
        val handlerList = HandlerList()
    }
}

/** 奖励发放。可修改奖励组 ID。 */
class DungeonRewardEvent(
    override val instance: DungeonInstance,
    var groupId: String,
    val player: Player?,
) : Event(), Cancellable, DungeonInstanceHolder {

    private var cancelled = false

    override fun getHandlers(): HandlerList {
        return handlerList
    }

    override fun isCancelled(): Boolean {
        return cancelled
    }

    override fun setCancelled(value: Boolean) {
        cancelled = value
    }

    companion object {

        @JvmStatic
        val handlerList = HandlerList()
    }
}
