import io.izzel.taboolib.gradle.*
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import org.gradle.jvm.tasks.Jar
import java.nio.file.FileSystems
import java.nio.file.Files

plugins {
    java
    id("io.izzel.taboolib") version "2.0.37"
    id("org.jetbrains.kotlin.jvm") version "1.9.22"
}

taboolib {
    env {
        // 安装模块
        install(Basic, Bukkit, BukkitHook, BukkitUI, BukkitUtil, CommandHelper)
    }
    version { taboolib = "6.3.0-932e79c" }
    description {
        bukkitApi("1.21")
        dependencies {
            name("MythicMobs").optional(true)
            name("Vault").optional(true)
            name("WorldEdit").optional(true)
        }
    }
}

repositories {
    mavenCentral()
    // WorldEdit API，用于可选的 .schem 导入
    maven("https://maven.enginehub.org/repo/")
}

dependencies {
    compileOnly("ink.ptms.core:v12107:12107:universal")
    compileOnly("ink.ptms.core:v12107:12107:mapped")
    compileOnly(kotlin("stdlib"))
    compileOnly(fileTree("libs"))
    // 仅编译期依赖，运行时由服务端已安装的 WorldEdit / FastAsyncWorldEdit 提供。
    // 排除它自带的 Bukkit/Spigot 坐标，避免与服务端 API 重复。
    compileOnly("com.sk89q.worldedit:worldedit-bukkit:7.3.0") {
        exclude(group = "org.bukkit")
        exclude(group = "org.spigotmc")
    }
}

tasks.withType<JavaCompile> {
    options.encoding = "UTF-8"
}

tasks.withType<KotlinCompile> {
    kotlinOptions {
        jvmTarget = "21"
        freeCompilerArgs = listOf("-Xjvm-default=all")
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

// TabooLib 2.0.37 在 Bukkit 描述文件中硬编码了 folia-supported: true。
// 当前运行时依赖 Bukkit 主线程调度，不应对 Folia 做虚假声明。
tasks.named("taboolibMainTask") {
    doLast {
        val archive = tasks.named<Jar>("jar").get().archiveFile.get().asFile
        FileSystems.newFileSystem(archive.toPath(), emptyMap<String, Any>()).use { zip ->
            val descriptor = zip.getPath("/plugin.yml")
            val original = Files.readString(descriptor)
            check("folia-supported: true" in original) { "plugin.yml 中未找到待修正的 Folia 兼容性声明" }
            val patched = original.replace("folia-supported: true", "folia-supported: false")
            Files.writeString(descriptor, patched.trimEnd() + "\n")
        }
    }
}
