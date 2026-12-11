package io.github.yassir.freemcserver.ui.screens.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import io.github.yassir.freemcserver.app.AppContainer
import io.github.yassir.freemcserver.data.db.ServerEntity
import io.github.yassir.freemcserver.data.model.ServerState
import io.github.yassir.freemcserver.service.ServerRuntimeState
import io.github.yassir.freemcserver.service.ServerService
import io.github.yassir.freemcserver.ui.components.ServerStateChip

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    container: AppContainer,
    onCreateServer: () -> Unit,
    onQuickStart: () -> Unit = {},
    onOpenModpacks: () -> Unit = {},
    onOpenServer: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenCluster: () -> Unit
) {
    val context = LocalContext.current
    val servers by container.repo.observeServers().collectAsStateWithLifecycle(initialValue = emptyList())
    val runtimes by container.processManager.runtimes.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.Dns,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.app_name),
                            fontWeight = FontWeight.Bold
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = onOpenCluster,
                        modifier = Modifier.testTag("velocity_cluster_button")
                    ) {
                        Icon(Icons.Default.Hub, contentDescription = stringResource(R.string.velocity_cluster_title))
                    }
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.testTag("global_settings_button")
                    ) {
                        Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.global_settings_title))
                    }
                }
            )
        },
        floatingActionButton = {
            if (servers.isNotEmpty()) {
                FloatingActionButton(
                    onClick = onCreateServer,
                    modifier = Modifier.testTag("create_server_fab")
                ) {
                    Icon(Icons.Default.Add, contentDescription = stringResource(R.string.create_server))
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter
        ) {
            if (servers.isEmpty()) {
                EmptyHomeState(
                    onQuickStart = onQuickStart,
                    onCreateServer = onCreateServer,
                    onOpenModpacks = onOpenModpacks,
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 560.dp)
                        .padding(24.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 840.dp),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            FilledTonalButton(
                                onClick = onQuickStart,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("home_quick_start_button")
                            ) {
                                Icon(Icons.Default.FlashOn, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.quick_start_title))
                            }
                            OutlinedButton(
                                onClick = onOpenModpacks,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("home_modpacks_button")
                            ) {
                                Icon(Icons.Default.Inventory2, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.modpacks_title))
                            }
                        }
                    }
                    items(servers, key = { it.id }) { server ->
                        val rt = runtimes[server.id]
                        ServerCard(
                            server = server,
                            runtime = rt,
                            onClick = { onOpenServer(server.id) },
                            onToggleStartStop = {
                                val state = rt?.state ?: ServerState.STOPPED
                                if (state == ServerState.RUNNING || state == ServerState.STARTING || state == ServerState.INSTALLING) {
                                    ServerService.stopServer(context, server.id)
                                } else {
                                    ServerService.startServer(context, server.id)
                                }
                            }
                        )
                    }
                    item { Spacer(Modifier.height(72.dp)) }
                }
            }
        }
    }
}

@Composable
private fun EmptyHomeState(
    onQuickStart: () -> Unit,
    onCreateServer: () -> Unit,
    onOpenModpacks: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(96.dp)
                .background(
                    brush = Brush.radialGradient(
                        listOf(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                            MaterialTheme.colorScheme.surface
                        )
                    ),
                    shape = RoundedCornerShape(28.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.Dns,
                contentDescription = null,
                modifier = Modifier.size(48.dp),
                tint = MaterialTheme.colorScheme.primary
            )
        }
        Spacer(Modifier.height(20.dp))
        Text(
            text = stringResource(R.string.home_empty_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.home_empty_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = onQuickStart,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag("empty_quick_start_button")
        ) {
            Icon(Icons.Default.FlashOn, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.quick_start_one_tap))
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = onCreateServer,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("empty_create_server_button")
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.create_server))
            }
            OutlinedButton(
                onClick = onOpenModpacks,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("empty_modpacks_button")
            ) {
                Icon(Icons.Default.Inventory2, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.modpacks_title))
            }
        }
    }
}

@Composable
private fun ServerCard(
    server: ServerEntity,
    runtime: ServerRuntimeState?,
    onClick: () -> Unit,
    onToggleStartStop: () -> Unit
) {
    val state = runtime?.state ?: ServerState.STOPPED
    val players = runtime?.onlinePlayers?.size ?: 0
    val isActive = state == ServerState.RUNNING || state == ServerState.STARTING || state == ServerState.INSTALLING

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("server_card_${server.id}"),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        ),
        shape = RoundedCornerShape(18.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = server.name,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    ServerStateChip(state)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "${server.type.displayName} ${server.mcVersion} • Port ${server.port}" +
                        if (server.bedrockEnabled) " • Bedrock ${server.bedrockPort}" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.People,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            stringResource(R.string.players_online_count, players),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.Memory,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "${server.ramMb} MB",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            FilledTonalIconButton(
                onClick = onToggleStartStop,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("server_toggle_${server.id}")
            ) {
                Icon(
                    imageVector = if (isActive) Icons.Default.Stop else Icons.Default.PlayArrow,
                    contentDescription = stringResource(if (isActive) R.string.action_stop else R.string.action_start)
                )
            }
        }
    }
}
