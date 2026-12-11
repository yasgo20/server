package io.github.yassir.freemcserver.server

import io.github.yassir.freemcserver.data.db.ServerEntity
import io.github.yassir.freemcserver.data.model.PerformancePreset
import io.github.yassir.freemcserver.data.model.ServerType
import java.io.File

object JvmPresets {
    private val AIKAR_FLAGS = listOf(
        "-XX:+UseG1GC",
        "-XX:+ParallelRefProcEnabled",
        "-XX:MaxGCPauseMillis=200",
        "-XX:+UnlockExperimentalVMOptions",
        "-XX:+DisableExplicitGC",
        "-XX:G1NewSizePercent=30",
        "-XX:G1MaxNewSizePercent=40",
        "-XX:G1HeapRegionSize=8M",
        "-XX:G1ReservePercent=20",
        "-XX:G1HeapWastePercent=5",
        "-XX:G1MixedGCCountTarget=4",
        "-XX:InitiatingHeapOccupancyPercent=15",
        "-XX:G1MixedGCLiveThresholdPercent=90",
        "-XX:G1RSetUpdatingPauseTimePercent=5",
        "-XX:SurvivorRatio=32",
        "-XX:+PerfDisableSharedMem",
        "-XX:MaxTenuringThreshold=1"
    )

    private val LOW_FLAGS = listOf(
        "-XX:+UseG1GC",
        "-XX:MaxGCPauseMillis=200",
        "-XX:G1HeapRegionSize=4M"
    )

    fun performanceModeFlags(bigCores: Int = detectBigCores()): List<String> = listOf(
        "-XX:+UseG1GC",
        "-XX:+ParallelRefProcEnabled",
        "-XX:MaxGCPauseMillis=150",
        "-XX:+UnlockExperimentalVMOptions",
        "-XX:+DisableExplicitGC",
        "-XX:-UseStringDeduplication",
        "-XX:ParallelGCThreads=$bigCores",
        "-XX:ConcGCThreads=${(bigCores / 2).coerceAtLeast(1)}",
        "-Xss512k",
        "-XX:G1NewSizePercent=30",
        "-XX:G1MaxNewSizePercent=40",
        "-XX:G1HeapRegionSize=8M",
        "-XX:G1ReservePercent=15",
        "-XX:G1HeapWastePercent=5",
        "-XX:G1MixedGCCountTarget=4",
        "-XX:InitiatingHeapOccupancyPercent=20",
        "-XX:+PerfDisableSharedMem"
    )

    fun detectBigCores(): Int {
        val total = Runtime.getRuntime().availableProcessors().coerceAtLeast(2)
        return (total / 2).coerceIn(2, 4)
    }

    fun buildLaunchArgs(
        server: ServerEntity,
        serverDir: File,
        cacheDir: File
    ): List<String> {
        val args = mutableListOf(
            "java",
            "-Xms${server.ramMb}M",
            "-Xmx${server.ramMb}M",
            "-Djava.io.tmpdir=${cacheDir.absolutePath}",
            "-Duser.home=${serverDir.absolutePath}",
            "-Dfile.encoding=UTF-8"
        )

        when {
            server.performanceMode -> args.addAll(performanceModeFlags())
            server.preset.useAikarFlags && server.preset != PerformancePreset.LOW -> args.addAll(AIKAR_FLAGS)
            else -> args.addAll(LOW_FLAGS)
        }

        if (server.type == ServerType.NEOFORGE) {
            val unixArgsFile = File(serverDir, "libraries/net/neoforged/neoforge")
                .walkTopDown()
                .firstOrNull { it.name == "unix_args.txt" }
            if (unixArgsFile != null) {
                args.add("@${unixArgsFile.absolutePath}")
                args.add("nogui")
                return args
            }
        }

        if (server.type == ServerType.FORGE) {
            val unixArgsFile = File(serverDir, "libraries/net/minecraftforge/forge")
                .walkTopDown()
                .firstOrNull { it.name == "unix_args.txt" }
            if (unixArgsFile != null) {
                args.add("@${unixArgsFile.absolutePath}")
                args.add("nogui")
                return args
            }
        }

        val jarName = when {
            server.type == ServerType.QUILT && File(serverDir, "quilt-server-launch.jar").exists() ->
                "quilt-server-launch.jar"
            File(serverDir, "server.jar").exists() -> "server.jar"
            else -> serverDir.listFiles()
                ?.firstOrNull { it.extension == "jar" && !it.name.contains("installer") }
                ?.name ?: "server.jar"
        }

        args.add("-jar")
        args.add(File(serverDir, jarName).absolutePath)
        if (server.type != ServerType.VELOCITY) {
            args.add("nogui")
        }
        return args
    }
}
