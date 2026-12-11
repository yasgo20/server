package io.github.yassir.freemcserver.ui.screens.server

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import io.github.yassir.freemcserver.app.AppContainer
import io.github.yassir.freemcserver.data.db.PlayerSessionEntity
import io.github.yassir.freemcserver.data.db.ServerEntity
import io.github.yassir.freemcserver.data.model.ServerState
import io.github.yassir.freemcserver.server.PlayerJsonEntry
import io.github.yassir.freemcserver.server.ServerPropertiesManager
import io.github.yassir.freemcserver.service.ServerRuntimeState
import kotlinx.coroutines.launch
import java.io.File
import java.text.DateFormat
import java.util.Date

private data class PlayerSummary(
    val name: String,
    val totalPlaytimeMs: Long,
    val lastSeenMs: Long,
    val sessionCount: Int,
    val isOnline: Boolean,
    val sessions: List<PlayerSessionEntity>
)

@Composable
fun PlayersTab(
    server: ServerEntity,
    runtime: ServerRuntimeState?,
    container: AppContainer
) {
    val scope = rememberCoroutineScope()
    val isRunning = runtime?.state == ServerState.RUNNING
    val serverDir = remember(server.folderPath) { File(server.folderPath) }
    val allSessions by container.repo.observePlayerSessions(server.id)
        .collectAsStateWithLifecycle(initialValue = emptyList())

    var subTab by remember { mutableIntStateOf(0) } // 0=Online, 1=History, 2=Ops, 3=Whitelist, 4=Banned
    var sortByPlaytime by remember { mutableStateOf(true) }
    var ops by remember { mutableStateOf<List<PlayerJsonEntry>>(emptyList()) }
    var whitelist by remember { mutableStateOf<List<PlayerJsonEntry>>(emptyList()) }
    var banned by remember { mutableStateOf<List<PlayerJsonEntry>>(emptyList()) }
    var rconListResult by remember { mutableStateOf("") }
    var newPlayerName by remember { mutableStateOf("") }

    var selectedPlayer by remember { mutableStateOf<PlayerSummary?>(null) }
    var tpTargetPlayer by remember { mutableStateOf<String?>(null) }
    var tpDestination by remember { mutableStateOf("") }
    var msgTargetPlayer by remember { mutableStateOf<String?>(null) }
    var msgBody by remember { mutableStateOf("") }

    val onlineSet = runtime?.onlinePlayers.orEmpty()
    val summaries = remember(allSessions, onlineSet, sortByPlaytime) {
        val now = System.currentTimeMillis()
        val grouped = allSessions.groupBy { it.playerName }
        val names = (grouped.keys + onlineSet).distinct()
        val list = names.map { name ->
            val sessions = grouped[name].orEmpty()
            val totalMs = sessions.sumOf { s ->
                val end = s.leftAt ?: if (name in onlineSet) now else s.joinedAt
                (end - s.joinedAt).coerceAtLeast(0L)
            }
            val lastSeen = if (name in onlineSet) {
                now
            } else {
                sessions.maxOfOrNull { it.leftAt ?: it.joinedAt } ?: 0L
            }
            PlayerSummary(
                name = name,
                totalPlaytimeMs = totalMs,
                lastSeenMs = lastSeen,
                sessionCount = sessions.size,
                isOnline = name in onlineSet,
                sessions = sessions
            )
        }
        if (sortByPlaytime) list.sortedByDescending { it.totalPlaytimeMs }
        else list.sortedByDescending { it.lastSeenMs }
    }

    fun reloadJsonLists() {
        ops = ServerPropertiesManager.readPlayerListFile(serverDir, "ops.json")
        whitelist = ServerPropertiesManager.readPlayerListFile(serverDir, "whitelist.json")
        banned = ServerPropertiesManager.readPlayerListFile(serverDir, "banned-players.json")
    }

    LaunchedEffect(server.id, subTab, isRunning) {
        reloadJsonLists()
        if (isRunning && subTab == 0) {
            container.processManager.sendCommand(server.id, "list").onSuccess {
                rconListResult = it
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Online", "History", "Ops", "Whitelist", "Banned").forEachIndexed { idx, label ->
                FilterChip(
                    selected = subTab == idx,
                    onClick = { subTab = idx },
                    label = { Text(label) }
                )
            }
        }

        when (subTab) {
            0 -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        rconListResult.ifBlank {
                            stringResource(R.string.players_online_count, onlineSet.size)
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                    IconButton(onClick = {
                        scope.launch {
                            if (isRunning) {
                                container.processManager.sendCommand(server.id, "list").onSuccess {
                                    rconListResult = it
                                }
                            }
                        }
                    }) {
                        Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.refresh))
                    }
                }

                val online = onlineSet.toList()
                if (online.isEmpty()) {
                    Text(
                        stringResource(R.string.no_players_online),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(online) { player ->
                            val summary = summaries.firstOrNull { it.name == player }
                            Card(
                                modifier = Modifier.fillMaxWidth().clickable {
                                    if (summary != null) selectedPlayer = summary
                                },
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                )
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(player, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    if (summary != null) {
                                        Text(
                                            "Playtime: ${formatDuration(summary.totalPlaytimeMs)} • Sessions: ${summary.sessionCount}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        OutlinedButton(onClick = {
                                            scope.launch { container.processManager.sendCommand(server.id, "kick $player") }
                                        }) { Text("Kick") }
                                        OutlinedButton(onClick = {
                                            scope.launch { container.processManager.sendCommand(server.id, "ban $player") }
                                        }) { Text("Ban") }
                                        OutlinedButton(onClick = {
                                            scope.launch { container.processManager.sendCommand(server.id, "op $player") }
                                        }) { Text("Op") }
                                        OutlinedButton(onClick = {
                                            tpTargetPlayer = player
                                            tpDestination = ""
                                        }) { Text("TP") }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            1 -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = sortByPlaytime,
                        onClick = { sortByPlaytime = true },
                        label = { Text(stringResource(R.string.sort_playtime)) }
                    )
                    FilterChip(
                        selected = !sortByPlaytime,
                        onClick = { sortByPlaytime = false },
                        label = { Text(stringResource(R.string.sort_last_seen)) }
                    )
                }

                if (summaries.isEmpty()) {
                    Text(
                        stringResource(R.string.players_no_history),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(summaries, key = { it.name }) { p ->
                            Card(
                                modifier = Modifier.fillMaxWidth().clickable { selectedPlayer = p },
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                )
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            p.name + if (p.isOnline) " (Online)" else "",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            "Playtime: ${formatDuration(p.totalPlaytimeMs)} • ${p.sessionCount} session(s)",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        if (p.lastSeenMs > 0L) {
                                            Text(
                                                "Last seen: ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(p.lastSeenMs))}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    TextButton(onClick = { selectedPlayer = p }) {
                                        Text("Details")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            else -> {
                val fileName = when (subTab) {
                    2 -> "ops.json"
                    3 -> "whitelist.json"
                    else -> "banned-players.json"
                }
                val addCmd = when (subTab) {
                    2 -> "op"
                    3 -> "whitelist add"
                    else -> "ban"
                }
                val removeCmd = when (subTab) {
                    2 -> "deop"
                    3 -> "whitelist remove"
                    else -> "pardon"
                }
                val entries = when (subTab) {
                    2 -> ops
                    3 -> whitelist
                    else -> banned
                }

                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = newPlayerName,
                        onValueChange = { newPlayerName = it },
                        placeholder = { Text(stringResource(R.string.player_name_hint)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            val name = newPlayerName.trim()
                            if (name.isNotEmpty()) {
                                newPlayerName = ""
                                scope.launch {
                                    if (isRunning) {
                                        container.processManager.sendCommand(server.id, "$addCmd $name")
                                    } else {
                                        ServerPropertiesManager.addOfflinePlayerEntry(serverDir, fileName, name)
                                    }
                                    reloadJsonLists()
                                }
                            }
                        }
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Text(stringResource(R.string.add))
                    }
                }

                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(entries, key = { "${it.name}_${it.uuid}" }) { entry ->
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(entry.name, style = MaterialTheme.typography.titleMedium)
                                    if (entry.uuid.isNotBlank()) {
                                        Text(entry.uuid, style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        scope.launch {
                                            if (isRunning) {
                                                container.processManager.sendCommand(server.id, "$removeCmd ${entry.name}")
                                            } else {
                                                ServerPropertiesManager.removeOfflinePlayerEntry(serverDir, fileName, entry.name)
                                            }
                                            reloadJsonLists()
                                        }
                                    }
                                ) {
                                    Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.remove))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Player Detail & Actions Dialog
    selectedPlayer?.let { player ->
        AlertDialog(
            onDismissRequest = { selectedPlayer = null },
            title = { Text(player.name) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Total playtime: ${formatDuration(player.totalPlaytimeMs)}")
                    Text("Sessions: ${player.sessionCount}")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = {
                            scope.launch {
                                if (isRunning) container.processManager.sendCommand(server.id, "op ${player.name}")
                                else ServerPropertiesManager.addOfflinePlayerEntry(serverDir, "ops.json", player.name)
                                reloadJsonLists()
                            }
                        }) { Text("Op") }
                        OutlinedButton(onClick = {
                            scope.launch {
                                if (isRunning) container.processManager.sendCommand(server.id, "whitelist add ${player.name}")
                                else ServerPropertiesManager.addOfflinePlayerEntry(serverDir, "whitelist.json", player.name)
                                reloadJsonLists()
                            }
                        }) { Text("Whitelist") }
                        OutlinedButton(onClick = {
                            scope.launch {
                                if (isRunning) container.processManager.sendCommand(server.id, "ban ${player.name}")
                                else ServerPropertiesManager.addOfflinePlayerEntry(serverDir, "banned-players.json", player.name)
                                reloadJsonLists()
                            }
                        }) { Text("Ban") }
                    }
                    if (isRunning && player.isOnline) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = {
                                scope.launch { container.processManager.sendCommand(server.id, "kick ${player.name}") }
                            }) { Text("Kick") }
                            OutlinedButton(onClick = {
                                selectedPlayer = null
                                tpTargetPlayer = player.name
                                tpDestination = ""
                            }) { Text("Teleport") }
                            OutlinedButton(onClick = {
                                selectedPlayer = null
                                msgTargetPlayer = player.name
                                msgBody = ""
                            }) { Text("Message") }
                        }
                    }
                    if (player.sessions.isNotEmpty()) {
                        Text("Recent Sessions", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        val fmt = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                        player.sessions.take(10).forEach { s ->
                            val endText = if (s.leftAt == null) "Still online" else fmt.format(Date(s.leftAt))
                            val dur = if (s.leftAt != null) formatDuration(s.leftAt - s.joinedAt) else "Active"
                            Text(
                                "• ${fmt.format(Date(s.joinedAt))} -> $endText ($dur)",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedPlayer = null }) { Text(stringResource(R.string.close)) }
            }
        )
    }

    tpTargetPlayer?.let { p ->
        AlertDialog(
            onDismissRequest = { tpTargetPlayer = null },
            title = { Text("Teleport $p") },
            text = {
                OutlinedTextField(
                    value = tpDestination,
                    onValueChange = { tpDestination = it },
                    label = { Text("Target player or X Y Z") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val dest = tpDestination.trim()
                        if (dest.isNotEmpty()) {
                            scope.launch { container.processManager.sendCommand(server.id, "tp $p $dest") }
                        }
                        tpTargetPlayer = null
                    }
                ) { Text("Teleport") }
            },
            dismissButton = {
                TextButton(onClick = { tpTargetPlayer = null }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    msgTargetPlayer?.let { p ->
        AlertDialog(
            onDismissRequest = { msgTargetPlayer = null },
            title = { Text("Message $p") },
            text = {
                OutlinedTextField(
                    value = msgBody,
                    onValueChange = { msgBody = it },
                    label = { Text("Message") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val text = msgBody.trim()
                        if (text.isNotEmpty()) {
                            scope.launch { container.processManager.sendCommand(server.id, "msg $p $text") }
                        }
                        msgTargetPlayer = null
                    }
                ) { Text("Send") }
            },
            dismissButton = {
                TextButton(onClick = { msgTargetPlayer = null }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}

private fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSec / 3600L
    val mins = (totalSec % 3600L) / 60L
    val secs = totalSec % 60L
    return when {
        hours > 0 -> "${hours}h ${mins}m"
        mins > 0 -> "${mins}m ${secs}s"
        else -> "${secs}s"
    }
}
