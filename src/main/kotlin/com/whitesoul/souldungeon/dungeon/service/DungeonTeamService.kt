package com.whitesoul.souldungeon.dungeon.service

import com.whitesoul.souldungeon.config.SoulDungeonSettings
import com.whitesoul.souldungeon.util.Message
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import java.util.UUID

/**
 * 轻量队伍系统（组队命令对齐 DungeonPlus）。
 */
object DungeonTeamService {

    private val teams = linkedMapOf<UUID, DungeonTeam>()
    private val memberIndex = hashMapOf<UUID, UUID>()
    private val invites = linkedMapOf<UUID, MutableList<TeamInvite>>()

    val teamCount: Int
        get() = teams.size

    fun teamOf(player: Player): DungeonTeam? {
        return teamOf(player.uniqueId)
    }

    fun teamOf(uuid: UUID): DungeonTeam? {
        return memberIndex[uuid]?.let { teams[it] }
    }

    fun create(player: Player): Result<Unit> {
        if (DungeonRuntime.isBusy(player.uniqueId)) {
            return Result.failure(IllegalStateException("副本准备或运行期间不能创建队伍。"))
        }
        if (teamOf(player) != null) {
            return Result.failure(IllegalStateException("你已经在一支队伍中。"))
        }
        val team = DungeonTeam(leader = player.uniqueId)
        teams[team.id] = team
        memberIndex[player.uniqueId] = team.id
        return Result.success(Unit)
    }

    fun disband(player: Player): Result<Unit> {
        val team = teamOf(player) ?: return Result.failure(IllegalStateException("你当前没有队伍。"))
        if (team.leader != player.uniqueId) {
            return Result.failure(IllegalStateException("只有队长可以解散队伍。"))
        }
        ensureMutable(team)?.let { return Result.failure(it) }
        notify(team, "&e队伍已被队长 ${player.name} 解散。", player.uniqueId)
        team.members.forEach { memberIndex -= it }
        teams -= team.id
        invites.values.forEach { pending -> pending.removeAll { it.teamId == team.id } }
        invites.entries.removeAll { it.value.isEmpty() }
        return Result.success(Unit)
    }

    fun quit(player: Player): Result<Unit> {
        val team = teamOf(player) ?: return Result.failure(IllegalStateException("你当前没有队伍。"))
        if (team.leader == player.uniqueId) {
            return disband(player)
        }
        ensureMutable(team)?.let { return Result.failure(it) }
        team.members -= player.uniqueId
        memberIndex -= player.uniqueId
        notify(team, "&e${player.name} 已退出队伍。")
        return Result.success(Unit)
    }

    fun invite(sender: Player, targetName: String): Result<Unit> {
        val team = teamOf(sender) ?: return Result.failure(IllegalStateException("你当前没有队伍。"))
        if (team.leader != sender.uniqueId) {
            return Result.failure(IllegalStateException("只有队长可以邀请玩家。"))
        }
        ensureMutable(team)?.let { return Result.failure(it) }
        val target = Bukkit.getPlayerExact(targetName)
            ?: return Result.failure(IllegalStateException("玩家 $targetName 不在线。"))
        if (teamOf(target) != null) {
            return Result.failure(IllegalStateException("玩家 ${target.name} 已经在队伍中。"))
        }
        if (DungeonRuntime.isBusy(target.uniqueId)) {
            return Result.failure(IllegalStateException("玩家 ${target.name} 正在准备或进行副本。"))
        }
        if (team.members.size >= SoulDungeonSettings.teamMaxSize) {
            return Result.failure(IllegalStateException("队伍人数已达上限（${SoulDungeonSettings.teamMaxSize}）。"))
        }
        val existing = invites[target.uniqueId].orEmpty()
        if (existing.any { it.teamId == team.id && !it.isExpired() }) {
            return Result.failure(IllegalStateException("已经邀请过玩家 ${target.name}，请等待对方处理。"))
        }
        invites.getOrPut(target.uniqueId) { arrayListOf() } += TeamInvite(
            teamId = team.id,
            inviterId = sender.uniqueId,
            expireAt = System.currentTimeMillis() + INVITE_TIMEOUT_MILLIS,
        )
        Message.send(target, "&e${sender.name} 邀请你加入队伍，60 秒内使用 &f/sd team accept ${sender.name} &e接受，或用 &f/sd team deny ${sender.name} &e拒绝。")
        return Result.success(Unit)
    }

    fun accept(player: Player, inviterName: String?): Result<DungeonTeam> {
        if (teamOf(player) != null) {
            return Result.failure(IllegalStateException("你已经在一支队伍中。"))
        }
        if (DungeonRuntime.isBusy(player.uniqueId)) {
            return Result.failure(IllegalStateException("副本准备或运行期间不能加入队伍。"))
        }
        pruneExpired(player.uniqueId)
        val pending = invites[player.uniqueId].orEmpty().filter { !it.isExpired() }
        if (pending.isEmpty()) {
            return Result.failure(IllegalStateException("你没有待处理的队伍邀请。"))
        }
        val invite = if (inviterName.isNullOrBlank()) {
            pending.last()
        } else {
            val inviterId = Bukkit.getPlayerExact(inviterName)?.uniqueId
                ?: pending.firstOrNull { inviteItem ->
                    Bukkit.getOfflinePlayer(inviteItem.inviterId).name.equals(inviterName, ignoreCase = true)
                }?.inviterId
                ?: return Result.failure(IllegalStateException("找不到来自 $inviterName 的邀请。"))
            pending.firstOrNull { it.inviterId == inviterId }
                ?: return Result.failure(IllegalStateException("找不到来自 $inviterName 的邀请。"))
        }
        val team = teams[invite.teamId]
            ?: return Result.failure(IllegalStateException("该队伍已解散。"))
        ensureMutable(team)?.let { return Result.failure(it) }
        if (team.members.size >= SoulDungeonSettings.teamMaxSize) {
            return Result.failure(IllegalStateException("队伍人数已满。"))
        }
        team.members += player.uniqueId
        memberIndex[player.uniqueId] = team.id
        invites -= player.uniqueId
        notify(team, "&a${player.name} 已加入队伍。")
        return Result.success(team)
    }

    fun deny(player: Player, inviterName: String?): Result<Unit> {
        pruneExpired(player.uniqueId)
        val pending = invites[player.uniqueId].orEmpty().filter { !it.isExpired() }
        if (pending.isEmpty()) {
            return Result.failure(IllegalStateException("你没有待处理的队伍邀请。"))
        }
        val invite = if (inviterName.isNullOrBlank()) {
            pending.last()
        } else {
            val inviterId = Bukkit.getPlayerExact(inviterName)?.uniqueId
                ?: pending.firstOrNull { inviteItem -> Bukkit.getOfflinePlayer(inviteItem.inviterId).name.equals(inviterName, ignoreCase = true) }?.inviterId
                ?: return Result.failure(IllegalStateException("找不到来自 $inviterName 的邀请。"))
            pending.firstOrNull { it.inviterId == inviterId }
                ?: return Result.failure(IllegalStateException("找不到来自 $inviterName 的邀请。"))
        }
        invites[player.uniqueId]?.removeAll { it.teamId == invite.teamId }
        if (invites[player.uniqueId]?.isEmpty() == true) {
            invites -= player.uniqueId
        }
        Bukkit.getPlayer(invite.inviterId)?.let { inviter ->
            Message.send(inviter, "&e${player.name} 拒绝了你的队伍邀请。")
        }
        return Result.success(Unit)
    }

    fun kick(sender: Player, targetName: String): Result<Unit> {
        val team = teamOf(sender) ?: return Result.failure(IllegalStateException("你当前没有队伍。"))
        if (team.leader != sender.uniqueId) {
            return Result.failure(IllegalStateException("只有队长可以踢出队员。"))
        }
        ensureMutable(team)?.let { return Result.failure(it) }
        val target = team.members.firstNotNullOfOrNull { uuid ->
            val offline = Bukkit.getOfflinePlayer(uuid)
            if (offline.name.equals(targetName, ignoreCase = true)) uuid else null
        } ?: return Result.failure(IllegalStateException("队伍中没有玩家 $targetName。"))
        if (target == team.leader) {
            return Result.failure(IllegalStateException("不能踢出队长。"))
        }
        team.members -= target
        memberIndex -= target
        Bukkit.getPlayer(target)?.let { Message.send(it, "&c你已被 ${sender.name} 移出队伍。") }
        notify(team, "&e${Bukkit.getOfflinePlayer(target).name ?: target.toString().take(8)} 已被移出队伍。")
        return Result.success(Unit)
    }

    fun transfer(sender: Player, targetName: String): Result<Unit> {
        val team = teamOf(sender) ?: return Result.failure(IllegalStateException("你当前没有队伍。"))
        if (team.leader != sender.uniqueId) {
            return Result.failure(IllegalStateException("只有队长可以转让队伍。"))
        }
        ensureMutable(team)?.let { return Result.failure(it) }
        val target = team.members.firstNotNullOfOrNull { uuid ->
            val offline = Bukkit.getOfflinePlayer(uuid)
            if (offline.name.equals(targetName, ignoreCase = true)) uuid else null
        } ?: return Result.failure(IllegalStateException("队伍中没有玩家 $targetName。"))
        if (target == team.leader) {
            return Result.failure(IllegalStateException("你已经是队长。"))
        }
        val current = teams[team.id] ?: return Result.failure(IllegalStateException("队伍已解散。"))
        current.leader = target
        notify(team, "&e队长已转让给 ${Bukkit.getOfflinePlayer(target).name ?: target.toString().take(8)}。")
        return Result.success(Unit)
    }

    /**
     * 队伍在线成员列表（含队长），无队伍时返回空。
     */
    fun onlineMembers(player: Player): List<Player> {
        val team = teamOf(player) ?: return emptyList()
        return team.members.mapNotNull { Bukkit.getPlayer(it) }
    }

    /**
     * 玩家退出服务器时清理队伍关系。
     */
    fun handleQuit(player: Player) {
        invites -= player.uniqueId
        val team = teamOf(player) ?: return
        if (team.leader == player.uniqueId && team.members.size <= 1) {
            team.members.forEach { memberIndex -= it }
            teams -= team.id
            return
        }
        if (team.leader == player.uniqueId) {
            // 队长退出：转让给最早加入的在线成员
            val next = team.members.firstOrNull { it != player.uniqueId && Bukkit.getPlayer(it) != null }
            if (next != null) {
                teams[team.id]?.leader = next
            } else {
                team.members.forEach { memberIndex -= it }
                teams -= team.id
                return
            }
        }
        team.members -= player.uniqueId
        memberIndex -= player.uniqueId
    }

    private fun pruneExpired(uuid: UUID) {
        invites[uuid]?.removeAll { it.isExpired() }
        if (invites[uuid]?.isEmpty() == true) {
            invites -= uuid
        }
    }

    private fun ensureMutable(team: DungeonTeam): IllegalStateException? {
        return if (team.members.any { DungeonRuntime.isBusy(it) }) {
            IllegalStateException("队伍成员正在准备或进行副本，当前不能变更队伍。")
        } else {
            null
        }
    }

    private fun notify(team: DungeonTeam, message: String, except: UUID? = null) {
        team.members.filterNot { it == except }.forEach { uuid ->
            Bukkit.getPlayer(uuid)?.let { Message.send(it, message) }
        }
    }

    private const val INVITE_TIMEOUT_MILLIS = 60_000L

    data class TeamInvite(
        val teamId: UUID,
        val inviterId: UUID,
        val expireAt: Long,
    ) {

        fun isExpired(): Boolean {
            return System.currentTimeMillis() > expireAt
        }
    }
}

data class DungeonTeam(
    val id: UUID = UUID.randomUUID(),
    var leader: UUID,
    val members: MutableSet<UUID> = linkedSetOf(),
) {

    init {
        members += leader
    }
}
