package io.github.yassir.freemcserver.ui.screens.server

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material.icons.filled.Update
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import io.github.yassir.freemcserver.app.AppContainer
import io.github.yassir.freemcserver.content.ModrinthApi
import io.github.yassir.freemcserver.content.ModrinthHit
import io.github.yassir.freemcserver.content.ModrinthProjectDetail
import io.github.yassir.freemcserver.content.ModrinthSort
import io.github.yassir.freemcserver.content.ModrinthVersion
import io.github.yassir.freemcserver.data.db.InstalledContentEntity
import io.github.yassir.freemcserver.data.db.ServerEntity
import io.github.yassir.freemcserver.data.model.ContentKind
import io.github.yassir.freemcserver.data.model.ServerType
import io.github.yassir.freemcserver.ui.components.ErrorBannerWithCopy
import kotlinx.coroutines.launch

private data class RecommendedModPreset(
    val slug: String,
    val title: String,
    val subtitle: String,
    val loaders: Set<ServerType>
)

private val RECOMMENDED_MODS = listOf(
    RecommendedModPreset("fabric-api", "Fabric API", "Required by most Fabric mods", setOf(ServerType.FABRIC)),
    RecommendedModPreset("qsl", "Quilt Standard Libraries", "Core API for Quilt mods", setOf(ServerType.QUILT)),
    RecommendedModPreset("lithium", "Lithium", "Fast server physics & tick optimizer", setOf(ServerType.FABRIC, ServerType.QUILT, ServerType.NEOFORGE)),
    RecommendedModPreset("ferrite-core", "FerriteCore", "Lowers server RAM usage", setOf(ServerType.FABRIC, ServerType.QUILT, ServerType.NEOFORGE, ServerType.FORGE)),
    RecommendedModPreset("chunky", "Chunky", "Pre-generate chunks safely", setOf(ServerType.FABRIC, ServerType.QUILT, ServerType.NEOFORGE, ServerType.FORGE)),
    RecommendedModPreset("spark", "Spark", "TPS & CPU profiler", setOf(ServerType.FABRIC, ServerType.QUILT, ServerType.NEOFORGE, ServerType.FORGE)),
    RecommendedModPreset("carpet", "Carpet", "Technical survival tweaks & profiling", setOf(ServerType.FABRIC))
)

private val MOD_CATEGORIES = listOf("optimization", "worldgen", "technology", "magic", "adventure", "utility", "library")

@Composable
fun ModsTab(
    server: ServerEntity,
    container: AppContainer
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val allInstalled by container.repo.observeInstalledContent(server.id).collectAsStateWithLifecycle(initialValue = emptyList())
    val installedMods = remember(allInstalled) { allInstalled.filter { it.kind == ContentKind.MOD } }

    var subTab by remember { mutableIntStateOf(0) } // 0 = Browse, 1 = Installed
    var query by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf(ModrinthSort.DOWNLOADS) }
    var selectedCategory by remember { mutableStateOf<String?>(null) }
    var serverOnlyFilter by remember { mutableStateOf(true) }
    var searching by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<ModrinthHit>>(emptyList()) }
    var busyMessage by remember { mutableStateOf<String?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var conflicts by remember { mutableStateOf<List<String>>(emptyList()) }
    val updateMap = remember { mutableStateMapOf<String, ModrinthVersion>() }

    var detailTargetHit by remember { mutableStateOf<ModrinthHit?>(null) }
    var detailProject by remember { mutableStateOf<ModrinthProjectDetail?>(null) }
    var detailVersions by remember { mutableStateOf<List<ModrinthVersion>>(emptyList()) }
    var detailLoading by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<InstalledContentEntity?>(null) }

    val jarPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                busyMessage = "Importing local .jar..."
                errorMsg = null
                runCatching {
                    container.contentInstaller.importLocalJar(server, uri, ContentKind.MOD)
                    conflicts = container.contentInstaller.detectConflicts(server)
                }.onFailure { errorMsg = it.message }
                busyMessage = null
            }
        }
    }

    fun runSearch() {
        scope.launch {
            searching = true
            errorMsg = null
            runCatching {
                ModrinthApi.search(
                    query = query,
                    serverType = server.type,
                    mcVersion = server.mcVersion,
                    kind = ContentKind.MOD,
                    categories = selectedCategory?.let { listOf(it) } ?: emptyList(),
                    sort = sort,
                    excludeClientOnly = serverOnlyFilter
                )
            }.onSuccess { results = it }
                .onFailure { errorMsg = it.message }
            searching = false
        }
    }

    LaunchedEffect(server.id, sort, selectedCategory, serverOnlyFilter) {
        if (subTab == 0) runSearch()
    }

    LaunchedEffect(installedMods.size, subTab) {
        if (subTab == 1) {
            conflicts = container.contentInstaller.detectConflicts(server)
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = subTab == 0,
                onClick = { subTab = 0 },
                label = { Text(stringResource(R.string.mods_browse)) },
                modifier = Modifier.testTag("mods_browse_chip")
            )
            FilterChip(
                selected = subTab == 1,
                onClick = { subTab = 1 },
                label = { Text(stringResource(R.string.mods_installed_count, installedMods.size)) },
                modifier = Modifier.testTag("mods_installed_chip")
            )
        }

        busyMessage?.let {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(it, style = MaterialTheme.typography.bodySmall)
        }
        errorMsg?.let { ErrorBannerWithCopy(it) { errorMsg = null } }

        if (subTab == 0) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(stringResource(R.string.search_mods_hint)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("mods_search_input")
                )
                Spacer(Modifier.width(8.dp))
                Button(onClick = { runSearch() }, modifier = Modifier.testTag("mods_search_button")) {
                    Icon(Icons.Default.Search, contentDescription = stringResource(R.string.search))
                }
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(ModrinthSort.entries) { s ->
                    FilterChip(
                        selected = sort == s,
                        onClick = { sort = s },
                        label = { Text(s.label) }
                    )
                }
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    FilterChip(
                        selected = serverOnlyFilter,
                        onClick = { serverOnlyFilter = !serverOnlyFilter },
                        label = { Text(stringResource(R.string.mods_server_compatible_only)) }
                    )
                }
                items(MOD_CATEGORIES) { cat ->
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
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                if (query.isBlank() && selectedCategory == null) {
                    val recs = RECOMMENDED_MODS.filter { server.type in it.loaders || server.type == ServerType.CUSTOM }
                    if (recs.isNotEmpty()) {
                        item {
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                                )
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        stringResource(R.string.mods_recommended_title),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(recs, key = { it.slug }) { rec ->
                                            val already = installedMods.any { it.projectId.equals(rec.slug, true) }
                                            AssistChip(
                                                onClick = {
                                                    scope.launch {
                                                        errorMsg = null
                                                        busyMessage = "Installing ${rec.title}..."
                                                        runCatching {
                                                            val res = container.contentInstaller.installModWithDependencies(
                                                                server, rec.slug, rec.title, ContentKind.MOD
                                                            ) { busyMessage = it }
                                                            if (res.conflictWarnings.isNotEmpty()) {
                                                                errorMsg = res.conflictWarnings.joinToString("\n")
                                                            }
                                                            Toast.makeText(context, "Installed ${rec.title}", Toast.LENGTH_SHORT).show()
                                                        }.onFailure { errorMsg = it.message }
                                                        busyMessage = null
                                                    }
                                                },
                                                label = { Text(if (already) "${rec.title} ✓" else "+ ${rec.title}") }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                items(results, key = { it.projectId }) { hit ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                detailTargetHit = hit
                                detailProject = null
                                detailVersions = emptyList()
                                detailLoading = true
                                scope.launch {
                                    runCatching {
                                        val proj = ModrinthApi.getProject(hit.projectId)
                                        val vers = ModrinthApi.getCompatibleVersions(hit.projectId, server.type, server.mcVersion)
                                        proj to vers
                                    }.onSuccess { (proj, vers) ->
                                        detailProject = proj
                                        detailVersions = vers
                                    }.onFailure {
                                        errorMsg = it.message
                                    }
                                    detailLoading = false
                                }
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
                                    modifier = Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)),
                                    contentScale = ContentScale.Crop
                                )
                            } else {
                                Icon(
                                    Icons.Default.Extension,
                                    contentDescription = null,
                                    modifier = Modifier.size(48.dp).padding(8.dp)
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(hit.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text(
                                    hit.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    "By ${hit.author.ifBlank { "Community" }} • ${hit.downloads} downloads • Server: ${hit.serverSide}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            IconButton(
                                onClick = {
                                    scope.launch {
                                        errorMsg = null
                                        busyMessage = "Installing ${hit.title}..."
                                        runCatching {
                                            val res = container.contentInstaller.installModWithDependencies(
                                                server, hit.projectId, hit.title, ContentKind.MOD
                                            ) { busyMessage = it }
                                            if (res.conflictWarnings.isNotEmpty()) {
                                                errorMsg = res.conflictWarnings.joinToString("\n")
                                            }
                                            Toast.makeText(
                                                context,
                                                "Installed ${hit.title}" + if (res.installedDependencies.isNotEmpty()) " (+${res.installedDependencies.size} deps)" else "",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }.onFailure { errorMsg = it.message }
                                        busyMessage = null
                                    }
                                }
                            ) {
                                Icon(Icons.Default.Download, contentDescription = "Install ${hit.title}")
                            }
                        }
                    }
                }
            }
        } else {
            // Installed Mods Tab
            if (conflicts.isNotEmpty()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.WarningAmber, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.width(6.dp))
                            Text(
                                stringResource(R.string.mods_conflict_detected),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                        conflicts.forEach { warning ->
                            Text("• $warning", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                        }
                    }
                }
            }

            if (server.modpackProjectId != null) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)
                    )
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Modpack: ${server.modpackName ?: server.modpackProjectId}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        errorMsg = null
                                        busyMessage = "Re-verifying modpack files..."
                                        runCatching {
                                            container.modpackManager.reverifyModpackFiles(server) { p ->
                                                busyMessage = p.stage
                                            }
                                        }.onSuccess { rep ->
                                            Toast.makeText(
                                                context,
                                                "Checked ${rep.checked} files, repaired ${rep.repaired}",
                                                Toast.LENGTH_LONG
                                            ).show()
                                        }.onFailure { errorMsg = it.message }
                                        busyMessage = null
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Verified, contentDescription = null)
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.reverify_files))
                            }
                            if (server.modpackProjectId != "local" && server.modpackProjectId != "zip") {
                                Button(
                                    onClick = {
                                        scope.launch {
                                            errorMsg = null
                                            busyMessage = "Updating modpack (auto-backup first)..."
                                            runCatching {
                                                container.modpackManager.updateServerModpack(server) { p ->
                                                    busyMessage = p.stage
                                                }
                                            }.onSuccess { sum ->
                                                Toast.makeText(
                                                    context,
                                                    "Modpack updated (${sum.downloadedFiles} files)",
                                                    Toast.LENGTH_LONG
                                                ).show()
                                            }.onFailure { errorMsg = it.message }
                                            busyMessage = null
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.SystemUpdateAlt, contentDescription = null)
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(R.string.update_modpack))
                                }
                            }
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { jarPicker.launch(arrayOf("application/java-archive", "*/*")) },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.UploadFile, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.import_mod_jar))
                }
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            errorMsg = null
                            busyMessage = "Checking Modrinth for updates..."
                            runCatching {
                                val updates = container.contentInstaller.findAvailableUpdates(server)
                                updateMap.clear()
                                updates.forEach { updateMap[it.installed.id] = it.latestVersion }
                                Toast.makeText(
                                    context,
                                    if (updates.isEmpty()) "All mods are up to date" else "${updates.size} update(s) found",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }.onFailure { errorMsg = it.message }
                            busyMessage = null
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Update, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.check_updates))
                }
            }

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(installedMods, key = { it.id }) { mod ->
                    val newer = updateMap[mod.id]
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
                                Text(mod.displayName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "${mod.fileName} • ${if (mod.enabled) "Enabled" else "Disabled"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (newer != null) {
                                    TextButton(
                                        onClick = {
                                            scope.launch {
                                                busyMessage = "Backing up & updating ${mod.displayName}..."
                                                errorMsg = null
                                                runCatching {
                                                    container.contentInstaller.applyContentUpdate(server, mod, newer) {
                                                        busyMessage = it
                                                    }
                                                    updateMap.remove(mod.id)
                                                }.onFailure { errorMsg = it.message }
                                                busyMessage = null
                                            }
                                        },
                                        contentPadding = PaddingValues(0.dp)
                                    ) {
                                        Text("Update to ${newer.versionNumber}")
                                    }
                                }
                            }
                            Switch(
                                checked = mod.enabled,
                                onCheckedChange = {
                                    scope.launch {
                                        container.contentInstaller.toggleContentEnabled(server, mod)
                                        conflicts = container.contentInstaller.detectConflicts(server)
                                    }
                                }
                            )
                            IconButton(onClick = { confirmDelete = mod }) {
                                Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.remove))
                            }
                        }
                    }
                }
            }
        }
    }

    // Mod Detail Sheet / Dialog
    detailTargetHit?.let { hit ->
        AlertDialog(
            onDismissRequest = { detailTargetHit = null },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!hit.iconUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = hit.iconUrl,
                            contentDescription = hit.title,
                            modifier = Modifier.size(36.dp).clip(RoundedCornerShape(8.dp))
                        )
                        Spacer(Modifier.width(10.dp))
                    }
                    Text(hit.title, modifier = Modifier.weight(1f))
                }
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (detailLoading) {
                        CircularProgressIndicator()
                    } else {
                        val proj = detailProject
                        if (proj != null) {
                            if (proj.gallery.isNotEmpty()) {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(proj.gallery.take(6)) { img ->
                                        AsyncImage(
                                            model = img.url,
                                            contentDescription = img.title ?: hit.title,
                                            modifier = Modifier
                                                .width(180.dp)
                                                .height(105.dp)
                                                .clip(RoundedCornerShape(10.dp)),
                                            contentScale = ContentScale.Crop
                                        )
                                    }
                                }
                            }
                            Text(
                                "Server: ${proj.serverSide} • Client: ${proj.clientSide} • ${proj.downloads} downloads",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                renderSimpleMarkdown(proj.body.ifBlank { proj.description }.take(1500)),
                                style = MaterialTheme.typography.bodySmall
                            )
                        } else {
                            Text(hit.description, style = MaterialTheme.typography.bodySmall)
                        }

                        Text("Compatible Releases", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        if (detailVersions.isEmpty() && !detailLoading) {
                            Text(
                                "No release found for ${server.type.displayName} ${server.mcVersion}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        detailVersions.take(4).forEach { ver ->
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                )
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("${ver.versionNumber} (${ver.versionType})", style = MaterialTheme.typography.labelLarge)
                                        val reqCount = ver.dependencies.count { it.dependencyType == "required" }
                                        if (reqCount > 0) {
                                            Text(
                                                "Requires $reqCount dependency mod(s) — auto-installed",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        ver.changelog?.takeIf { it.isNotBlank() }?.let { log ->
                                            Text(
                                                log.take(120),
                                                style = MaterialTheme.typography.bodySmall,
                                                maxLines = 2
                                            )
                                        }
                                    }
                                    Button(
                                        onClick = {
                                            detailTargetHit = null
                                            scope.launch {
                                                errorMsg = null
                                                busyMessage = "Installing ${hit.title} ${ver.versionNumber}..."
                                                runCatching {
                                                    val res = container.contentInstaller.installModWithDependencies(
                                                        server = server,
                                                        projectIdOrSlug = hit.projectId,
                                                        displayName = hit.title,
                                                        kind = ContentKind.MOD,
                                                        preferredVersion = ver
                                                    ) { busyMessage = it }
                                                    if (res.conflictWarnings.isNotEmpty()) {
                                                        errorMsg = res.conflictWarnings.joinToString("\n")
                                                    }
                                                }.onFailure { errorMsg = it.message }
                                                busyMessage = null
                                            }
                                        }
                                    ) { Text("Install") }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { detailTargetHit = null }) { Text(stringResource(R.string.close)) }
            }
        )
    }

    confirmDelete?.let { item ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text(stringResource(R.string.remove)) },
            text = { Text("Delete ${item.displayName} (${item.fileName}) from mods/?") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDelete = null
                        scope.launch {
                            container.contentInstaller.removeContent(server, item)
                            conflicts = container.contentInstaller.detectConflicts(server)
                        }
                    }
                ) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = null }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}

private fun renderSimpleMarkdown(md: String): AnnotatedString {
    val cleaned = md
        .replace(Regex("!\\[[^\\]]*\\]\\([^)]*\\)"), "")
        .replace(Regex("\\[([^\\]]+)\\]\\([^)]*\\)"), "$1")
        .replace("<br>", "\n")
        .replace(Regex("<[^>]+>"), "")
    return buildAnnotatedString {
        cleaned.lines().forEachIndexed { idx, rawLine ->
            val line = rawLine.trimEnd()
            when {
                line.startsWith("#") -> {
                    val heading = line.trimStart('#', ' ')
                    pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                    append(heading)
                    pop()
                }
                line.startsWith("- ") || line.startsWith("* ") -> {
                    append("• " + line.drop(2).replace("**", ""))
                }
                else -> append(line.replace("**", ""))
            }
            if (idx < cleaned.lines().lastIndex) append('\n')
        }
    }
}
