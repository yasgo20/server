package io.github.yassir.freemcserver.ui.screens.server

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Update
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import io.github.yassir.freemcserver.app.AppContainer
import io.github.yassir.freemcserver.content.HangarApi
import io.github.yassir.freemcserver.content.HangarProject
import io.github.yassir.freemcserver.content.ModrinthApi
import io.github.yassir.freemcserver.content.ModrinthHit
import io.github.yassir.freemcserver.content.ModrinthVersion
import io.github.yassir.freemcserver.data.db.InstalledContentEntity
import io.github.yassir.freemcserver.data.db.ServerEntity
import io.github.yassir.freemcserver.data.model.ContentKind
import io.github.yassir.freemcserver.data.model.ServerType
import io.github.yassir.freemcserver.ui.components.ErrorBannerWithCopy
import io.github.yassir.freemcserver.ui.components.shareText
import io.github.yassir.freemcserver.util.NetworkUtils
import io.github.yassir.freemcserver.util.ProcStats
import kotlinx.coroutines.launch

@Composable
fun ContentTab(
    server: ServerEntity,
    container: AppContainer,
    onOpenWorldMap: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val allInstalled by container.repo.observeInstalledContent(server.id).collectAsStateWithLifecycle(initialValue = emptyList())
    val installed = remember(allInstalled) {
        allInstalled.filter { it.kind != ContentKind.MOD }
    }

    var sourceTab by remember { mutableIntStateOf(0) } // 0=Modrinth, 1=Hangar, 2=Tools & Installed
    var query by remember { mutableStateOf("") }
    var kind by remember {
        mutableStateOf(if (server.type.supportsPlugins) ContentKind.PLUGIN else ContentKind.DATAPACK)
    }
    var searching by remember { mutableStateOf(false) }
    var modrinthResults by remember { mutableStateOf<List<ModrinthHit>>(emptyList()) }
    var hangarResults by remember { mutableStateOf<List<HangarProject>>(emptyList()) }
    var busyMessage by remember { mutableStateOf<String?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var chunkyOnlyCharging by remember { mutableStateOf(true) }
    val updateHints = remember { mutableStateMapOf<String, ModrinthVersion>() }
    var confirmDelete by remember { mutableStateOf<InstalledContentEntity?>(null) }

    val pluginJarPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                busyMessage = "Importing local .jar..."
                errorMsg = null
                runCatching {
                    container.contentInstaller.importLocalJar(server, uri, ContentKind.PLUGIN)
                }.onFailure { errorMsg = it.message }
                busyMessage = null
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = sourceTab == 0, onClick = { sourceTab = 0 }, label = { Text("Modrinth") })
            if (server.type == ServerType.PAPER || server.type == ServerType.SPIGOT ||
                server.type == ServerType.PURPUR || server.type == ServerType.FOLIA
            ) {
                FilterChip(selected = sourceTab == 1, onClick = { sourceTab = 1 }, label = { Text("Hangar") })
            }
            FilterChip(
                selected = sourceTab == 2,
                onClick = { sourceTab = 2 },
                label = { Text("Addons (${installed.size})") }
            )
        }

        busyMessage?.let {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(it, style = MaterialTheme.typography.bodySmall)
        }
        errorMsg?.let { ErrorBannerWithCopy(it) { errorMsg = null } }

        when (sourceTab) {
            0 -> {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val kinds = if (server.type.supportsPlugins) {
                        listOf(ContentKind.PLUGIN, ContentKind.DATAPACK)
                    } else {
                        listOf(ContentKind.DATAPACK)
                    }
                    kinds.forEach { k ->
                        FilterChip(selected = kind == k, onClick = { kind = k }, label = { Text(k.name) })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text(stringResource(R.string.search_modrinth_hint)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            scope.launch {
                                searching = true
                                errorMsg = null
                                runCatching {
                                    ModrinthApi.search(query, server.type, server.mcVersion, kind)
                                }.onSuccess { modrinthResults = it }
                                    .onFailure { errorMsg = it.message }
                                searching = false
                            }
                        }
                    ) {
                        Icon(Icons.Default.Search, contentDescription = null)
                    }
                }
                if (searching) CircularProgressIndicator()
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(modrinthResults, key = { it.projectId }) { hit ->
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                            )
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(hit.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        hit.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 2,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        scope.launch {
                                            errorMsg = null
                                            busyMessage = "Installing ${hit.title}..."
                                            runCatching {
                                                container.contentInstaller.installFromModrinth(
                                                    server, hit.projectId, hit.title, kind
                                                ) { busyMessage = it }
                                            }.onFailure { errorMsg = it.message }
                                            busyMessage = null
                                        }
                                    }
                                ) {
                                    Icon(Icons.Default.Download, contentDescription = "Install")
                                }
                            }
                        }
                    }
                }
            }

            1 -> {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text(stringResource(R.string.search_hangar_hint)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            scope.launch {
                                searching = true
                                errorMsg = null
                                runCatching {
                                    HangarApi.searchPaperPlugins(query)
                                }.onSuccess { hangarResults = it }
                                    .onFailure { errorMsg = it.message }
                                searching = false
                            }
                        }
                    ) {
                        Icon(Icons.Default.Search, contentDescription = null)
                    }
                }
                if (searching) CircularProgressIndicator()
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(hangarResults, key = { it.namespace.slug }) { proj ->
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                            )
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(proj.name, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        proj.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 2,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        scope.launch {
                                            errorMsg = null
                                            busyMessage = "Installing ${proj.name}..."
                                            runCatching {
                                                container.contentInstaller.installFromHangar(
                                                    server, proj.namespace.slug, proj.name
                                                ) { busyMessage = it }
                                            }.onFailure { errorMsg = it.message }
                                            busyMessage = null
                                        }
                                    }
                                ) {
                                    Icon(Icons.Default.Download, contentDescription = "Install")
                                }
                            }
                        }
                    }
                }
            }

            else -> {
                val lanIp = remember { NetworkUtils.getLocalIpv4Address() }
                val blueMapUrl = "http://$lanIp:8100"

                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                            )
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("One-Tap Server Addons", style = MaterialTheme.typography.titleMedium)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = {
                                            scope.launch {
                                                errorMsg = null
                                                busyMessage = "Installing Geyser + Floodgate..."
                                                runCatching {
                                                    container.contentInstaller.installGeyserAndFloodgate(server) { busyMessage = it }
                                                    container.repo.updateServer(server.copy(bedrockEnabled = true))
                                                }.onFailure { errorMsg = it.message }
                                                busyMessage = null
                                            }
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) { Text("Geyser + Floodgate") }
                                    OutlinedButton(
                                        onClick = { pluginJarPicker.launch(arrayOf("application/java-archive", "*/*")) },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Default.UploadFile, contentDescription = null)
                                        Spacer(Modifier.width(4.dp))
                                        Text("Import .jar")
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = {
                                            scope.launch {
                                                errorMsg = null
                                                busyMessage = "Installing Chunky..."
                                                runCatching {
                                                    container.contentInstaller.installChunky(server) { busyMessage = it }
                                                }.onFailure { errorMsg = it.message }
                                                busyMessage = null
                                            }
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) { Text("Install Chunky") }
                                    OutlinedButton(
                                        onClick = {
                                            scope.launch {
                                                errorMsg = null
                                                busyMessage = "Installing BlueMap..."
                                                runCatching {
                                                    container.contentInstaller.installBlueMap(server) { busyMessage = it }
                                                }.onFailure { errorMsg = it.message }
                                                busyMessage = null
                                            }
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) { Text("Install BlueMap") }
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text("Chunky while charging only", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                    Switch(checked = chunkyOnlyCharging, onCheckedChange = { chunkyOnlyCharging = it })
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = {
                                            scope.launch {
                                                if (chunkyOnlyCharging && !ProcStats.isCharging(context)) {
                                                    errorMsg = "Plug in charger before starting Chunky (or disable 'charging only')."
                                                } else {
                                                    container.processManager.sendCommand(server.id, "chunky radius 1000")
                                                    container.processManager.sendCommand(server.id, "chunky start")
                                                }
                                            }
                                        }
                                    ) { Text("Start Chunky") }
                                    OutlinedButton(
                                        onClick = {
                                            scope.launch { container.processManager.sendCommand(server.id, "chunky pause") }
                                        }
                                    ) { Text("Pause Chunky") }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("BlueMap: $blueMapUrl", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                    IconButton(onClick = onOpenWorldMap) {
                                        Icon(Icons.Default.Map, contentDescription = stringResource(R.string.world_map_title))
                                    }
                                    IconButton(onClick = {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(blueMapUrl)))
                                    }) { Icon(Icons.Default.OpenInNew, contentDescription = "Open BlueMap") }
                                    IconButton(onClick = { shareText(context, blueMapUrl) }) {
                                        Icon(Icons.Default.Share, contentDescription = "Share BlueMap")
                                    }
                                }
                            }
                        }
                    }

                    item {
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    val updates = container.contentInstaller.findAvailableUpdates(server)
                                    updateHints.clear()
                                    updates.forEach { updateHints[it.installed.id] = it.latestVersion }
                                    Toast.makeText(
                                        context,
                                        if (updates.isEmpty()) "All plugins are up to date" else "${updates.size} update(s) available",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Update, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.check_updates))
                        }
                    }

                    items(installed, key = { it.id }) { item ->
                        val newer = updateHints[item.id]
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                            )
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.displayName, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "${item.kind.name} • ${item.fileName} • ${if (item.enabled) "Enabled" else "Disabled"}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    newer?.let { nv ->
                                        TextButton(
                                            onClick = {
                                                scope.launch {
                                                    busyMessage = "Backing up & updating ${item.displayName}..."
                                                    runCatching {
                                                        container.contentInstaller.applyContentUpdate(server, item, nv) {
                                                            busyMessage = it
                                                        }
                                                        updateHints.remove(item.id)
                                                    }.onFailure { errorMsg = it.message }
                                                    busyMessage = null
                                                }
                                            },
                                            contentPadding = PaddingValues(0.dp)
                                        ) {
                                            Text("Update to ${nv.versionNumber}")
                                        }
                                    }
                                }
                                Switch(
                                    checked = item.enabled,
                                    onCheckedChange = {
                                        scope.launch { container.contentInstaller.toggleContentEnabled(server, item) }
                                    }
                                )
                                IconButton(onClick = { confirmDelete = item }) {
                                    Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.remove))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    confirmDelete?.let { item ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text(stringResource(R.string.remove)) },
            text = { Text("Delete ${item.displayName} (${item.fileName})?") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDelete = null
                        scope.launch { container.contentInstaller.removeContent(server, item) }
                    }
                ) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = null }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}
