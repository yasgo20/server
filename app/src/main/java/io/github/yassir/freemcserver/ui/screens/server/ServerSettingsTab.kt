package io.github.yassir.freemcserver.ui.screens.server

import android.widget.Toast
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.dp
import com.example.R
import io.github.yassir.freemcserver.app.AppContainer
import io.github.yassir.freemcserver.data.db.ServerEntity
import io.github.yassir.freemcserver.data.model.PerformancePreset
import io.github.yassir.freemcserver.data.model.ServerType
import io.github.yassir.freemcserver.data.model.TunnelMode
import io.github.yassir.freemcserver.net.ServerSoftwareApi
import io.github.yassir.freemcserver.server.ServerPropertiesManager
import io.github.yassir.freemcserver.server.UpgradeCompatibilityReport
import io.github.yassir.freemcserver.service.ServerService
import io.github.yassir.freemcserver.ui.components.ErrorBannerWithCopy
import io.github.yassir.freemcserver.util.NetworkUtils
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ServerSettingsTab(
    server: ServerEntity,
    container: AppContainer,
    onDeleted: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val (_, maxServerRamMb) = remember { NetworkUtils.getDeviceRamInfo(context) }

    var name by remember(server.id) { mutableStateOf(server.name) }
    var ramMb by remember(server.id) { mutableIntStateOf(server.ramMb) }
    var javaMajor by remember(server.id) { mutableIntStateOf(server.javaMajor) }
    var preset by remember(server.id) { mutableStateOf(server.preset) }
    var performanceMode by remember(server.id) { mutableStateOf(server.performanceMode) }
    var whitelistEnabled by remember(server.id) { mutableStateOf(server.whitelistEnabled) }
    var autoRestart by remember(server.id) { mutableStateOf(server.autoRestart) }
    var bedrockEnabled by remember(server.id) { mutableStateOf(server.bedrockEnabled) }
    var tunnelMode by remember(server.id) { mutableStateOf(server.tunnelMode) }

    var showDeleteDialog by remember { mutableStateOf(false) }
    var deleteConfirmName by remember { mutableStateOf("") }

    var showUpgradeDialog by remember { mutableStateOf(false) }
    var availableVersions by remember { mutableStateOf<List<String>>(emptyList()) }
    var selectedUpgradeVersion by remember { mutableStateOf("") }
    var compatReport by remember { mutableStateOf<UpgradeCompatibilityReport?>(null) }
    var upgradeStatus by remember { mutableStateOf<String?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        errorMsg?.let { ErrorBannerWithCopy(it) { errorMsg = null } }
        upgradeStatus?.let {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(it, style = MaterialTheme.typography.bodySmall)
        }

        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text(stringResource(R.string.server_name_label)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Text(stringResource(R.string.ram_allocation_label, ramMb, maxServerRamMb), style = MaterialTheme.typography.titleSmall)
        Slider(
            value = ramMb.toFloat().coerceIn(1024f, maxServerRamMb.toFloat().coerceAtLeast(1024f)),
            onValueChange = { ramMb = (it / 256f).roundToInt() * 256 },
            valueRange = 1024f..maxServerRamMb.toFloat().coerceAtLeast(1024f)
        )

        Text("Java Runtime Override", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(8, 17, 21).forEach { j ->
                FilterChip(selected = javaMajor == j, onClick = { javaMajor = j }, label = { Text("Java $j") })
            }
        }

        Text("Performance Preset", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PerformancePreset.entries.forEach { p ->
                FilterChip(selected = preset == p, onClick = { preset = p }, label = { Text(p.name) })
            }
        }

        Text("Tunnel Mode", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TunnelMode.entries.forEach { m ->
                FilterChip(selected = tunnelMode == m, onClick = { tunnelMode = m }, label = { Text(m.label) })
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.performance_mode_title))
                Text(
                    stringResource(R.string.performance_mode_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = performanceMode, onCheckedChange = { performanceMode = it })
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.whitelist_default_title))
                Text(
                    stringResource(R.string.whitelist_default_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = whitelistEnabled, onCheckedChange = { whitelistEnabled = it })
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text("Auto-restart on crash (max 3 in 10m)", modifier = Modifier.weight(1f))
            Switch(checked = autoRestart, onCheckedChange = { autoRestart = it })
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text("Bedrock Cross-Play (Geyser)", modifier = Modifier.weight(1f))
            Switch(checked = bedrockEnabled, onCheckedChange = { bedrockEnabled = it })
        }

        Button(
            onClick = {
                scope.launch {
                    val updated = server.copy(
                        name = name.trim().ifBlank { server.name },
                        ramMb = ramMb,
                        javaMajor = javaMajor,
                        preset = preset,
                        performanceMode = performanceMode,
                        whitelistEnabled = whitelistEnabled,
                        autoRestart = autoRestart,
                        bedrockEnabled = bedrockEnabled,
                        tunnelMode = tunnelMode
                    )
                    container.repo.updateServer(updated)
                    val dir = File(server.folderPath)
                    val props = ServerPropertiesManager.readProperties(dir)
                    props["white-list"] = if (whitelistEnabled) "true" else "false"
                    ServerPropertiesManager.writeProperties(dir, props)
                    if (performanceMode) {
                        ServerPropertiesManager.applyPerformanceConfigs(dir, updated)
                    }
                    Toast.makeText(context, "Settings saved", Toast.LENGTH_SHORT).show()
                }
            },
            modifier = Modifier.fillMaxWidth().height(50.dp)
        ) {
            Icon(Icons.Default.Save, contentDescription = null)
            Text(" " + stringResource(R.string.save))
        }

        if (server.type != ServerType.CUSTOM) {
            OutlinedButton(
                onClick = {
                    scope.launch {
                        errorMsg = null
                        runCatching {
                            ServerSoftwareApi.fetchVersions(server.type).map { it.version }
                        }.onSuccess { vers ->
                            availableVersions = vers.take(15)
                            selectedUpgradeVersion = availableVersions.firstOrNull().orEmpty()
                            compatReport = null
                            showUpgradeDialog = true
                        }.onFailure { errorMsg = it.message }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.SystemUpdateAlt, contentDescription = null)
                Text(" " + stringResource(R.string.upgrade_wizard))
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f))
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Danger Zone", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
                Button(
                    onClick = {
                        deleteConfirmName = ""
                        showDeleteDialog = true
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.DeleteForever, contentDescription = null)
                    Text(" " + stringResource(R.string.delete_server))
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text(stringResource(R.string.delete_server)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.delete_server_confirm_prompt, server.name))
                    OutlinedTextField(
                        value = deleteConfirmName,
                        onValueChange = { deleteConfirmName = it },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = deleteConfirmName == server.name,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        showDeleteDialog = false
                        ServerService.forceKill(context, server.id)
                        scope.launch {
                            container.repo.deleteServer(server)
                            onDeleted()
                        }
                    }
                ) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { showDeleteDialog = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }

    if (showUpgradeDialog) {
        AlertDialog(
            onDismissRequest = { showUpgradeDialog = false },
            title = { Text(stringResource(R.string.upgrade_wizard)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Current: ${server.mcVersion}")
                    availableVersions.take(6).forEach { ver ->
                        FilterChip(
                            selected = selectedUpgradeVersion == ver,
                            onClick = {
                                selectedUpgradeVersion = ver
                                compatReport = null
                            },
                            label = { Text(ver) }
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                compatReport = container.upgradeManager.checkCompatibility(server, selectedUpgradeVersion)
                            }
                        }
                    ) { Text("Check Mod/Plugin Compatibility") }

                    compatReport?.let { rep ->
                        Text("Compatible: ${rep.compatible.size}")
                        if (rep.incompatible.isNotEmpty()) {
                            Text(
                                "Incompatible on ${rep.targetVersion}: " +
                                    rep.incompatible.joinToString { it.displayName },
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = selectedUpgradeVersion.isNotBlank(),
                    onClick = {
                        val targetVer = selectedUpgradeVersion
                        showUpgradeDialog = false
                        scope.launch {
                            errorMsg = null
                            runCatching {
                                ServerService.stopServer(context, server.id)
                                container.upgradeManager.performUpgrade(server, targetVer) {
                                    upgradeStatus = it
                                }
                            }.onFailure { errorMsg = it.message }
                            upgradeStatus = null
                        }
                    }
                ) { Text("Backup & Upgrade") }
            },
            dismissButton = { TextButton(onClick = { showUpgradeDialog = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }
}
