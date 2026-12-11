package io.github.yassir.freemcserver.ui.screens.create

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import io.github.yassir.freemcserver.app.AppContainer
import io.github.yassir.freemcserver.data.model.PerformancePreset
import io.github.yassir.freemcserver.data.model.ServerTemplate
import io.github.yassir.freemcserver.data.model.ServerType
import io.github.yassir.freemcserver.data.model.TunnelMode
import io.github.yassir.freemcserver.net.ServerSoftwareApi
import io.github.yassir.freemcserver.net.ServerVersionInfo
import io.github.yassir.freemcserver.runtime.RuntimeSources
import io.github.yassir.freemcserver.server.CreateServerRequest
import io.github.yassir.freemcserver.ui.components.ErrorBannerWithCopy
import io.github.yassir.freemcserver.util.NetworkUtils
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CreateServerScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenModpacks: () -> Unit = {},
    onCreated: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val (totalRamMb, maxServerRamMb) = remember { NetworkUtils.getDeviceRamInfo(context) }

    var step by remember { mutableIntStateOf(1) }
    var selectedType by remember { mutableStateOf(ServerType.PAPER) }
    var versions by remember { mutableStateOf<List<ServerVersionInfo>>(emptyList()) }
    var loadingVersions by remember { mutableStateOf(false) }
    var versionError by remember { mutableStateOf<String?>(null) }
    var selectedVersion by remember { mutableStateOf("1.21.4") }
    var customJarUri by remember { mutableStateOf<Uri?>(null) }

    var serverName by remember { mutableStateOf("My World") }
    var selectedTemplate by remember { mutableStateOf(ServerTemplate.SURVIVAL) }
    var ramMb by remember { mutableIntStateOf(2048.coerceAtMost(maxServerRamMb)) }
    var preset by remember { mutableStateOf(PerformancePreset.BALANCED) }
    var performanceMode by remember { mutableStateOf(true) }
    var whitelistEnabled by remember { mutableStateOf(true) }
    var bedrockEnabled by remember { mutableStateOf(false) }
    var tunnelMode by remember { mutableStateOf(TunnelMode.NONE) }

    var installing by remember { mutableStateOf(false) }
    var installStatus by remember { mutableStateOf("") }
    var installProgress by remember { mutableStateOf(-1f) }
    var installError by remember { mutableStateOf<String?>(null) }

    val customJarPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) customJarUri = uri
    }

    val jreImportPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                installing = true
                installError = null
                runCatching {
                    val javaMajor = RuntimeSources.requiredJavaMajor(selectedVersion)
                    container.runtimeManager.importRuntimeFromUri(uri, javaMajor, uri.lastPathSegment) { msg ->
                        installStatus = msg
                    }
                    installStatus = "Java $javaMajor runtime imported! Tap Create to continue."
                }.onFailure { err ->
                    installError = err.message ?: "Failed to import JRE"
                }
                installing = false
            }
        }
    }

    fun loadVersionsFor(type: ServerType) {
        if (type == ServerType.CUSTOM) {
            versions = emptyList()
            selectedVersion = "1.21.4"
            return
        }
        scope.launch {
            loadingVersions = true
            versionError = null
            runCatching {
                ServerSoftwareApi.fetchVersions(type)
            }.onSuccess { list ->
                versions = list
                list.firstOrNull()?.let { selectedVersion = it.version }
            }.onFailure { err ->
                versionError = err.message ?: "Failed to fetch versions"
            }
            loadingVersions = false
        }
    }

    LaunchedEffect(selectedType) {
        if (step == 2) loadVersionsFor(selectedType)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.create_server_step, step)) },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            if (step > 1 && !installing) step-- else if (!installing) onBack()
                        }
                    ) {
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
                when (step) {
                    1 -> {
                        OutlinedButton(
                            onClick = onOpenModpacks,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("create_from_modpack_button")
                        ) {
                            Icon(Icons.Default.Inventory2, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.create_from_modpack))
                        }

                        Text(
                            stringResource(R.string.wizard_choose_type),
                            style = MaterialTheme.typography.titleLarge
                        )
                        ServerType.entries.forEach { type ->
                            val subtitle = when (type) {
                                ServerType.PAPER -> stringResource(R.string.type_paper_desc)
                                ServerType.SPIGOT -> stringResource(R.string.type_spigot_desc)
                                ServerType.PURPUR -> stringResource(R.string.type_purpur_desc)
                                ServerType.FOLIA -> stringResource(R.string.type_folia_desc)
                                ServerType.FABRIC -> stringResource(R.string.type_fabric_desc)
                                ServerType.QUILT -> stringResource(R.string.type_quilt_desc)
                                ServerType.NEOFORGE -> stringResource(R.string.type_neoforge_desc)
                                ServerType.FORGE -> stringResource(R.string.type_forge_desc)
                                ServerType.VANILLA -> stringResource(R.string.type_vanilla_desc)
                                ServerType.VELOCITY -> stringResource(R.string.type_velocity_desc)
                                ServerType.CUSTOM -> stringResource(R.string.type_custom_desc)
                            }
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { selectedType = type }
                                    .testTag("type_${type.name}"),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (selectedType == type) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                    }
                                ),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(type.displayName, style = MaterialTheme.typography.titleMedium)
                                            if (type == ServerType.PAPER) {
                                                Spacer(Modifier.width(8.dp))
                                                AssistChip(onClick = {}, label = { Text(stringResource(R.string.recommended)) })
                                            }
                                        }
                                        Text(
                                            subtitle,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (selectedType == type) {
                                        Icon(Icons.Default.Check, contentDescription = null)
                                    }
                                }
                            }
                        }
                        Button(
                            onClick = {
                                step = 2
                                loadVersionsFor(selectedType)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("wizard_next_1")
                        ) {
                            Text(stringResource(R.string.next))
                        }
                    }

                    2 -> {
                        Text(
                            stringResource(R.string.wizard_choose_version, selectedType.displayName),
                            style = MaterialTheme.typography.titleLarge
                        )
                        if (selectedType == ServerType.CUSTOM) {
                            OutlinedButton(
                                onClick = { customJarPicker.launch(arrayOf("application/java-archive", "*/*")) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.UploadFile, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    customJarUri?.lastPathSegment
                                        ?: stringResource(R.string.pick_custom_jar)
                                )
                            }
                            OutlinedTextField(
                                value = selectedVersion,
                                onValueChange = { selectedVersion = it },
                                label = { Text(stringResource(R.string.minecraft_version_label)) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            if (loadingVersions) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(24.dp),
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    CircularProgressIndicator()
                                }
                            }
                            versionError?.let { err ->
                                ErrorBannerWithCopy(err)
                                OutlinedButton(onClick = { loadVersionsFor(selectedType) }) {
                                    Text(stringResource(R.string.retry))
                                }
                            }
                            versions.take(40).forEach { ver ->
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { selectedVersion = ver.version },
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (selectedVersion == ver.version) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                        }
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier.padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            ver.version,
                                            style = MaterialTheme.typography.titleMedium,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (ver.recommended) {
                                            AssistChip(onClick = {}, label = { Text(stringResource(R.string.recommended)) })
                                        }
                                        if (selectedVersion == ver.version) {
                                            Spacer(Modifier.width(8.dp))
                                            Icon(Icons.Default.Check, contentDescription = null)
                                        }
                                    }
                                }
                            }
                        }
                        Button(
                            onClick = { step = 3 },
                            enabled = selectedType != ServerType.CUSTOM || customJarUri != null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("wizard_next_2")
                        ) {
                            Text(stringResource(R.string.next))
                        }
                    }

                    3 -> {
                        OutlinedTextField(
                            value = serverName,
                            onValueChange = { serverName = it },
                            label = { Text(stringResource(R.string.server_name_label)) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("server_name_input")
                        )

                        Text(stringResource(R.string.template_label), style = MaterialTheme.typography.titleMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ServerTemplate.entries.forEach { t ->
                                FilterChip(
                                    selected = selectedTemplate == t,
                                    onClick = { selectedTemplate = t },
                                    label = { Text(t.label) }
                                )
                            }
                        }

                        Text(
                            stringResource(R.string.ram_allocation_label, ramMb, maxServerRamMb),
                            style = MaterialTheme.typography.titleMedium
                        )
                        Slider(
                            value = ramMb.toFloat(),
                            onValueChange = { ramMb = (it / 256f).roundToInt() * 256 },
                            valueRange = 1024f..maxServerRamMb.toFloat().coerceAtLeast(1024f)
                        )
                        if (ramMb > 4096 && totalRamMb <= 9000) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Default.WarningAmber,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    stringResource(R.string.ram_warning_8gb),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                            }
                        }

                        Text(stringResource(R.string.performance_preset_label), style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PerformancePreset.entries.forEach { p ->
                                FilterChip(
                                    selected = preset == p,
                                    onClick = { preset = p },
                                    label = { Text(p.name) }
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    stringResource(R.string.performance_mode_title),
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    stringResource(R.string.performance_mode_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = performanceMode,
                                onCheckedChange = { performanceMode = it }
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    stringResource(R.string.whitelist_default_title),
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    stringResource(R.string.whitelist_default_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = whitelistEnabled,
                                onCheckedChange = { whitelistEnabled = it }
                            )
                        }

                        Text(stringResource(R.string.public_tunnel_mode), style = MaterialTheme.typography.titleMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TunnelMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = tunnelMode == mode,
                                    onClick = { tunnelMode = mode },
                                    label = { Text(mode.label) }
                                )
                            }
                        }

                        if (selectedType != ServerType.VANILLA && selectedType != ServerType.CUSTOM) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        stringResource(R.string.bedrock_crossplay_title),
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(
                                        stringResource(R.string.bedrock_crossplay_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = bedrockEnabled,
                                    onCheckedChange = { bedrockEnabled = it },
                                    modifier = Modifier.testTag("bedrock_switch")
                                )
                            }
                        }

                        Button(
                            onClick = { step = 4 },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("wizard_next_3")
                        ) {
                            Text(stringResource(R.string.next))
                        }
                    }

                    4 -> {
                        val javaMajor = RuntimeSources.requiredJavaMajor(selectedVersion)
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                            )
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(stringResource(R.string.wizard_summary), style = MaterialTheme.typography.titleLarge)
                                Text("Name: $serverName")
                                Text("Software: ${selectedType.displayName} $selectedVersion")
                                Text("Java Runtime: Java $javaMajor (ARM64)")
                                Text("Template: ${selectedTemplate.label}")
                                Text("RAM: $ramMb MB • Preset: ${preset.label}")
                                Text("Performance Mode: ${if (performanceMode) "ON" else "OFF"}")
                                Text("Whitelist: ${if (whitelistEnabled) "ON (Recommended)" else "OFF"}")
                                Text("Tunnel: ${tunnelMode.label}")
                                Text("Bedrock Cross-Play: ${if (bedrockEnabled) "Geyser + Floodgate" else "Off"}")
                            }
                        }

                        if (installing) {
                            if (installProgress >= 0f) {
                                LinearProgressIndicator(
                                    progress = { installProgress },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                            Text(installStatus, style = MaterialTheme.typography.bodySmall)
                        }

                        installError?.let { err ->
                            ErrorBannerWithCopy(err)
                            OutlinedButton(
                                onClick = { jreImportPicker.launch(arrayOf("*/*")) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.UploadFile, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.import_jre_fallback))
                            }
                        }

                        Button(
                            onClick = {
                                scope.launch {
                                    installing = true
                                    installError = null
                                    val settings = container.prefs.current()
                                    runCatching {
                                        container.serverInstaller.createAndInstall(
                                            CreateServerRequest(
                                                name = serverName,
                                                type = selectedType,
                                                mcVersion = selectedVersion,
                                                template = selectedTemplate,
                                                ramMb = ramMb,
                                                bedrockEnabled = bedrockEnabled,
                                                preset = preset,
                                                performanceMode = performanceMode,
                                                whitelistEnabled = whitelistEnabled,
                                                tunnelMode = tunnelMode,
                                                customJarUri = customJarUri,
                                                eulaAccepted = settings.eulaAccepted
                                            )
                                        ) { msg, pct ->
                                            installStatus = msg
                                            installProgress = pct
                                        }
                                    }.onSuccess { created ->
                                        installing = false
                                        onCreated(created.id)
                                    }.onFailure { err ->
                                        installing = false
                                        installError = err.message ?: "Installation failed"
                                    }
                                }
                            },
                            enabled = !installing,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .testTag("create_server_confirm_button")
                        ) {
                            Text(stringResource(R.string.create_server))
                        }
                    }
                }
            }
        }
    }
}
