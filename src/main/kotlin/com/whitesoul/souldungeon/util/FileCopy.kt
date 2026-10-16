package com.whitesoul.souldungeon.util

import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
import java.util.Locale

object FileCopy {

    private val ignoredNames = setOf("session.lock", "uid.dat")

    /**
     * 允许复制到副本模板的世界级目录。未列出的目录（`playerdata`、`stats`、`advancements` 等玩家数据）
     * 不会进入模板，因此不会随副本分发。
     */
    private val copiedWorldDirectories = setOf(
        "region",     // 地形与生物群系
        "entities",   // 实体：画、物品展示框、盔甲架、矿车、村民等地图自带内容
        "poi",        // 兴趣点：工作站、床、传送门、蜂巢
        "data",       // 世界数据：地图 ID 计数、随机序列、chunk ticket
        "datapacks",  // 世界级数据包
    )

    private val preservedRootFiles = setOf("level.dat")

    /** 无论位于哪一层都要跳过的名字。 */
    private val ignoredChunkTemplateNames = setOf("session.lock", "uid.dat", "playerdata", "stats", "advancements")

    private const val REGION_FOLDER = "region"
    private const val REGION_EXTENSION = ".mca"

    fun deleteDirectory(target: File) {
        if (!target.exists()) {
            return
        }
        Files.walkFileTree(target.toPath(), object : SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                Files.deleteIfExists(file)
                return FileVisitResult.CONTINUE
            }

            override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                if (exc != null) {
                    throw exc
                }
                Files.deleteIfExists(dir)
                return FileVisitResult.CONTINUE
            }
        })
    }

    fun copyDirectory(source: File, target: File) {
        copyDirectory(source, target) { relativeParts, _ ->
            relativeParts.none { it in ignoredNames }
        }
    }

    fun copyChunkWorldDirectory(source: File, target: File) {
        copyDirectory(source, target) { relativeParts, directory ->
            shouldCopyChunkTemplate(relativeParts, directory)
        }
    }

    fun collectChunkWorldTemplateStats(source: File): TemplateStats {
        return collectStats(source) { relativeParts, directory ->
            shouldCopyChunkTemplate(relativeParts, directory)
        }
    }

    private fun copyDirectory(source: File, target: File, shouldCopy: (List<String>, Boolean) -> Boolean) {
        require(source.exists() && source.isDirectory) { "源目录不存在或不是文件夹：${source.path}" }
        val sourcePath = source.toPath()
        val targetPath = target.toPath()
        Files.createDirectories(targetPath)

        Files.walkFileTree(sourcePath, object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                val relative = sourcePath.relativize(dir)
                val relativeParts = relative.toRelativeParts()
                if (!shouldCopy(relativeParts, true)) {
                    return FileVisitResult.SKIP_SUBTREE
                }
                Files.createDirectories(targetPath.resolve(relative))
                return FileVisitResult.CONTINUE
            }

            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                val relative = sourcePath.relativize(file)
                val relativeParts = relative.toRelativeParts()
                if (!shouldCopy(relativeParts, false)) {
                    return FileVisitResult.CONTINUE
                }
                val destination = targetPath.resolve(relative)
                destination.parent?.let { Files.createDirectories(it) }
                Files.copy(file, destination, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES)
                return FileVisitResult.CONTINUE
            }
        })
    }

    private fun collectStats(source: File, shouldCopy: (List<String>, Boolean) -> Boolean): TemplateStats {
        require(source.exists() && source.isDirectory) { "源目录不存在或不是文件夹：${source.path}" }
        val sourcePath = source.toPath()
        val stats = MutableTemplateStats()
        Files.walkFileTree(sourcePath, object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                val relativeParts = sourcePath.relativize(dir).toRelativeParts()
                return if (shouldCopy(relativeParts, true)) {
                    FileVisitResult.CONTINUE
                } else {
                    FileVisitResult.SKIP_SUBTREE
                }
            }

            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                val relative = sourcePath.relativize(file)
                val relativeParts = relative.toRelativeParts()
                if (!shouldCopy(relativeParts, false)) {
                    return FileVisitResult.CONTINUE
                }
                stats.fileCount++
                stats.bytes += attrs.size()
                if (relativeParts.firstOrNull() == REGION_FOLDER && file.fileName.toString().lowercase(Locale.ROOT).endsWith(REGION_EXTENSION)) {
                    stats.regionFiles++
                }
                return FileVisitResult.CONTINUE
            }
        })
        return TemplateStats(stats.fileCount, stats.bytes, stats.regionFiles)
    }

    private fun shouldCopyChunkTemplate(relativeParts: List<String>, directory: Boolean): Boolean {
        if (relativeParts.isEmpty()) {
            return true
        }
        if (relativeParts.any { it in ignoredChunkTemplateNames }) {
            return false
        }

        val first = relativeParts.first()
        if (relativeParts.size == 1) {
            return when {
                directory -> first in copiedWorldDirectories
                else -> first in preservedRootFiles
            }
        }

        return first in copiedWorldDirectories
    }

    private fun Path.toRelativeParts(): List<String> {
        return map { it.toString() }.filter { it.isNotEmpty() }
    }

    data class TemplateStats(
        val fileCount: Long = 0L,
        val bytes: Long = 0L,
        val regionFiles: Long = 0L,
    )

    private data class MutableTemplateStats(
        var fileCount: Long = 0L,
        var bytes: Long = 0L,
        var regionFiles: Long = 0L,
    )
}
