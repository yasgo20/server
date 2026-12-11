package io.github.yassir.freemcserver.tunnel

import android.content.Context
import android.content.pm.PackageManager
import io.github.yassir.freemcserver.data.model.TunnelMode
import io.github.yassir.freemcserver.data.prefs.AppPreferences
import io.github.yassir.freemcserver.util.CryptoStore
import io.github.yassir.freemcserver.util.NetworkUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

enum class TunnelPhase {
    IDLE,
    STARTING,
    WAITING_FOR_CLAIM,
    ONLINE,
    FAILED
}

data class TunnelStatus(
    val serverId: String? = null,
    val mode: TunnelMode = TunnelMode.NONE,
    val phase: TunnelPhase = TunnelPhase.IDLE,
    val running: Boolean = false,
    val publicAddress: String = "",
    val bedrockAddress: String = "",
    val bedrockRequested: Boolean = false,
    val claimUrl: String = "",
    val statusMessage: String = "LAN only",
    val error: String? = null
)

class TunnelManager(
    private val context: Context,
    private val prefs: AppPreferences
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _status = MutableStateFlow(TunnelStatus())
    val status: StateFlow<TunnelStatus> = _status.asStateFlow()

    private var process: Process? = null
    private var readerJob: Job? = null

    companion object {
        private const val SECRET_KEY_NAME = "playit_secret_key"
        private const val TAILSCALE_PACKAGE = "com.tailscale.ipn"
        private val claimRegex = Regex("""https://playit\.gg/claim/[A-Za-z0-9_-]+""")
        private val addrRegex = Regex("""([a-zA-Z0-9.-]+\.(?:joinmc\.link|gl\.joinmc\.link|playit\.gg|at\.ply\.gg|bedrock\.ply\.gg|craft\.ply\.gg)(?::\d+)?)""")
        private val hostPortRegex = Regex("""([a-zA-Z0-9.-]+\.[a-zA-Z]{2,}:\d{2,5})""")
    }

    fun startTunnel(
        mode: TunnelMode,
        serverPort: Int,
        serverId: String? = null,
        bedrockEnabled: Boolean = false,
        bedrockPort: Int = 19132
    ) {
        stopTunnel()
        when (mode) {
            TunnelMode.NONE -> {
                val lanIp = NetworkUtils.getLocalIpv4Address()
                _status.value = TunnelStatus(
                    serverId = serverId,
                    mode = TunnelMode.NONE,
                    phase = TunnelPhase.IDLE,
                    running = false,
                    publicAddress = "$lanIp:$serverPort",
                    bedrockAddress = if (bedrockEnabled) "$lanIp:$bedrockPort" else "",
                    bedrockRequested = bedrockEnabled,
                    statusMessage = "LAN mode ($lanIp:$serverPort)"
                )
            }

            TunnelMode.TAILSCALE -> {
                val installed = isPackageInstalled(TAILSCALE_PACKAGE)
                val tsIp = NetworkUtils.getTailscaleIpv4Address()
                when {
                    tsIp != null -> {
                        _status.value = TunnelStatus(
                            serverId = serverId,
                            mode = TunnelMode.TAILSCALE,
                            phase = TunnelPhase.ONLINE,
                            running = true,
                            publicAddress = "$tsIp:$serverPort",
                            bedrockAddress = if (bedrockEnabled) "$tsIp:$bedrockPort" else "",
                            bedrockRequested = bedrockEnabled,
                            statusMessage = "Online via Tailscale ($tsIp:$serverPort)"
                        )
                    }
                    installed -> {
                        _status.value = TunnelStatus(
                            serverId = serverId,
                            mode = TunnelMode.TAILSCALE,
                            phase = TunnelPhase.FAILED,
                            running = false,
                            bedrockRequested = bedrockEnabled,
                            statusMessage = "Tailscale installed but disconnected",
                            error = "Open the Tailscale app and connect your VPN, then tap Refresh."
                        )
                    }
                    else -> {
                        _status.value = TunnelStatus(
                            serverId = serverId,
                            mode = TunnelMode.TAILSCALE,
                            phase = TunnelPhase.FAILED,
                            running = false,
                            bedrockRequested = bedrockEnabled,
                            statusMessage = "Tailscale not installed",
                            error = "Install the Tailscale Android app (com.tailscale.ipn) or switch tunnel mode."
                        )
                    }
                }
            }

            TunnelMode.PLAYIT -> startPlayit(serverId, serverPort, bedrockEnabled, bedrockPort)
            TunnelMode.FRP -> startFrp(serverId, serverPort, bedrockEnabled, bedrockPort)
        }
    }

    private fun startPlayit(
        serverId: String?,
        serverPort: Int,
        bedrockEnabled: Boolean,
        bedrockPort: Int
    ) {
        val jniBinary = File(context.applicationInfo.nativeLibraryDir, "libplayit.so")
        if (!jniBinary.exists()) {
            _status.value = TunnelStatus(
                serverId = serverId,
                mode = TunnelMode.PLAYIT,
                phase = TunnelPhase.FAILED,
                running = false,
                bedrockRequested = bedrockEnabled,
                statusMessage = "Tunnel not available in this build",
                error = "Tunnel not available in this build (libplayit.so was not bundled in ${context.applicationInfo.nativeLibraryDir}). Use LAN or Tailscale."
            )
            return
        }

        _status.value = TunnelStatus(
            serverId = serverId,
            mode = TunnelMode.PLAYIT,
            phase = TunnelPhase.STARTING,
            running = false,
            bedrockRequested = bedrockEnabled,
            statusMessage = "Starting playit.gg agent..."
        )

        readerJob = scope.launch {
            try {
                val tunnelsDir = File(context.filesDir, "tunnels").apply { mkdirs() }
                val secretPath = File(tunnelsDir, "playit.toml")
                val savedSecret = CryptoStore.readEncryptedSecret(context, SECRET_KEY_NAME)
                if (savedSecret.isNotBlank()) {
                    secretPath.writeText("secret_key = \"$savedSecret\"\n")
                }

                val pb = ProcessBuilder(
                    jniBinary.absolutePath,
                    "--secret_path",
                    secretPath.absolutePath
                )
                pb.directory(tunnelsDir)
                pb.redirectErrorStream(true)
                val proc = pb.start()
                process = proc

                _status.update {
                    it.copy(
                        phase = TunnelPhase.STARTING,
                        running = true,
                        statusMessage = "Starting playit.gg for Java :$serverPort" +
                            if (bedrockEnabled) " & Bedrock UDP :$bedrockPort..." else "..."
                    )
                }

                proc.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        syncPlayitSecret(secretPath)
                        val claim = claimRegex.find(line)?.value
                        val explicitAddr = addrRegex.find(line)?.value
                        val genericAddr = if (explicitAddr == null &&
                            (line.contains("tunnel", ignoreCase = true) ||
                                line.contains("address", ignoreCase = true) ||
                                line.contains("=>"))
                        ) {
                            hostPortRegex.find(line)?.value
                        } else null
                        val detectedAddr = explicitAddr ?: genericAddr

                        val isBedrockLine = line.contains("bedrock", ignoreCase = true) ||
                            line.contains("udp", ignoreCase = true) ||
                            line.contains(bedrockPort.toString())

                        _status.update { cur ->
                            var nextJava = cur.publicAddress
                            var nextBedrock = cur.bedrockAddress
                            if (detectedAddr != null) {
                                if (bedrockEnabled && isBedrockLine && cur.publicAddress.isNotBlank()) {
                                    nextBedrock = detectedAddr
                                } else if (bedrockEnabled && isBedrockLine && nextBedrock.isBlank()) {
                                    nextBedrock = detectedAddr
                                } else if (nextJava.isBlank() || !isBedrockLine) {
                                    nextJava = detectedAddr
                                } else if (bedrockEnabled && nextBedrock.isBlank() && detectedAddr != nextJava) {
                                    nextBedrock = detectedAddr
                                }
                            }
                            val nextClaim = claim ?: cur.claimUrl
                            val nextPhase = when {
                                nextJava.isNotBlank() || nextBedrock.isNotBlank() -> TunnelPhase.ONLINE
                                nextClaim.isNotBlank() -> TunnelPhase.WAITING_FOR_CLAIM
                                else -> TunnelPhase.STARTING
                            }
                            val msg = when (nextPhase) {
                                TunnelPhase.ONLINE -> {
                                    if (bedrockEnabled && nextBedrock.isNotBlank()) {
                                        "Online • Java: $nextJava • Bedrock: $nextBedrock"
                                    } else {
                                        "Online • ${nextJava.ifBlank { nextBedrock }}"
                                    }
                                }
                                TunnelPhase.WAITING_FOR_CLAIM ->
                                    "Waiting for claim — open playit.gg link in browser"
                                else -> line.trim().take(120).ifBlank { cur.statusMessage }
                            }
                            cur.copy(
                                phase = nextPhase,
                                claimUrl = nextClaim,
                                publicAddress = nextJava,
                                bedrockAddress = nextBedrock,
                                statusMessage = msg
                            )
                        }
                    }
                }
                syncPlayitSecret(secretPath)
                val code = proc.waitFor()
                _status.update { cur ->
                    if (cur.phase == TunnelPhase.IDLE) cur
                    else cur.copy(
                        phase = TunnelPhase.FAILED,
                        running = false,
                        statusMessage = "playit.gg exited (code $code)",
                        error = cur.error ?: "playit.gg process exited unexpectedly with exit code $code"
                    )
                }
            } catch (t: Throwable) {
                _status.update {
                    it.copy(
                        phase = TunnelPhase.FAILED,
                        running = false,
                        statusMessage = "playit.gg failed",
                        error = t.message ?: "Failed to start libplayit.so"
                    )
                }
            }
        }
    }

    private fun syncPlayitSecret(secretPath: File) {
        if (!secretPath.exists()) return
        runCatching {
            val match = Regex("""secret_key\s*=\s*"([^"]+)"""").find(secretPath.readText())
            val key = match?.groupValues?.getOrNull(1)
            if (!key.isNullOrBlank()) {
                CryptoStore.saveEncryptedSecret(context, SECRET_KEY_NAME, key)
            }
        }
    }

    private fun startFrp(
        serverId: String?,
        serverPort: Int,
        bedrockEnabled: Boolean,
        bedrockPort: Int
    ) {
        val jniFrpc = File(context.applicationInfo.nativeLibraryDir, "libfrpc.so")
        if (!jniFrpc.exists()) {
            _status.value = TunnelStatus(
                serverId = serverId,
                mode = TunnelMode.FRP,
                phase = TunnelPhase.FAILED,
                running = false,
                bedrockRequested = bedrockEnabled,
                statusMessage = "Tunnel not available in this build",
                error = "Tunnel not available in this build (libfrpc.so was not bundled in ${context.applicationInfo.nativeLibraryDir}). Use LAN or Tailscale."
            )
            return
        }

        _status.value = TunnelStatus(
            serverId = serverId,
            mode = TunnelMode.FRP,
            phase = TunnelPhase.STARTING,
            running = false,
            bedrockRequested = bedrockEnabled,
            statusMessage = "Starting frp client..."
        )

        readerJob = scope.launch {
            try {
                val settings = prefs.current()
                val tunnelsDir = File(context.filesDir, "tunnels").apply { mkdirs() }
                val confFile = File(tunnelsDir, "frpc.toml")
                var renderedConfig = settings.frpConfig
                    .replace(Regex("""local_port\s*=\s*\d+"""), "local_port = $serverPort")
                    .replace("25565", serverPort.toString())
                if (bedrockEnabled && !renderedConfig.contains("type = udp", ignoreCase = true) &&
                    !renderedConfig.contains("type = \"udp\"", ignoreCase = true)
                ) {
                    renderedConfig += "\n\n[mc_bedrock]\ntype = \"udp\"\nlocal_ip = \"127.0.0.1\"\nlocal_port = $bedrockPort\nremote_port = $bedrockPort\n"
                }
                confFile.writeText(renderedConfig)

                val serverAddr = Regex("""server_addr\s*=\s*"?([^"\s]+)"?""")
                    .find(renderedConfig)?.groupValues?.getOrNull(1).orEmpty()
                val remotePort = Regex("""remote_port\s*=\s*(\d+)""")
                    .find(renderedConfig)?.groupValues?.getOrNull(1) ?: serverPort.toString()

                val proc = ProcessBuilder(jniFrpc.absolutePath, "-c", confFile.absolutePath)
                    .directory(tunnelsDir)
                    .redirectErrorStream(true)
                    .start()
                process = proc

                _status.update {
                    it.copy(
                        phase = TunnelPhase.STARTING,
                        running = true,
                        statusMessage = "Connecting frpc..."
                    )
                }

                proc.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        if (line.contains("start proxy success", ignoreCase = true) ||
                            line.contains("login to server success", ignoreCase = true)
                        ) {
                            val pub = if (serverAddr.isNotBlank()) "$serverAddr:$remotePort" else ""
                            val bedPub = if (bedrockEnabled && serverAddr.isNotBlank()) "$serverAddr:$bedrockPort" else ""
                            _status.update {
                                it.copy(
                                    phase = TunnelPhase.ONLINE,
                                    running = true,
                                    publicAddress = pub,
                                    bedrockAddress = bedPub,
                                    statusMessage = if (pub.isNotBlank()) "Online via frp ($pub)" else "frpc connected"
                                )
                            }
                        } else if (line.contains("error", ignoreCase = true) ||
                            line.contains("login to server failed", ignoreCase = true)
                        ) {
                            _status.update { cur ->
                                cur.copy(
                                    error = line.trim().take(240),
                                    statusMessage = "frpc error"
                                )
                            }
                        }
                    }
                }
                val code = proc.waitFor()
                _status.update { cur ->
                    if (cur.phase == TunnelPhase.IDLE) cur
                    else cur.copy(
                        phase = TunnelPhase.FAILED,
                        running = false,
                        statusMessage = "frpc exited (code $code)",
                        error = cur.error ?: "frpc exited with code $code"
                    )
                }
            } catch (t: Throwable) {
                _status.update {
                    it.copy(
                        phase = TunnelPhase.FAILED,
                        running = false,
                        statusMessage = "frpc failed",
                        error = t.message ?: "Failed to launch libfrpc.so"
                    )
                }
            }
        }
    }

    fun stopTunnel(serverId: String? = null) {
        val currentServerId = _status.value.serverId
        if (serverId != null && currentServerId != null && currentServerId != serverId) {
            return
        }
        readerJob?.cancel()
        readerJob = null
        process?.destroyForcibly()
        process = null
        _status.value = TunnelStatus()
    }

    private fun isPackageInstalled(pkg: String): Boolean {
        return try {
            context.packageManager.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
            true
        } catch (_: Throwable) {
            false
        }
    }
}
