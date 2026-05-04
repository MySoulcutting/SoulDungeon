package com.whitesoul.souldungeon

import taboolib.common.platform.Plugin
import taboolib.common.platform.function.info

object SoulDungeon : Plugin() {

    override fun onEnable() {
        info("Successfully running ExamplePlugin!")
    }
}