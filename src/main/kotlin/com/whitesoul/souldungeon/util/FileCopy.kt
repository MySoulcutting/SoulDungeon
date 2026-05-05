package com.whitesoul.souldungeon.util

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

object FileCopy {

    private val ignoredNames = setOf("session.lock", "uid.dat")
    private val ignoredChunkTemplateNames = setOf("session.lock", "uid.dat", "playerdata", "stats", "advancements", "entities", "poi")
    private val preservedRootFiles = setOf("level.dat")
    private const val CHUNK_FOLDER = "region"

    fun deleteDirectory(target: File) {
        if (!target.exists()) {
            return
        }
        target.walkBottomUp().forEach { file ->
            file.delete()
        }
    }

    fun copyDirectory(source: File, target: File) {
        copyDirectory(source, target) { relativeParts, _ ->
            relativeParts.none { it in ignoredNames }
        }
    }

    fun copyChunkWorldDirectory(source: File, target: File) {
        copyDirectory(source, target) { relativeParts, current ->
            shouldCopyChunkTemplate(relativeParts, current.isDirectory)
        }
    }

    private fun copyDirectory(source: File, target: File, shouldCopy: (List<String>, File) -> Boolean) {
        require(source.exists() && source.isDirectory) { "源目录不存在或不是文件夹：${source.path}" }
        if (!target.exists()) {
            target.mkdirs()
        }
        source.walkTopDown().forEach { current ->
            val relative = source.toPath().relativize(current.toPath())
            val relativeParts = relative.map { it.toString() }.filter { it.isNotEmpty() }
            if (!shouldCopy(relativeParts, current)) {
                return@forEach
            }
            val destination = target.toPath().resolve(relative)
            if (current.isDirectory) {
                Files.createDirectories(destination)
            } else {
                destination.parent?.let { Files.createDirectories(it) }
                Files.copy(current.toPath(), destination, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES)
            }
        }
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
                directory -> first == CHUNK_FOLDER
                else -> first in preservedRootFiles
            }
        }

        return first == CHUNK_FOLDER
    }
}
