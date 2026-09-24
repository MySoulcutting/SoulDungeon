package com.whitesoul.souldungeon.hook

import org.bukkit.Bukkit
import org.bukkit.entity.Player

/**
 * Vault 经济反射对接（避免编译期依赖，未安装时返回失败）。
 */
object VaultEconomyHook {

    private var cached: Any? = null
    private var cachedChecked = false

    fun isAvailable(): Boolean {
        return economy() != null
    }

    fun deposit(player: Player, amount: Double): Boolean {
        val economy = economy() ?: return false
        if (amount < 0) {
            return false
        }
        return runCatching {
            val method = economy.javaClass.getMethod("depositPlayer", org.bukkit.OfflinePlayer::class.java, Double::class.javaPrimitiveType)
            val result = method.invoke(economy, player, amount)
            result.javaClass.getMethod("transactionSuccess").invoke(result) as? Boolean ?: true
        }.getOrDefault(false)
    }

    fun balance(player: Player): Double? {
        val economy = economy() ?: return null
        return runCatching {
            val method = economy.javaClass.getMethod("getBalance", org.bukkit.OfflinePlayer::class.java)
            method.invoke(economy, player) as? Double
        }.getOrNull()
    }

    @Synchronized
    private fun economy(): Any? {
        if (cachedChecked) {
            return cached
        }
        cachedChecked = true
        if (Bukkit.getPluginManager().getPlugin("Vault") == null) {
            return null
        }
        cached = runCatching {
            val economyClass = Class.forName("net.milkbowl.vault.economy.Economy")
            val registration = Bukkit.getServicesManager().getRegistration(economyClass)
            registration?.getProvider()
        }.getOrNull()
        return cached
    }
}
