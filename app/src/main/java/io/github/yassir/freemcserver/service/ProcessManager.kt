package io.github.yassir.freemcserver.service

import android.content.Context
import android.os.Process as AndroidProcess
import android.os.PowerManager
import io.github.yassir.freemcserver.data.db.PlayerSessionEntity
import io.github.yassir.freemcserver.data.db.ServerEntity
import io.github.yassir.freemcserver.data.model.ServerState
import io.github.yassir.freemcserver.data.model.TunnelMode
import io.github.yassir.freemcserver.data.prefs.AppPreferences
import io.github.yassir.freemcserver.data.repo.ServerRepository
import io.github.yassir.freemcserver.runtime.RuntimeManager
import io.github.yassir.freemcserver.server.CrashDiagnosis
import io.github.yassir.freemcserver.server.DiscordNotifier
import io.github.yassir.freemcserver.server.JvmPresets
import io.github.yassir.freemcserver.server.LogParser
import io.github.yassir.freemcserver.server.OfflineCrashHelper
import io.github.yassir.freemcserver.server.RconClient
import io.github.yassir.freemcserver.server.ServerPropertiesManager
import io.github.yassir.freemcserver.tunnel.TunnelManager
import io.github.yassir.freemcserver.util.ProcStats
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedWriter
import java.io.File
import java.io.OutputStreamWriter
import java.util.ArrayDeque
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class TelemetryPoint(
    val timestampMs: Long,
    val cpuPercent: Float,
    val ramMb: Int,
    val batteryTempC: Float,
    val tps: Float
)

data class ServerRuntimeState(
    val serverId: String,
    val state: ServerState = ServerState.STOPPED,
    val logs: List<String> = emptyList(),
    val onlinePlayers: Set<String> = emptySet(),
    val pid: Int? = null,
    val cpuPercent: Float = 0f,
    val ramMb: Int = 0,
    val batteryTempC: Float = 0f,
    val tps: Float = 20f,
    val telemetryHistory: List<TelemetryPoint> = emptyList(),
    val lastError: String? = null,
    val crashDiagnoses: List<CrashDiagnosis> = emptyList()
)

/**
 * Owns live server OS processes, batched 5,000-line ArrayDeque log buffers,
 * RCON clients, player session tracking, telemetry sampling, crash diagnosis,
 * tunnel auto-start/stop, and thermal governor.
 */
class ProcessManager(
    private val context: Context,
    private val repo: ServerRepository,
    private val prefs: AppPreferences,
    private val runtimeManager: RuntimeManager,
    private val thermalGovernor: ThermalGovernor,
    private val tunnelManager: TunnelManager,
    private val onStateChanged: () -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _runtimes = MutableStateFlow<Map<String, ServerRuntimeState>>(emptyMap())
    val runtimes: StateFlow<Map<String, ServerRuntimeState>> = _runtimes.asStateFlow()

    private val processes = ConcurrentHashMap<String, Process>()
    private val writers = ConcurrentHashMap<String, BufferedWriter>()
    private val rcons = ConcurrentHashMap<String, RconClient>()
    private val jobs = ConcurrentHashMap<String, MutableList<Job>>()
    private val crashTimestamps = ConcurrentHashMap<String, MutableList<Long>>()

    private val logBuffers = ConcurrentHashMap<String, ArrayDeque<String>>()
    private val dirtyLogs = ConcurrentHashMap<String, Boolean>()

    companion object {
        private const val MAX_LOG_LINES = 5_000
        private const val MAX_TELEMETRY_POINTS = 60
        private const val LOG_FLUSH_INTERVAL_MS = 250L
    }

    init {
        scope.launch {
            while (isActive) {
                delay(LOG_FLUSH_INTERVAL_MS)
                flushAllDirtyLogs()
            }
        }
    }

    fun stateFor(serverId: String): ServerState {
        return _runtimes.value[serverId]?.state ?: ServerState.STOPPED
    }

    fun anyActive(): Boolean {
        return _runtimes.value.values.any {
            it.state == ServerState.INSTALLING ||
                it.state == ServerState.STARTING ||
                it.state == ServerState.RUNNING ||
                it.state == ServerState.STOPPING
        }
    }

    fun loadHistoricalLogs(server: ServerEntity) {
        scope.launch {
            val latestLog = File(server.folderPath, "logs/latest.log")
            if (latestLog.exists()) {
                val lines = runCatching { latestLog.readLines().takeLast(MAX_LOG_LINES) }.getOrDefault(emptyList())
                val buf = logBuffers.getOrPut(server.id) { ArrayDeque(MAX_LOG_LINES) }
                synchronized(buf) {
                    if (buf.isEmpty()) {
                        lines.forEach { buf.addLast(it) }
                    }
                }
                updateRuntime(server.id) { cur ->
                    if (cur.logs.isEmpty()) cur.copy(logs = lines) else cur
                }
            }
        }
    }

    fun startServer(server: ServerEntity) {
        scope.launch {
            val settings = prefs.current()
            val activeCount = _runtimes.value.values.count {
                it.state == ServerState.STARTING || it.state == ServerState.RUNNING
            }
            if (activeCount >= settings.maxParallelServers && stateFor(server.id) == ServerState.STOPPED) {
                updateRuntime(server.id) {
                    it.copy(lastError = "Only ${settings.maxParallelServers} server(s) can run at once (adjust in Settings).")
                }
                return@launch
            }
            if (stateFor(server.id) in setOf(ServerState.STARTING, ServerState.RUNNING, ServerState.INSTALLING)) {
                return@launch
            }

            try {
                logBuffers[server.id] = ArrayDeque(MAX_LOG_LINES)
                updateRuntime(server.id) {
                    it.copy(
                        state = ServerState.INSTALLING,
                        lastError = null,
                        crashDiagnoses = emptyList(),
                        onlinePlayers = emptySet(),
                        logs = emptyList()
                    )
                }
                onStateChanged()

                val serverDir = File(server.folderPath).apply { mkdirs() }
                if (!File(serverDir, "eula.txt").exists() && settings.eulaAccepted) {
                    File(serverDir, "eula.txt").writeText("eula=true\n")
                }
                ServerPropertiesManager.ensureDefaultProperties(serverDir, server)
                if (server.performanceMode) {
                    ServerPropertiesManager.applyPerformanceConfigs(serverDir, server)
                }

                appendLog(server.id, "[BlockHost] Checking Java ${server.javaMajor} runtime...")
                val javaHome = runtimeManager.ensureRuntime(server.javaMajor) { msg, _ ->
                    appendLog(server.id, "[BlockHost] $msg")
                }

                val launcher = File(context.applicationInfo.nativeLibraryDir, "libmclauncher.so")
                val javaBin = File(javaHome, "bin/java")
                val executablePath = when {
                    launcher.exists() -> launcher.absolutePath
                    javaBin.exists() -> {
                        javaBin.setExecutable(true, false)
                        appendLog(
                            server.id,
                            "[BlockHost] Warning: libmclauncher.so not bundled; trying direct bin/java fallback..."
                        )
                        javaBin.absolutePath
                    }
                    else -> throw IllegalStateException(
                        "Native launcher libmclauncher.so is not packaged in ${context.applicationInfo.nativeLibraryDir}. " +
                            "Build the APK via GitHub Actions (.github/workflows/build.yml with NDK 27 + CMake 3.22.1)."
                    )
                }

                val jvmArgs = JvmPresets.buildLaunchArgs(server, serverDir, context.cacheDir)
                val pb = ProcessBuilder(listOf(executablePath) + jvmArgs.drop(1))
                pb.directory(serverDir)
                pb.redirectErrorStream(true)
                val env = pb.environment()
                env["JAVA_HOME"] = javaHome.absolutePath
                env["HOME"] = serverDir.absolutePath
                env["TMPDIR"] = context.cacheDir.absolutePath
                env["LD_LIBRARY_PATH"] = listOf(
                    "${javaHome.absolutePath}/lib",
                    "${javaHome.absolutePath}/lib/server",
                    "${javaHome.absolutePath}/lib/jli",
                    "${javaHome.absolutePath}/lib/aarch64",
                    "${javaHome.absolutePath}/lib/aarch64/jli",
                    context.applicationInfo.nativeLibraryDir
                ).joinToString(":")

                appendLog(
                    server.id,
                    "[BlockHost] Starting ${server.type.displayName} ${server.mcVersion} (${server.ramMb} MB RAM" +
                        if (server.performanceMode) ", Performance Mode ON)..." else ")..."
                )
                val proc = try {
                    pb.start()
                } catch (ioe: java.io.IOException) {
                    if (!launcher.exists()) {
                        throw IllegalStateException(
                            "libmclauncher.so is not packaged in this APK (it was built without NDK/CMake), " +
                                "and Android blocks executing bin/java from app storage (${ioe.message}). " +
                                "Build the APK using the GitHub Actions workflow (.github/workflows/build.yml) to bundle libmclauncher.so."
                        )
                    }
                    throw ioe
                }
                processes[server.id] = proc
                writers[server.id] = BufferedWriter(OutputStreamWriter(proc.outputStream))
                rcons[server.id] = RconClient("127.0.0.1", server.rconPort, server.rconPassword)

                val pid = extractPid(proc)
                if (server.performanceMode && pid != null) {
                    runCatching { AndroidProcess.setThreadPriority(pid, -4) }
                }
                repo.updateServer(server.copy(lastStartedAt = System.currentTimeMillis()))

                updateRuntime(server.id) {
                    it.copy(state = ServerState.STARTING, pid = pid)
                }
                flushLogBuffer(server.id)
                onStateChanged()

                val serverJobs = mutableListOf<Job>()
                jobs[server.id] = serverJobs

                // Output reader job
                serverJobs += scope.launch {
                    proc.inputStream.bufferedReader().useLines { lines ->
                        lines.forEach { line ->
                            handleLogLine(server, line)
                        }
                    }
                    val exitCode = proc.waitFor()
                    handleProcessExit(server, exitCode)
                }

                // Telemetry + TPS + Thermal governor job (skips UI sampling while screen is off)
                serverJobs += scope.launch {
                    if (server.performanceMode) {
                        runCatching { AndroidProcess.setThreadPriority(AndroidProcess.THREAD_PRIORITY_BACKGROUND) }
                    }
                    val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
                    var tickCount = 0
                    while (isActive && processes[server.id] === proc) {
                        val screenOn = powerManager.isInteractive
                        if (screenOn || !server.performanceMode) {
                            val metrics = ProcStats.sampleProcess(pid, context)
                            var currentTps = _runtimes.value[server.id]?.tps ?: 20f
                            if (tickCount % 3 == 0 && stateFor(server.id) == ServerState.RUNNING) {
                                rcons[server.id]?.sendCommand("tps")?.onSuccess { resp ->
                                    LogParser.parseTpsFromOutput(resp)?.let { currentTps = it }
                                }
                                thermalGovernor.evaluate(server, rcons[server.id])?.let { msg ->
                                    appendLog(server.id, msg)
                                }
                            }
                            val point = TelemetryPoint(
                                timestampMs = System.currentTimeMillis(),
                                cpuPercent = metrics.cpuPercent,
                                ramMb = metrics.ramMb,
                                batteryTempC = metrics.batteryTempC,
                                tps = currentTps
                            )
                            updateRuntime(server.id) { cur ->
                                cur.copy(
                                    cpuPercent = metrics.cpuPercent,
                                    ramMb = metrics.ramMb,
                                    batteryTempC = metrics.batteryTempC,
                                    tps = currentTps,
                                    telemetryHistory = (cur.telemetryHistory + point).takeLast(MAX_TELEMETRY_POINTS)
                                )
                            }
                        } else if (tickCount % 3 == 0 && stateFor(server.id) == ServerState.RUNNING) {
                            // Still protect battery/thermals when screen is off, without UI sampling overhead
                            thermalGovernor.evaluate(server, rcons[server.id])?.let { msg ->
                                appendLog(server.id, msg)
                            }
                        }
                        tickCount++
                        delay(10_000L)
                    }
                }
            } catch (t: Throwable) {
                appendLog(server.id, "[BlockHost ERROR] ${t.message}")
                flushLogBuffer(server.id)
                val snapshot = _runtimes.value[server.id]?.logs.orEmpty()
                val diagnoses = OfflineCrashHelper.analyze(snapshot, File(server.folderPath))
                updateRuntime(server.id) {
                    it.copy(
                        state = ServerState.CRASHED,
                        lastError = t.message ?: "Failed to start server",
                        crashDiagnoses = diagnoses
                    )
                }
                onStateChanged()
            }
        }
    }

    private suspend fun handleLogLine(server: ServerEntity, line: String) {
        appendLog(server.id, line)
        val webhook = prefs.current().discordWebhookUrl

        if (stateFor(server.id) == ServerState.STARTING && LogParser.isServerReadyLine(line)) {
            flushLogBuffer(server.id)
            updateRuntime(server.id) { it.copy(state = ServerState.RUNNING) }
            onStateChanged()
            if (server.tunnelMode != TunnelMode.NONE) {
                tunnelManager.startTunnel(
                    mode = server.tunnelMode,
                    serverPort = server.port,
                    serverId = server.id,
                    bedrockEnabled = server.bedrockEnabled,
                    bedrockPort = server.bedrockPort
                )
            }
            DiscordNotifier.sendEvent(webhook, "start:${server.id}", "**${server.name}** is now online!")
        }

        LogParser.parseJoinedPlayer(line)?.let { player ->
            updateRuntime(server.id) { it.copy(onlinePlayers = it.onlinePlayers + player) }
            onStateChanged()
            repo.recordPlayerJoin(
                PlayerSessionEntity(
                    id = UUID.randomUUID().toString(),
                    serverId = server.id,
                    playerName = player,
                    uuid = null,
                    joinedAt = System.currentTimeMillis(),
                    leftAt = null
                )
            )
            DiscordNotifier.sendEvent(webhook, "join:${server.id}:$player", "$player joined **${server.name}**")
        }

        LogParser.parseLeftPlayer(line)?.let { player ->
            updateRuntime(server.id) { it.copy(onlinePlayers = it.onlinePlayers - player) }
            onStateChanged()
            repo.recordPlayerLeave(server.id, player)
            DiscordNotifier.sendEvent(webhook, "leave:${server.id}:$player", "$player left **${server.name}**")
        }
    }

    private suspend fun handleProcessExit(server: ServerEntity, exitCode: Int) {
        val currentState = stateFor(server.id)
        cleanupProcessResources(server.id)
        repo.closeAllPlayerSessions(server.id)
        val webhook = prefs.current().discordWebhookUrl

        if (currentState == ServerState.STOPPING) {
            appendLog(server.id, "[BlockHost] Server stopped cleanly (exit $exitCode).")
            flushLogBuffer(server.id)
            updateRuntime(server.id) {
                it.copy(
                    state = ServerState.STOPPED,
                    pid = null,
                    onlinePlayers = emptySet(),
                    cpuPercent = 0f,
                    ramMb = 0
                )
            }
            onStateChanged()
            DiscordNotifier.sendEvent(webhook, "stop:${server.id}", "**${server.name}** stopped.")
            return
        }

        appendLog(server.id, "[BlockHost] Server exited unexpectedly with code $exitCode.")
        flushLogBuffer(server.id)
        val logSnapshot = _runtimes.value[server.id]?.logs.orEmpty()
        val diagnoses = OfflineCrashHelper.analyze(logSnapshot, File(server.folderPath))
        val topCause = diagnoses.firstOrNull()?.title ?: "Exit code $exitCode"

        updateRuntime(server.id) {
            it.copy(
                state = ServerState.CRASHED,
                pid = null,
                onlinePlayers = emptySet(),
                lastError = "Server process crashed ($topCause, exit $exitCode)",
                crashDiagnoses = diagnoses
            )
        }
        onStateChanged()
        Notifications.postAlert(
            context = context,
            title = "${server.name} crashed",
            message = diagnoses.firstOrNull()?.cause ?: "Exited unexpectedly with code $exitCode.",
            idOffset = 2,
            serverId = server.id
        )
        DiscordNotifier.sendEvent(webhook, "crash:${server.id}", "**${server.name}** crashed ($topCause, exit code $exitCode)!")

        if (server.autoRestart) {
            val now = System.currentTimeMillis()
            val window = crashTimestamps.getOrPut(server.id) { mutableListOf() }
            window.removeAll { now - it > 10 * 60 * 1000L }
            if (window.size < 3) {
                window.add(now)
                appendLog(server.id, "[BlockHost] Auto-restarting in 5 seconds (${window.size}/3 in 10m)...")
                flushLogBuffer(server.id)
                delay(5000L)
                startServer(server)
            } else {
                appendLog(server.id, "[BlockHost] Auto-restart paused: crashed 3 times in 10 minutes.")
                flushLogBuffer(server.id)
                Notifications.postAlert(
                    context = context,
                    title = "${server.name} crashed repeatedly",
                    message = "Auto-restart disabled after 3 crashes in 10 minutes. Tap 'Why did it crash?' to inspect.",
                    idOffset = 3,
                    serverId = server.id
                )
            }
        }
    }

    fun stopServer(serverId: String) {
        scope.launch {
            tunnelManager.stopTunnel(serverId)
            val proc = processes[serverId] ?: run {
                repo.closeAllPlayerSessions(serverId)
                updateRuntime(serverId) {
                    it.copy(state = ServerState.STOPPED, pid = null, onlinePlayers = emptySet())
                }
                onStateChanged()
                return@launch
            }
            updateRuntime(serverId) { it.copy(state = ServerState.STOPPING) }
            onStateChanged()
            appendLog(serverId, "[BlockHost] Sending 'stop' command...")
            flushLogBuffer(serverId)
            sendRawStdin(serverId, "stop")

            var waited = 0
            while (proc.isAlive && waited < 60_000) {
                delay(500)
                waited += 500
            }
            if (proc.isAlive) {
                appendLog(serverId, "[BlockHost] Safe stop timed out after 60s, forcing termination.")
                flushLogBuffer(serverId)
                proc.destroyForcibly()
            }
        }
    }

    fun forceKillServer(serverId: String) {
        scope.launch {
            tunnelManager.stopTunnel(serverId)
            updateRuntime(serverId) { it.copy(state = ServerState.STOPPING) }
            processes[serverId]?.destroyForcibly()
        }
    }

    suspend fun restartServer(server: ServerEntity) {
        stopServer(server.id)
        var waited = 0
        while (stateFor(server.id) != ServerState.STOPPED && waited < 65_000) {
            delay(500)
            waited += 500
        }
        startServer(server)
    }

    fun stopAll() {
        processes.keys.toList().forEach { stopServer(it) }
    }

    suspend fun sendCommand(serverId: String, command: String): Result<String> {
        val rcon = rcons[serverId]
        if (rcon != null && stateFor(serverId) == ServerState.RUNNING) {
            val res = rcon.sendCommand(command)
            if (res.isSuccess) {
                val reply = res.getOrNull().orEmpty()
                if (reply.isNotBlank()) appendLog(serverId, "[RCON] $reply")
                return res
            }
        }
        val ok = sendRawStdin(serverId, command)
        return if (ok) Result.success("Sent via stdin") else Result.failure(IllegalStateException("Server is not running"))
    }

    private suspend fun sendRawStdin(serverId: String, command: String): Boolean = withContext(Dispatchers.IO) {
        val writer = writers[serverId] ?: return@withContext false
        runCatching {
            writer.write(command)
            writer.newLine()
            writer.flush()
            true
        }.getOrDefault(false)
    }

    private fun cleanupProcessResources(serverId: String) {
        processes.remove(serverId)
        runCatching { writers.remove(serverId)?.close() }
        rcons.remove(serverId)
        thermalGovernor.clearServer(serverId)
        tunnelManager.stopTunnel(serverId)
        jobs.remove(serverId)?.forEach { it.cancel() }
    }

    private fun appendLog(serverId: String, line: String) {
        val buf = logBuffers.getOrPut(serverId) { ArrayDeque(MAX_LOG_LINES) }
        synchronized(buf) {
            while (buf.size >= MAX_LOG_LINES) {
                buf.removeFirst()
            }
            buf.addLast(line)
        }
        dirtyLogs[serverId] = true
    }

    private fun flushAllDirtyLogs() {
        val keys = dirtyLogs.keys().toList()
        for (id in keys) {
            if (dirtyLogs.remove(id) == true) {
                flushLogBuffer(id)
            }
        }
    }

    private fun flushLogBuffer(serverId: String) {
        val buf = logBuffers[serverId] ?: return
        dirtyLogs.remove(serverId)
        val snapshot = synchronized(buf) { buf.toList() }
        updateRuntime(serverId) { cur -> cur.copy(logs = snapshot) }
    }

    private fun updateRuntime(serverId: String, transform: (ServerRuntimeState) -> ServerRuntimeState) {
        _runtimes.update { map ->
            val current = map[serverId] ?: ServerRuntimeState(serverId = serverId)
            map + (serverId to transform(current))
        }
    }

    private fun extractPid(proc: Process): Int? {
        return runCatching {
            val field = proc.javaClass.getDeclaredField("pid")
            field.isAccessible = true
            field.getInt(proc)
        }.getOrNull()
    }
}
