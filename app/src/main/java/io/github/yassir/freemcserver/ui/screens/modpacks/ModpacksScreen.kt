package io.github.yassir.freemcserver.ui.screens.modpacks

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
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
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import io.github.yassir.freemcserver.app.AppContainer
import io.github.yassir.freemcserver.content.ModpackInstallSummary
import io.github.yassir.freemcserver.content.ModpackManager
import io.github.yassir.freemcserver.content.ModpackProgress
import io.github.yassir.freemcserver.content.ModrinthApi
import io.github.yassir.freemcserver.content.ModrinthHit
import io.github.yassir.freemcserver.content.ModrinthSort
import io.github.yassir.freemcserver.data.model.ContentKind
import io.github.yassir.freemcserver.data.model.ServerType
import io.github.yassir.freemcserver.data.prefs.UserSettings
import io.github.yassir.freemcserver.ui.components.ErrorBannerWithCopy
import io.github.yassir.freemcserver.util.NetworkUtils
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val MODPACK_CATEGORIES = listOf("optimization", "adventure", "lightweight", "magic", "technology", "kitchen-sink")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModpacksScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onServerCreated: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by container.prefs.settingsFlow.collectAsStateWithLifecycle(initialValue = UserSettings())
    val (_, maxPhoneRam) = remember { NetworkUtils.getDeviceRamInfo(context) }

    var query by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf(ModrinthSort.DOWNLOADS) }
    var selectedCategory by remember { mutableStateOf<String?>(null) }
    var searching by remember { mutableStateOf(false) }
    var hits by remember { mutableStateOf<List<ModrinthHit>>(emptyList()) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    var installProgress by remember { mutableStateOf<ModpackProgress?>(null) }
    var installSummary by remember { mutableStateOf<ModpackInstallSummary?>(null) }

    // Modal state for creating from a Modrinth hit or URL/slug
    var selectedHit by remember { mutableStateOf<ModrinthHit?>(null) }
    var showUrlDialog by remember { mutableStateOf(false) }
    var slugOrUrl by remember { mutableStateOf("") }
    var serverNameInput by remember { mutableStateOf("") }
    var ramMb by remember { mutableIntStateOf(3072.coerceAtMost(maxPhoneRam.coerceAtLeast(1024))) }
    var whitelistEnabled by remember { mutableStateOf(true) }
    var localEulaChecked by remember(settings.eulaAccepted) { mutableStateOf(settings.eulaAccepted) }

    // Plain ZIP server pack import state
    var pendingZipUri by remember { mutableStateOf<Uri?>(null) }
    var zipType by remember { mutableStateOf(ServerType.FABRIC) }
    var zipMcVersion by remember { mutableStateOf("1.21.4") }

    val mrpackPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                errorMsg = null
                installProgress = ModpackProgress("Reading .mrpack file...")
                runCatching {
                    if (localEulaChecked && !settings.eulaAccepted) container.prefs.setEulaAccepted(true)
                    container.modpackManager.createServerFromLocalMrpack(
                        uri = uri,
                        serverName = null,
                        ramMb = null,
                        eulaAccepted = settings.eulaAccepted || localEulaChecked
                    ) { p -> installProgress = p }
                }.onSuccess { summary ->
                    installProgress = null
                    installSummary = summary
                }.onFailure { err ->
                    installProgress = null
                    errorMsg = err.message
                }
            }
        }
    }

    val zipPackPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            pendingZipUri = uri
            serverNameInput = "Imported Modpack"
        }
    }

    fun runSearch() {
        scope.launch {
            searching = true
            errorMsg = null
            runCatching {
                ModrinthApi.search(
                    query = query,
                    serverType = null,
                    mcVersion = "",
                    kind = ContentKind.MODPACK,
                    categories = selectedCategory?.let { listOf(it) } ?: emptyList(),
                    sort = sort,
                    excludeClientOnly = true
                )
            }.onSuccess { hits = it }
                .onFailure { errorMsg = it.message }
            searching = false
        }
    }

    LaunchedEffect(sort, selectedCategory) {
        runSearch()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.modpacks_title)) },
                navigationIcon = {
                    IconButton(onClick = { if (installProgress == null) onBack() }) {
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
                .padding(horizontal = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier.widthIn(max = 820.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                errorMsg?.let { ErrorBannerWithCopy(it) { errorMsg = null } }

                installProgress?.let { prog ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f))
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(prog.stage, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            if (prog.fraction >= 0f) {
                                LinearProgressIndicator(progress = { prog.fraction }, modifier = Modifier.fillMaxWidth())
                            } else {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                            if (prog.currentFile.isNotBlank()) {
                                Text(
                                    "${prog.currentFile} (${prog.completedFiles}/${prog.totalFiles})",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }

                // Import shortcuts
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { mrpackPicker.launch(arrayOf("*/*")) },
                        enabled = installProgress == null,
                        modifier = Modifier.weight(1f).testTag("import_mrpack_button")
                    ) {
                        Icon(Icons.Default.Inventory2, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.import_mrpack))
                    }
                    OutlinedButton(
                        onClick = {
                            slugOrUrl = ""
                            serverNameInput = ""
                            showUrlDialog = true
                        },
                        enabled = installProgress == null,
                        modifier = Modifier.weight(1f).testTag("import_modpack_url_button")
                    ) {
                        Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.from_url_or_slug))
                    }
                    OutlinedButton(
                        onClick = { zipPackPicker.launch(arrayOf("application/zip", "*/*")) },
                        enabled = installProgress == null,
                        modifier = Modifier.weight(1f).testTag("import_zip_pack_button")
                    ) {
                        Icon(Icons.Default.FolderZip, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(".zip Pack")
                    }
                }

                // CurseForge transparency note
                Text(
                    stringResource(R.string.modpacks_curseforge_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // Search bar & filters
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text(stringResource(R.string.search_modpacks_hint)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("modpacks_search_input")
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = { runSearch() }) {
                        Icon(Icons.Default.Search, contentDescription = stringResource(R.string.search))
                    }
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(ModrinthSort.entries) { s ->
                        FilterChip(selected = sort == s, onClick = { sort = s }, label = { Text(s.label) })
                    }
                    items(MODPACK_CATEGORIES) { cat ->
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = if (selectedCategory == cat) null else cat },
                            label = { Text(cat.replaceFirstChar { it.uppercase() }) }
                        )
                    }
                }

                if (searching) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                        CircularProgressIndicator()
                    }
                }

                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    items(hits, key = { it.projectId }) { hit ->
                        val recRam = remember(hit.categories) {
                            ModpackManager.recommendedRamMb(60, hit.categories)
                        }
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = installProgress == null) {
                                    selectedHit = hit
                                    serverNameInput = hit.title
                                    ramMb = recRam.coerceAtMost(maxPhoneRam.coerceAtLeast(1024))
                                },
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                            )
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (!hit.iconUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = hit.iconUrl,
                                        contentDescription = hit.title,
                                        modifier = Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)),
                                        contentScale = ContentScale.Crop
                                    )
                                } else {
                                    Icon(
                                        Icons.Default.Inventory2,
                                        contentDescription = null,
                                        modifier = Modifier.size(52.dp).padding(10.dp)
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(hit.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    Text(
                                        hit.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 2,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        "Rec. ${recRam / 1024} GB RAM • ${hit.downloads} downloads",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Icon(Icons.Default.Download, contentDescription = "Install ${hit.title}")
                            }
                        }
                    }
                }
            }
        }
    }

    // Install Modrinth Modpack Dialog
    selectedHit?.let { hit ->
        val recRam = remember(hit.categories) { ModpackManager.recommendedRamMb(60, hit.categories) }
        AlertDialog(
            onDismissRequest = { selectedHit = null },
            title = { Text(hit.title) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(hit.description, style = MaterialTheme.typography.bodySmall)
                    if (maxPhoneRam < recRam) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.WarningAmber, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "Recommended RAM is $recRam MB, your phone allows ~$maxPhoneRam MB. Heavy modpacks may lag.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                    OutlinedTextField(
                        value = serverNameInput,
                        onValueChange = { serverNameInput = it },
                        label = { Text(stringResource(R.string.server_name_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("RAM: $ramMb MB (Recommended: $recRam MB)", style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = ramMb.toFloat(),
                        onValueChange = { ramMb = (it / 256f).roundToInt() * 256 },
                        valueRange = 1024f..maxPhoneRam.toFloat().coerceAtLeast(1024f)
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.enable_whitelist), modifier = Modifier.weight(1f))
                        Switch(checked = whitelistEnabled, onCheckedChange = { whitelistEnabled = it })
                    }
                    if (!settings.eulaAccepted) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = localEulaChecked, onCheckedChange = { localEulaChecked = it })
                            Text("I accept the Minecraft EULA (aka.ms/MinecraftEULA)", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = settings.eulaAccepted || localEulaChecked,
                    onClick = {
                        selectedHit = null
                        scope.launch {
                            errorMsg = null
                            installProgress = ModpackProgress("Preparing ${hit.title}...")
                            runCatching {
                                if (localEulaChecked && !settings.eulaAccepted) container.prefs.setEulaAccepted(true)
                                container.modpackManager.createServerFromModrinthModpack(
                                    projectIdOrSlug = hit.projectId,
                                    serverName = serverNameInput,
                                    ramMb = ramMb,
                                    eulaAccepted = true,
                                    whitelistEnabled = whitelistEnabled
                                ) { p -> installProgress = p }
                            }.onSuccess { sum ->
                                installProgress = null
                                installSummary = sum
                            }.onFailure { err ->
                                installProgress = null
                                errorMsg = err.message
                            }
                        }
                    }
                ) { Text(stringResource(R.string.create_server)) }
            },
            dismissButton = {
                TextButton(onClick = { selectedHit = null }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    // Install from Modrinth URL / slug Dialog
    if (showUrlDialog) {
        AlertDialog(
            onDismissRequest = { showUrlDialog = false },
            title = { Text(stringResource(R.string.from_url_or_slug)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = slugOrUrl,
                        onValueChange = { slugOrUrl = it },
                        label = { Text("Modrinth URL or slug") },
                        placeholder = { Text("https://modrinth.com/modpack/fabulously-optimized") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = serverNameInput,
                        onValueChange = { serverNameInput = it },
                        label = { Text("Server name (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = slugOrUrl.isNotBlank() && (settings.eulaAccepted || localEulaChecked),
                    onClick = {
                        val target = slugOrUrl.trim()
                        val customName = serverNameInput.trim().ifBlank { null }
                        showUrlDialog = false
                        scope.launch {
                            errorMsg = null
                            installProgress = ModpackProgress("Resolving $target...")
                            runCatching {
                                container.modpackManager.createServerFromModrinthModpack(
                                    projectIdOrSlug = target,
                                    serverName = customName,
                                    ramMb = null,
                                    eulaAccepted = true,
                                    whitelistEnabled = whitelistEnabled
                                ) { p -> installProgress = p }
                            }.onSuccess { sum ->
                                installProgress = null
                                installSummary = sum
                            }.onFailure { err ->
                                installProgress = null
                                errorMsg = err.message
                            }
                        }
                    }
                ) { Text("Install") }
            },
            dismissButton = {
                TextButton(onClick = { showUrlDialog = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    // Plain .zip server pack Dialog
    pendingZipUri?.let { zipUri ->
        AlertDialog(
            onDismissRequest = { pendingZipUri = null },
            title = { Text("Import .zip Server Pack") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = serverNameInput,
                        onValueChange = { serverNameInput = it },
                        label = { Text(stringResource(R.string.server_name_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = zipMcVersion,
                        onValueChange = { zipMcVersion = it },
                        label = { Text(stringResource(R.string.minecraft_version_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(listOf(ServerType.FABRIC, ServerType.QUILT, ServerType.NEOFORGE, ServerType.FORGE, ServerType.PAPER)) { t ->
                            FilterChip(selected = zipType == t, onClick = { zipType = t }, label = { Text(t.displayName) })
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingZipUri = null
                        scope.launch {
                            errorMsg = null
                            installProgress = ModpackProgress("Installing .zip server pack...")
                            runCatching {
                                container.modpackManager.createServerFromZipPack(
                                    uri = zipUri,
                                    serverName = serverNameInput,
                                    serverType = zipType,
                                    mcVersion = zipMcVersion.trim(),
                                    ramMb = ramMb,
                                    eulaAccepted = settings.eulaAccepted || localEulaChecked,
                                    whitelistEnabled = whitelistEnabled
                                ) { p -> installProgress = p }
                            }.onSuccess { created ->
                                installProgress = null
                                Toast.makeText(context, "Imported ${created.name}", Toast.LENGTH_SHORT).show()
                                onServerCreated(created.id)
                            }.onFailure { err ->
                                installProgress = null
                                errorMsg = err.message
                            }
                        }
                    }
                ) { Text("Create Server") }
            },
            dismissButton = {
                TextButton(onClick = { pendingZipUri = null }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    // Completion summary Dialog
    installSummary?.let { sum ->
        AlertDialog(
            onDismissRequest = { installSummary = null },
            title = { Text("Modpack Ready!") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Server: ${sum.server.name}")
                    Text("Loader: ${sum.server.type.displayName} ${sum.server.mcVersion}")
                    Text("Downloaded server files: ${sum.downloadedFiles}")
                    Text("Client-only mods skipped: ${sum.skippedClientOnly}")
                    Text("Override files applied: ${sum.overrideFiles}")
                    Text("Whitelist: ${if (sum.server.whitelistEnabled) "ON" else "OFF"} • Performance Mode: ON")
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val id = sum.server.id
                        installSummary = null
                        onServerCreated(id)
                    }
                ) { Text("Open Server") }
            },
            dismissButton = {
                TextButton(onClick = { installSummary = null }) { Text(stringResource(R.string.close)) }
            }
        )
    }
}
