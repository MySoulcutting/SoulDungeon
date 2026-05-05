package com.whitesoul.souldungeon.util

import com.whitesoul.souldungeon.config.SoulDungeonSettings
import org.bukkit.ChatColor
import org.bukkit.command.CommandSender
import taboolib.common.platform.ProxyCommandSender

object Message {

    fun color(text: String): String {
        return ChatColor.translateAlternateColorCodes('&', text)
    }

    fun prefixed(text: String): String {
        return color(SoulDungeonSettings.prefix + text)
    }

    fun send(sender: ProxyCommandSender, text: String) {
        sender.sendMessage(prefixed(text))
    }

    fun send(sender: CommandSender, text: String) {
        sender.sendMessage(prefixed(text))
    }
}
