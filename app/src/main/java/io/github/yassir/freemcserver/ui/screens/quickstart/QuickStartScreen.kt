package io.github.yassir.freemcserver.ui.screens.quickstart

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import io.github.yassir.freemcserver.app.AppContainer
import io.github.yassir.freemcserver.data.db.ServerEntity
import io.github.yassir.freemcserver.data.model.PerformancePreset
import io.github.yassir.freemcserver.data.model.ServerState
import io.github.yassir.freemcserver.data.model.ServerTemplate
import io.github.yassir.freemcserver.data.model.ServerType
import io.github.yassir.freemcserver.data.prefs.UserSettings
import io.github.yassir.freemcserver.net.ServerSoftwareApi
import io.github.yassir.freemcserver.server.CreateServerRequest
import io.github.yassir.freemcserver.service.ServerService
import io.github.yassir.freemcserver.ui.components.ErrorBannerWithCopy
import io.github.yassir.freemcserver.ui.components.QrCodeDialog
import io.github.yassir.freemcserver.ui.components.copyToClipboard
import io.github.yassir.freemcserver.ui.components.shareText
import io.github.yassir.freemcserver.util.NetworkUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickStartScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenServer: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by container.prefs.settingsFlow.collectAsStateWithLifecycle(initialValue = UserSettings())
    val runtimes by container.processManager.runtimes.collectAsStateWithLifecycle()
    val tunnelStatus by container.tunnelManager.status.collectAsStateWithLifecycle()

    val (_, maxServerRamMb) = remember { NetworkUtils.getDeviceRamInfo(context) }
    val smartRamMb = remember(maxServerRamMb) {
        maxServerRamMb.coerceIn(1536, 3072)
    }
    var localEulaChecked by remember(settings.eulaAccepted) { mutableStateOf(settings.eulaAccepted) }
    var runningJob by remember { mutableStateOf<Job?>(null) }
    var currentStep by remember { mutableStateOf(0) } // 0=idle, 1=resolve/download, 2=booting, 3=ready
    var progressText by remember { mutableStateOf("") }
    var progressFraction by remember { mutableStateOf(-1f) }
    var createdServer by remember { mutableStateOf<ServerEntity?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var qrAddress by remember { mutableStateOf<String?>(null) }

    val lanIp = remember { NetworkUtils.getLocalIpv4Address() }
    val activeRuntime = createdServer?.let { runtimes[it.id] }
    val isReady = createdServer != null && activeRuntime?.state == ServerState.RUNNING

    fun launchQuickStart() {
        runningJob?.cancel()
        runningJob = scope.launch {
            try {
                errorMsg = null
                currentStep = 1
                progressFraction = -1f
                progressText = "Checking latest stable Paper version..."

                if (localEulaChecked && !settings.eulaAccepted) {
                    container.prefs.setEulaAccepted(true)
                }

                val versions = ServerSoftwareApi.fetchVersions(ServerType.PAPER)
                val latestStable = versions.firstOrNull { it.recommended }?.version
                    ?: versions.firstOrNull()?.version
                    ?: "1.21.4"

                val entity = container.serverInstaller.createAndInstall(
                    CreateServerRequest(
                        name = "Quick Survival",
                        type = ServerType.PAPER,
                        mcVersion = latestStable,
                        template = ServerTemplate.SURVIVAL,
                        ramMb = smartRamMb,
                        bedrockEnabled = false,
                        preset = PerformancePreset.BALANCED,
                        performanceMode = true,
                        whitelistEnabled = true,
                        tunnelMode = settings.defaultTunnel,
                        eulaAccepted = true
                    )
                ) { msg, pct ->
                    progressText = msg
                    progressFraction = pct
                }

                createdServer = entity
                currentStep = 2
                progressText = "Starting ${entity.name} (${entity.mcVersion})..."
                progressFraction = -1f
                ServerService.startServer(context, entity.id)
            } catch (_: CancellationException) {
                progressText = "Quick start cancelled."
                currentStep = 0
            } catch (t: Throwable) {
                errorMsg = t.message ?: "Quick start failed"
                currentStep = 0
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.quick_start_title)) },
                navigationIcon = {
                    IconButton(onClick = {
                        runningJob?.cancel()
                        onBack()
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier.widthIn(max = 600.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                errorMsg?.let { ErrorBannerWithCopy(it) { errorMsg = null } }

                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("One-Tap Server Configuration", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("• Software: Paper (latest stable)")
                        Text("• Preset: Balanced + Performance Mode ON")
                        Text("• RAM: $smartRamMb MB (sized for your phone)")
                        Text("• Whitelist: ON by default")
                        Text("• Tunnel: ${settings.defaultTunnel.label}")
                        if (!settings.eulaAccepted) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = localEulaChecked, onCheckedChange = { localEulaChecked = it })
                                Text("I agree to the Minecraft EULA (aka.ms/MinecraftEULA)", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }

                if (currentStep == 0 && createdServer == null) {
                    Button(
                        enabled = settings.eulaAccepted || localEulaChecked,
                        onClick = { launchQuickStart() },
                        modifier = Modifier.fillMaxWidth().height(54.dp).testTag("quick_start_go_button")
                    ) {
                        Icon(Icons.Default.FlashOn, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.quick_start_launch))
                    }
                } else {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                        )
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            StepRow("1. Download Java & Paper", done = currentStep >= 2, active = currentStep == 1)
                            StepRow("2. Start server & tunnel", done = isReady, active = currentStep >= 2 && !isReady)
                            StepRow("3. Ready to join!", done = isReady, active = false)

                            if (!isReady) {
                                if (progressFraction >= 0f) {
                                    LinearProgressIndicator(progress = { progressFraction }, modifier = Modifier.fillMaxWidth())
                                } else {
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                }
                                Text(
                                    if (currentStep == 2) {
                                        activeRuntime?.logs?.lastOrNull() ?: progressText
                                    } else progressText,
                                    style = MaterialTheme.typography.bodySmall
                                )
                                OutlinedButton(
                                    onClick = {
                                        runningJob?.cancel()
                                        createdServer?.let { ServerService.stopServer(context, it.id) }
                                        currentStep = 0
                                    },
                                    modifier = Modifier.fillMaxWidth().testTag("quick_start_cancel_button")
                                ) {
                                    Text(stringResource(R.string.cancel))
                                }
                            }
                        }
                    }
                }

                createdServer?.let { srv ->
                    val joinAddress = tunnelStatus.publicAddress.takeIf { it.isNotBlank() && tunnelStatus.serverId == srv.id }
                        ?: "$lanIp:${srv.port}"
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Join Address", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(joinAddress, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                            if (tunnelStatus.statusMessage.isNotBlank()) {
                                Text(tunnelStatus.statusMessage, style = MaterialTheme.typography.bodySmall)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(
                                    onClick = { copyToClipboard(context, "Join Address", joinAddress) },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = null)
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(R.string.copy))
                                }
                                OutlinedButton(
                                    onClick = {
                                        shareText(
                                            context,
                                            "Join my Minecraft server '${srv.name}' (${srv.type.displayName} ${srv.mcVersion}) at $joinAddress"
                                        )
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.Share, contentDescription = null)
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(R.string.share))
                                }
                                OutlinedButton(onClick = { qrAddress = joinAddress }) {
                                    Icon(Icons.Default.QrCode2, contentDescription = "QR")
                                }
                            }
                            Button(
                                onClick = { onOpenServer(srv.id) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Open Server Console & Settings")
                            }
                        }
                    }
                }
            }
        }
    }

    qrAddress?.let { addr ->
        QrCodeDialog(address = addr, onDismiss = { qrAddress = null })
    }
}

@Composable
private fun StepRow(label: String, done: Boolean, active: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            Icons.Default.CheckCircle,
            contentDescription = null,
            tint = when {
                done -> MaterialTheme.colorScheme.primary
                active -> MaterialTheme.colorScheme.tertiary
                else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
            }
        )
        Spacer(Modifier.width(8.dp))
        Text(
            label,
            fontWeight = if (active || done) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}
