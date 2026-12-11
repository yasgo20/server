package io.github.yassir.freemcserver.ui.screens.settings

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import io.github.yassir.freemcserver.app.AppContainer
import io.github.yassir.freemcserver.data.model.AppLanguage
import io.github.yassir.freemcserver.data.model.AppThemeMode
import io.github.yassir.freemcserver.data.prefs.UserSettings
import io.github.yassir.freemcserver.ui.components.ErrorBannerWithCopy
import io.github.yassir.freemcserver.util.CryptoStore
import io.github.yassir.freemcserver.util.NetworkUtils
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlobalSettingsScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onServerImported: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by container.prefs.settingsFlow.collectAsStateWithLifecycle(initialValue = UserSettings())

    var webPort by remember(settings.webDashboardPort) { mutableStateOf(settings.webDashboardPort.toString()) }
    var webPassword by remember { mutableStateOf("") }
    var discordWebhook by remember(settings.discordWebhookUrl) { mutableStateOf(settings.discordWebhookUrl) }
    var hotTemp by remember(settings.hotTempC) { mutableStateOf(settings.hotTempC.toString()) }
    var coolTemp by remember(settings.coolTempC) { mutableStateOf(settings.coolTempC.toString()) }
    var frpConfig by remember(settings.frpConfig) { mutableStateOf(settings.frpConfig) }

    var runtimeStatus by remember { mutableStateOf<String?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var selectedJreImportMajor by remember { mutableIntStateOf(21) }
    var installedRuntimes by remember { mutableStateOf(container.runtimeManager.installedMajors()) }
    var showAbout by remember { mutableStateOf(false) }

    val jrePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                runtimeStatus = "Importing Java $selectedJreImportMajor..."
                errorMsg = null
                runCatching {
                    container.runtimeManager.importRuntimeFromUri(
                        uri,
                        selectedJreImportMajor,
                        uri.lastPathSegment
                    ) { runtimeStatus = it }
                    installedRuntimes = container.runtimeManager.installedMajors()
                }.onFailure { errorMsg = it.message }
                runtimeStatus = null
            }
        }
    }

    val safFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            scope.launch { container.prefs.setSafBackupTreeUri(uri.toString()) }
        }
    }

    val migrationImportPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                runtimeStatus = "Importing migration bundle..."
                errorMsg = null
                runCatching {
                    container.backupManager.importMigrationBundle(uri)
                }.onSuccess { imported ->
                    runtimeStatus = null
                    onServerImported(imported.id)
                }.onFailure {
                    runtimeStatus = null
                    errorMsg = it.message
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.global_settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    IconButton(onClick = { showAbout = true }) {
                        Icon(Icons.Default.Info, contentDescription = stringResource(R.string.about_title))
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
                modifier = Modifier.widthIn(max = 640.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                runtimeStatus?.let {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(it, style = MaterialTheme.typography.bodySmall)
                }
                errorMsg?.let { ErrorBannerWithCopy(it) { errorMsg = null } }

                // Appearance & Language
                SectionCard(stringResource(R.string.settings_appearance)) {
                    Text("Theme", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = settings.theme == mode,
                                onClick = { scope.launch { container.prefs.setTheme(mode) } },
                                label = { Text(mode.name) }
                            )
                        }
                    }
                    Text("Language", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AppLanguage.entries.forEach { lang ->
                            FilterChip(
                                selected = settings.language == lang,
                                onClick = { scope.launch { container.prefs.setLanguage(lang) } },
                                label = { Text(lang.label) }
                            )
                        }
                    }
                    Text("Max Parallel Servers", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1, 2, 3).forEach { count ->
                            FilterChip(
                                selected = settings.maxParallelServers == count,
                                onClick = { scope.launch { container.prefs.setMaxParallelServers(count) } },
                                label = { Text("$count") }
                            )
                        }
                    }
                }

                // Java Runtimes
                SectionCard("ARM64 Java Runtimes") {
                    listOf(21, 17, 8).forEach { major ->
                        val installed = major in installedRuntimes
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text(
                                "Java $major — ${if (installed) "Installed" else "Not installed"}",
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            IconButton(
                                onClick = {
                                    scope.launch {
                                        runtimeStatus = "Downloading Java $major..."
                                        errorMsg = null
                                        runCatching {
                                            container.runtimeManager.ensureRuntime(major) { msg, _ ->
                                                runtimeStatus = msg
                                            }
                                            installedRuntimes = container.runtimeManager.installedMajors()
                                        }.onFailure { errorMsg = it.message }
                                        runtimeStatus = null
                                    }
                                }
                            ) { Icon(Icons.Default.Download, contentDescription = "Download Java $major") }
                            IconButton(
                                onClick = {
                                    selectedJreImportMajor = major
                                    jrePicker.launch(arrayOf("*/*"))
                                }
                            ) { Icon(Icons.Default.UploadFile, contentDescription = "Import Java $major") }
                        }
                    }
                }

                // Web Dashboard & Public Status Page
                SectionCard("Web Dashboard (Ktor CIO)") {
                    val lanIp = remember { NetworkUtils.getLocalIpv4Address() }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Enable LAN Web Dashboard", style = MaterialTheme.typography.titleSmall)
                            Text("http://$lanIp:${settings.webDashboardPort}", style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(
                            checked = settings.webDashboardEnabled,
                            onCheckedChange = { enabled ->
                                scope.launch {
                                    val p = webPort.toIntOrNull()?.coerceIn(1024, 65535) ?: 8080
                                    container.prefs.setWebDashboard(enabled, p)
                                }
                            }
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.status_page_toggle_title), style = MaterialTheme.typography.titleSmall)
                            Text(
                                "http://$lanIp:${settings.webDashboardPort}/status",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Switch(
                            checked = settings.statusPageEnabled,
                            onCheckedChange = { enabled ->
                                scope.launch {
                                    container.prefs.setStatusPageEnabled(enabled)
                                }
                            }
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.WarningAmber, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            stringResource(R.string.status_page_warning),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    OutlinedTextField(
                        value = webPort,
                        onValueChange = { webPort = it.filter { c -> c.isDigit() } },
                        label = { Text("Dashboard Port") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = webPassword,
                        onValueChange = { webPassword = it },
                        label = { Text("New Dashboard Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            scope.launch {
                                val p = webPort.toIntOrNull()?.coerceIn(1024, 65535) ?: 8080
                                val hash = if (webPassword.isNotBlank()) CryptoStore.hashPassword(webPassword) else null
                                container.prefs.setWebDashboard(settings.webDashboardEnabled, p, hash)
                                webPassword = ""
                                Toast.makeText(context, "Dashboard settings saved", Toast.LENGTH_SHORT).show()
                            }
                        }
                    ) { Text(stringResource(R.string.save)) }
                }

                // Thermal Governor
                SectionCard("Thermal Governor") {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("Auto-throttle view distance when hot", modifier = Modifier.weight(1f))
                        Switch(
                            checked = settings.thermalGovernorEnabled,
                            onCheckedChange = { en ->
                                scope.launch {
                                    container.prefs.setThermalThresholds(en, settings.hotTempC, settings.coolTempC)
                                }
                            }
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = hotTemp,
                            onValueChange = { hotTemp = it.filter { c -> c.isDigit() } },
                            label = { Text("Hot °C (default 42)") },
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = coolTemp,
                            onValueChange = { coolTemp = it.filter { c -> c.isDigit() } },
                            label = { Text("Cool °C (default 38)") },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                container.prefs.setThermalThresholds(
                                    settings.thermalGovernorEnabled,
                                    hotTemp.toIntOrNull() ?: 42,
                                    coolTemp.toIntOrNull() ?: 38
                                )
                                Toast.makeText(context, "Thermal thresholds saved", Toast.LENGTH_SHORT).show()
                            }
                        }
                    ) { Text(stringResource(R.string.save)) }
                }

                // Tunnels (frp & playit.gg)
                SectionCard(stringResource(R.string.tunnels_frp_section)) {
                    Text(
                        stringResource(R.string.tunnels_keystore_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = frpConfig,
                        onValueChange = { frpConfig = it },
                        label = { Text("frpc.toml") },
                        minLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                container.prefs.setFrpConfig(frpConfig)
                                Toast.makeText(context, "frp config saved", Toast.LENGTH_SHORT).show()
                            }
                        }
                    ) { Text(stringResource(R.string.save)) }
                }

                // Discord Webhook & SAF Backups & Migration
                SectionCard("Webhooks, SAF Backups & Migration") {
                    OutlinedTextField(
                        value = discordWebhook,
                        onValueChange = { discordWebhook = it },
                        label = { Text("Discord Webhook URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                container.prefs.setDiscordWebhookUrl(discordWebhook)
                                Toast.makeText(context, "Webhook saved", Toast.LENGTH_SHORT).show()
                            }
                        }
                    ) { Text("Save Webhook") }

                    OutlinedButton(
                        onClick = { safFolderPicker.launch(null) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (settings.safBackupTreeUri.isBlank()) "Pick SAF Backup Folder (Drive / SD / USB)"
                            else "Change SAF Backup Folder"
                        )
                    }

                    OutlinedButton(
                        onClick = { migrationImportPicker.launch(arrayOf("application/zip", "*/*")) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.UploadFile, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.import_migration_bundle))
                    }
                }

                OutlinedButton(
                    onClick = { showAbout = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Info, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.about_title))
                }

                Spacer(Modifier.height(24.dp))
            }
        }
    }

    if (showAbout) {
        AlertDialog(
            onDismissRequest = { showAbout = false },
            title = { Text("BlockHost v${BuildConfig.VERSION_NAME}") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        stringResource(R.string.legal_disclaimer),
                        fontWeight = FontWeight.Bold
                    )
                    Text("License: GNU General Public License v3.0 (GPL-3.0). 100% free, zero ads, zero tracking.")
                    Text("Server software is downloaded directly from PaperMC, Folia, Purpur, FabricMC, QuiltMC, NeoForged, Minecraft Forge, Mojang, and GeyserMC only after EULA acceptance.")
                    Text("Third-Party Open Source Libraries:", fontWeight = FontWeight.SemiBold)
                    Text(
                        "• Jetpack Compose, Room, DataStore, Navigation, WorkManager (Apache 2.0)\n" +
                            "• Kotlin Coroutines & kotlinx.serialization (Apache 2.0)\n" +
                            "• OkHttp & Coil Compose (Apache 2.0)\n" +
                            "• Ktor CIO & WebSockets (Apache 2.0)\n" +
                            "• Apache Commons Compress (Apache 2.0)\n" +
                            "• XZ for Java / org.tukaani (Public Domain)\n" +
                            "• ZXing Core (Apache 2.0)\n" +
                            "• AngelAuraMC / PojavLauncher android-openjdk-build-multiarch (GPL-2.0 w/ Classpath Exception)",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showAbout = false }) { Text(stringResource(R.string.close)) }
            }
        )
    }
}

@Composable
private fun SectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            content()
        }
    }
}
