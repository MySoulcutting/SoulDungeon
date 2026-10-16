package com.whitesoul.souldungeon.hook

import com.sk89q.worldedit.WorldEdit
import com.sk89q.worldedit.bukkit.BukkitAdapter
import com.sk89q.worldedit.extent.clipboard.Clipboard
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormats
import com.sk89q.worldedit.function.operation.Operations
import com.sk89q.worldedit.session.ClipboardHolder
import org.bukkit.Bukkit
import org.bukkit.World
import java.io.File

/**
 * WorldEdit 可选对接：读取 `.schem` 并粘贴到目标世界。
 *
 * 与 [MythicMobsHook] 相同的模式——编译期依赖其 API，运行时先检查插件是否启用，
 * 未安装时直接返回失败，不会触碰 WorldEdit 的类。
 *
 * FastAsyncWorldEdit 实现了同一套 `com.sk89q.worldedit` API，因此两者都支持。
 */
object WorldEditHook {

    fun isAvailable(): Boolean {
        val manager = Bukkit.getPluginManager()
        return manager.isPluginEnabled("WorldEdit") || manager.isPluginEnabled("FastAsyncWorldEdit")
    }

    /**
     * 读取 `.schem` 文件得到剪贴板。
     *
     * 返回的剪贴板只能在主线程使用（它绑定 WorldEdit 的运行时上下文）。
     */
    fun readSchematic(file: File): Result<Clipboard> {
        if (!isAvailable()) {
            return Result.failure(IllegalStateException(UNAVAILABLE))
        }
        return runCatching {
            val format = ClipboardFormats.findByFile(file)
                ?: error("无法识别的地图格式：${file.name}（只支持 WorldEdit 的 .schem）")
            format.getReader(file.inputStream()).use { reader -> reader.read() }
        }
    }

    /**
     * 把剪贴板贴回它在保存时的原始坐标（等价于 WorldEdit 的 `//paste -o`）。
     *
     * WorldEdit 的目标坐标公式是「源坐标 - 剪贴板 origin + 目标点」，所以只有把目标点设为
     * `clipboard.origin`，方块才会落在原位置。传 region 的最小角会整体错位。
     *
     * 保留空气方块与实体——地图自带的画、展示框、盔甲架会一并还原。
     */
    fun pasteAtOrigin(world: World, clipboard: Clipboard): Result<Unit> {
        if (!isAvailable()) {
            return Result.failure(IllegalStateException(UNAVAILABLE))
        }
        return runCatching {
            WorldEdit.getInstance().newEditSession(BukkitAdapter.adapt(world)).use { session ->
                val operation = ClipboardHolder(clipboard)
                    .createPaste(session)
                    .to(clipboard.origin)
                    .ignoreAirBlocks(false)
                    .copyEntities(true)
                    .copyBiomes(true)
                    .build()
                Operations.complete(operation)
            }
        }
    }

    private const val UNAVAILABLE = "未安装或未启用 WorldEdit / FastAsyncWorldEdit。"
}
