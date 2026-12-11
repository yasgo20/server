package io.github.yassir.freemcserver.ui.screens.server

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Dangerous
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import io.github.yassir.freemcserver.app.AppContainer
import io.github.yassir.freemcserver.data.db.ServerEntity
import io.github.yassir.freemcserver.data.model.ServerState
import io.github.yassir.freemcserver.data.model.TunnelMode
import io.github.yassir.freemcserver.server.CrashDiagnosis
import io.github.yassir.freemcserver.server.CrashFixAction
import io.github.yassir.freemcserver.server.OfflineCrashHelper
import io.github.yassir.freemcserver.server.ServerPropertiesManager
import io.github.yassir.freemcserver.service.ServerRuntimeState
import io.github.yassir.freemcserver.service.ServerService
import io.github.yassir.freemcserver.tunnel.TunnelPhase
import io.github.yassir.freemcserver.tunnel.TunnelStatus
import io.github.yassir.freemcserver.ui.components.ErrorBannerWithCopy
import io.github.yassir.freemcserver.ui.components.QrCodeDialog
import io.github.yassir.freemcserver.ui.components.ServerStateChip
import io.github.yassir.freemcserver.ui.components.TelemetryLineChart
import io.github.yassir.freemcserver.ui.components.copyToClipboard
import io.github.yassir.freemcserver.ui.components.shareText
import io.github.yassir.freemcserver.util.NetworkUtils
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OverviewTab(
    server: ServerEntity,
    runtime: ServerRuntimeState?,
    tunnelStatus: TunnelStatus,
    container: AppContainer,
    initialOpenCrashHelper: Boolean = false,
    onOpenWorldMap: () -> Unit = {},
    onOpenModsTab: () -> Unit = {},
    onOpenBackupsTab: () -> Unit = {},
    onOpenGlobalSettings: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val (_, maxServerRamMb) = remember { NetworkUtils.getDeviceRamInfo(context) }
    val state = runtime?.state ?: ServerState.STOPPED
    val isActive = state == ServerState.RUNNING || state == ServerState.STARTING || state == ServerState.INSTALLING
    val lanIp = remember(state) { NetworkUtils.getLocalIpv4Address() }
    val lanAddress = "$lanIp:${server.port}"

    var qrAddress by remember { mutableStateOf<String?>(null) }
    var crashDiagnoses by remember { mutableStateOf<List<CrashDiagnosis>?>(null) }
    var showPerfModeInfo by remember { mutableStateOf(false) }
    var actionError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(initialOpenCrashHelper, server.id) {
        if (initialOpenCrashHelper && crashDiagnoses == null) {
            crashDiagnoses = OfflineCrashHelper.analyze(runtime?.logs.orEmpty(), File(server.folderPath))
        }
    }

    fun applyCrashFix(action: CrashFixAction) {
        scope.launch {
            actionError = null
            val serverDir = File(server.folderPath)
            runCatching {
                when (action) {
                    is CrashFixAction.RaiseRam -> {
                        val newRam = (server.ramMb + action.extraMb).coerceAtMost(maxServerRamMb.coerceAtLeast(1024))
                        container.repo.updateServer(server.copy(ramMb = newRam))
                        Toast.makeText(context, "RAM updated to $newRam MB", Toast.LENGTH_SHORT).show()
                    }
                    is CrashFixAction.ChangePort -> {
                        val (newPort, newRcon) = container.repo.nextFreePorts()
                        val updated = server.copy(port = newPort, rconPort = newRcon)
                        container.repo.updateServer(updated)
                        ServerPropertiesManager.ensureDefaultProperties(serverDir, updated)
                        Toast.makeText(context, "Switched port to $newPort", Toast.LENGTH_SHORT).show()
                    }
                    is CrashFixAction.SwitchJava -> {
                        container.repo.updateServer(server.copy(javaMajor = action.javaMajor))
                        Toast.makeText(context, "Switched to Java ${action.javaMajor}", Toast.LENGTH_SHORT).show()
                    }
                    is CrashFixAction.AcceptEula -> {
                        container.prefs.setEulaAccepted(true)
                        File(serverDir, "eula.txt").writeText("eula=true\n")
                        Toast.makeText(context, "Accepted Minecraft EULA", Toast.LENGTH_SHORT).show()
                    }
                    is CrashFixAction.ResetProperties -> {
                        ServerPropertiesManager.resetProperties(serverDir, server)
                        Toast.makeText(context, "Reset server.properties", Toast.LENGTH_SHORT).show()
                    }
                    is CrashFixAction.DisableAddon -> {
                        val dir = File(serverDir, action.folder)
                        val match = dir.listFiles()?.firstOrNull {
                            it.isFile && it.name.endsWith(".jar", true) &&
                                it.name.contains(action.nameHint.removeSuffix(".jar"), true)
                        }
                        if (match != null) {
                            val disabled = File(dir, "${match.name}.disabled")
                            if (match.renameTo(disabled)) {
                                Toast.makeText(context, "Disabled ${match.name}", Toast.LENGTH_SHORT).show()
                            } else {
                                error("Could not rename ${match.name}")
                            }
                        } else {
                            crashDiagnoses = null
                            if (action.folder == "mods") onOpenModsTab()
                        }
                    }
                    is CrashFixAction.EnablePerformanceMode -> {
                        val updated = server.copy(performanceMode = true)
                        container.repo.updateServer(updated)
                        ServerPropertiesManager.applyPerformanceConfigs(serverDir, updated)
                        Toast.makeText(context, "Performance Mode enabled", Toast.LENGTH_SHORT).show()
                    }
                    is CrashFixAction.OpenMods -> {
                        crashDiagnoses = null
                        onOpenModsTab()
                    }
                    is CrashFixAction.OpenBackups -> {
                        crashDiagnoses = null
                        onOpenBackupsTab()
                    }
                    is CrashFixAction.OpenRuntimeSettings -> {
                        crashDiagnoses = null
                        onOpenGlobalSettings()
                    }
                }
            }.onFailure { err ->
                actionError = err.message ?: "Could not apply fix"
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        runtime?.lastError?.let { ErrorBannerWithCopy(it) }
        actionError?.let { ErrorBannerWithCopy(it) { actionError = null } }
        tunnelStatus.error?.let { ErrorBannerWithCopy(it) }

        // Main Control Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "${server.type.displayName} ${server.mcVersion}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "Java ${server.javaMajor} • ${server.ramMb} MB • ${server.preset.name}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    ServerStateChip(state)
                }

                if (server.performanceMode) {
                    AssistChip(
                        onClick = { showPerfModeInfo = true },
                        leadingIcon = {
                            Icon(Icons.Default.Speed, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        label = { Text(stringResource(R.string.performance_mode_on_badge)) }
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = {
                            if (isActive) {
                                ServerService.stopServer(context, server.id)
                            } else {
                                ServerService.startServer(context, server.id)
                            }
                        },
                        colors = if (isActive) {
                            ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                        } else {
                            ButtonDefaults.buttonColors()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .testTag("overview_start_stop_button")
                    ) {
                        Icon(if (isActive) Icons.Default.Stop else Icons.Default.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(if (isActive) R.string.action_stop else R.string.action_start))
                    }

                    if (isActive) {
                        OutlinedButton(
                            onClick = { ServerService.forceKill(context, server.id) },
                            modifier = Modifier
                                .height(52.dp)
                                .testTag("overview_force_kill_button")
                        ) {
                            Icon(Icons.Default.Dangerous, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.action_kill))
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = {
                            crashDiagnoses = OfflineCrashHelper.analyze(runtime?.logs.orEmpty(), File(server.folderPath))
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("crash_helper_button")
                    ) {
                        Icon(Icons.Default.Build, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.crash_helper_offline))
                    }
                    OutlinedButton(
                        onClick = onOpenWorldMap,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("overview_world_map_button")
                    ) {
                        Icon(Icons.Default.Map, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.world_map_open))
                    }
                }
            }
        }

        // Addresses & Tunnel Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(stringResource(R.string.connection_addresses), style = MaterialTheme.typography.titleMedium)
                    TunnelPhaseBadge(tunnelStatus.phase)
                }

                AddressRow(
                    label = stringResource(R.string.lan_address_label),
                    address = lanAddress,
                    onCopy = { copyToClipboard(context, "LAN Address", lanAddress) },
                    onShare = { shareText(context, lanAddress) },
                    onQr = { qrAddress = lanAddress }
                )

                if (server.bedrockEnabled) {
                    val bedrockAddr = "$lanIp:${server.bedrockPort}"
                    AddressRow(
                        label = stringResource(R.string.bedrock_address_label),
                        address = bedrockAddr,
                        onCopy = { copyToClipboard(context, "Bedrock Address", bedrockAddr) },
                        onShare = { shareText(context, bedrockAddr) },
                        onQr = { qrAddress = bedrockAddr }
                    )
                }

                Text(stringResource(R.string.public_tunnel_mode), style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    TunnelMode.entries.forEach { mode ->
                        FilterChip(
                            selected = server.tunnelMode == mode,
                            onClick = {
                                scope.launch {
                                    container.repo.updateServer(server.copy(tunnelMode = mode))
                                    container.tunnelManager.startTunnel(
                                        mode = mode,
                                        serverPort = server.port,
                                        serverId = server.id,
                                        bedrockEnabled = server.bedrockEnabled,
                                        bedrockPort = server.bedrockPort
                                    )
                                }
                            },
                            label = { Text(mode.label) }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        tunnelStatus.statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = {
                            container.tunnelManager.startTunnel(
                                mode = server.tunnelMode,
                                serverPort = server.port,
                                serverId = server.id,
                                bedrockEnabled = server.bedrockEnabled,
                                bedrockPort = server.bedrockPort
                            )
                        }
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.refresh))
                    }
                }

                if (tunnelStatus.claimUrl.isNotBlank()) {
                    Button(
                        onClick = {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(tunnelStatus.claimUrl)))
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.OpenInNew, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.claim_playit_browser))
                    }
                }

                if (tunnelStatus.publicAddress.isNotBlank() && tunnelStatus.mode != TunnelMode.NONE) {
                    AddressRow(
                        label = stringResource(R.string.public_address_label),
                        address = tunnelStatus.publicAddress,
                        onCopy = { copyToClipboard(context, "Public Address", tunnelStatus.publicAddress) },
                        onShare = { shareText(context, tunnelStatus.publicAddress) },
                        onQr = { qrAddress = tunnelStatus.publicAddress }
                    )
                }

                if (tunnelStatus.bedrockAddress.isNotBlank() && tunnelStatus.mode != TunnelMode.NONE && server.bedrockEnabled) {
                    AddressRow(
                        label = stringResource(R.string.public_bedrock_address_label),
                        address = tunnelStatus.bedrockAddress,
                        onCopy = { copyToClipboard(context, "Bedrock Public Address", tunnelStatus.bedrockAddress) },
                        onShare = { shareText(context, tunnelStatus.bedrockAddress) },
                        onQr = { qrAddress = tunnelStatus.bedrockAddress }
                    )
                }

                OutlinedButton(
                    onClick = {
                        val javaJoin = tunnelStatus.publicAddress.takeIf { it.isNotBlank() && tunnelStatus.mode != TunnelMode.NONE }
                            ?: lanAddress
                        val msg = buildString {
                            appendLine("Join my Minecraft server: ${server.name}")
                            appendLine("Version: Minecraft Java ${server.mcVersion} (${server.type.displayName})")
                            appendLine("Java Address: $javaJoin")
                            if (server.bedrockEnabled) {
                                val bedrockJoin = tunnelStatus.bedrockAddress.takeIf { it.isNotBlank() && tunnelStatus.mode != TunnelMode.NONE }
                                    ?: "$lanIp:${server.bedrockPort}"
                                appendLine("Bedrock Cross-Play: $bedrockJoin (Port ${server.bedrockPort})")
                            }
                        }.trim()
                        shareText(context, msg)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.share_server_invite))
                }
            }
        }

        // Telemetry Graphs (last 10 minutes)
        val history = runtime?.telemetryHistory.orEmpty()
        val players = runtime?.onlinePlayers.orEmpty()
        Text(
            stringResource(R.string.live_telemetry_players, players.size),
            style = MaterialTheme.typography.titleMedium
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            TelemetryLineChart(
                title = "CPU",
                currentValueText = "${(runtime?.cpuPercent ?: 0f).toInt()}%",
                values = history.map { it.cpuPercent },
                maxValue = 100f,
                lineColor = Color(0xFF38BDF8),
                modifier = Modifier.weight(1f)
            )
            TelemetryLineChart(
                title = "RAM",
                currentValueText = "${runtime?.ramMb ?: 0} MB",
                values = history.map { it.ramMb.toFloat() },
                maxValue = server.ramMb.toFloat().coerceAtLeast(1024f),
                lineColor = Color(0xFF34D399),
                modifier = Modifier.weight(1f)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            TelemetryLineChart(
                title = "TPS",
                currentValueText = String.format(Locale.US, "%.1f", runtime?.tps ?: 20f),
                values = history.map { it.tps },
                maxValue = 20f,
                lineColor = Color(0xFFA78BFA),
                modifier = Modifier.weight(1f)
            )
            TelemetryLineChart(
                title = stringResource(R.string.battery_temp_label),
                currentValueText = String.format(Locale.US, "%.1f°C", runtime?.batteryTempC ?: 0f),
                values = history.map { it.batteryTempC },
                maxValue = 55f,
                lineColor = Color(0xFFFBBF24),
                modifier = Modifier.weight(1f)
            )
        }
    }

    qrAddress?.let { addr ->
        QrCodeDialog(address = addr, onDismiss = { qrAddress = null })
    }

    if (showPerfModeInfo) {
        AlertDialog(
            onDismissRequest = { showPerfModeInfo = false },
            title = { Text(stringResource(R.string.performance_mode_on_badge)) },
            text = {
                Text(stringResource(R.string.performance_mode_explanation))
            },
            confirmButton = {
                TextButton(onClick = { showPerfModeInfo = false }) { Text(stringResource(R.string.close)) }
            }
        )
    }

    crashDiagnoses?.let { list ->
        AlertDialog(
            onDismissRequest = { crashDiagnoses = null },
            title = { Text(stringResource(R.string.crash_analysis_title)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    list.forEach { diag ->
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                            )
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(diag.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text(diag.cause, style = MaterialTheme.typography.bodySmall)
                                Text(
                                    diag.fix,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                diag.action?.let { act ->
                                    Button(
                                        onClick = { applyCrashFix(act) },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(act.label)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { crashDiagnoses = null }) {
                    Text(stringResource(R.string.close))
                }
            }
        )
    }
}

@Composable
private fun TunnelPhaseBadge(phase: TunnelPhase) {
    val (label, bg, fg) = when (phase) {
        TunnelPhase.IDLE -> Triple("LAN", MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
        TunnelPhase.STARTING -> Triple("Starting", MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
        TunnelPhase.WAITING_FOR_CLAIM -> Triple("Claim", MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
        TunnelPhase.ONLINE -> Triple("Online", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
        TunnelPhase.FAILED -> Triple("Failed", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
    }
    Surface(color = bg, shape = RoundedCornerShape(8.dp)) {
        Text(
            text = label,
            color = fg,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun AddressRow(
    label: String,
    address: String,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onQr: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(address, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        }
        IconButton(onClick = onCopy) {
            Icon(Icons.Default.ContentCopy, contentDescription = stringResource(R.string.copy), modifier = Modifier.size(20.dp))
        }
        IconButton(onClick = onShare) {
            Icon(Icons.Default.Share, contentDescription = stringResource(R.string.share), modifier = Modifier.size(20.dp))
        }
        IconButton(onClick = onQr) {
            Icon(Icons.Default.QrCode2, contentDescription = "QR", modifier = Modifier.size(20.dp))
        }
    }
}
