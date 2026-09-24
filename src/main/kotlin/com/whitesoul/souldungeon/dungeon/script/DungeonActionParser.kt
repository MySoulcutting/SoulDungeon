package com.whitesoul.souldungeon.dungeon.script

import java.util.Locale

data class DungeonParsedAction(
    val name: String,
    val params: Map<String, String>,
    val target: String?,
    val area: String? = null,
    val raw: String,
) {

    fun param(key: String): String? {
        return params[key.lowercase(Locale.ROOT)]
    }
}

object DungeonActionParser {

    private val actionPattern = Regex("^\\s*\\$([A-Za-z][A-Za-z0-9_-]*)\\s*\\{(.*)}\\s*(.*?)\\s*$")
    private val targetPattern = Regex("@([A-Za-z][A-Za-z0-9_-]*)")
    private val areaPattern = Regex("~\\[([^\\]]+)]")

    fun parse(raw: String): DungeonParsedAction {
        val match = actionPattern.matchEntire(raw)
            ?: error("动作格式无效：$raw")
        val name = match.groupValues[1].lowercase(Locale.ROOT)
        val params = parseParams(match.groupValues[2])
        val trailing = match.groupValues[3]
        val target = targetPattern.find(trailing)
            ?.groupValues?.get(1)
            ?.takeIf { it.isNotBlank() }
            ?.lowercase(Locale.ROOT)
        val area = areaPattern.find(trailing)
            ?.groupValues?.get(1)
            ?.takeIf { it.isNotBlank() }
        return DungeonParsedAction(name, params, target, area, raw)
    }

    fun parseList(rawList: List<String>): List<DungeonParsedAction> {
        return rawList.filter { it.isNotBlank() }.map { parse(it) }
    }

    private fun parseParams(raw: String): Map<String, String> {
        if (raw.isBlank()) {
            return emptyMap()
        }
        val params = linkedMapOf<String, String>()
        raw.split(';')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .forEach { entry ->
                val splitIndex = entry.indexOf('=')
                if (splitIndex <= 0) {
                    error("参数格式无效：$entry")
                }
                val key = entry.substring(0, splitIndex).trim().lowercase(Locale.ROOT)
                val value = entry.substring(splitIndex + 1).trim()
                if (key.isBlank()) {
                    error("参数名不能为空：$entry")
                }
                params[key] = value
            }
        return params
    }
}
