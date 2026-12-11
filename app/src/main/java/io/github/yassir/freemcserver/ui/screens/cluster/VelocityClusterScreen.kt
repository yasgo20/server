package io.github.yassir.freemcserver.ui.screens.cluster

import android.widget.Toast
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import io.github.yassir.freemcserver.app.AppContainer
import io.github.yassir.freemcserver.data.model.ServerType
import io.github.yassir.freemcserver.server.VelocityBackend
import io.github.yassir.freemcserver.server.VelocityClusterManager
import io.github.yassir.freemcserver.ui.components.copyToClipboard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VelocityClusterScreen(
    container: AppContainer,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val servers by container.repo.observeServers().collectAsStateWithLifecycle(initialValue = emptyList())
    val velocityServers = servers.filter { it.type == ServerType.VELOCITY }
    val paperServers = servers.filter { it.type == ServerType.PAPER || it.type == ServerType.PURPUR }

    var selectedVelocityId by remember(velocityServers) { mutableStateOf(velocityServers.firstOrNull()?.id) }
    val backends = remember { mutableStateListOf<VelocityBackend>() }
    var backendName by remember { mutableStateOf("survival") }
    var backendAddress by remember { mutableStateOf("192.168.1.50:25565") }
    var generatedSecret by remember { mutableStateOf("") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.velocity_cluster_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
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
                Text(
                    "Link one Velocity phone as a front-end proxy with Paper/Purpur servers on other phones over LAN.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (velocityServers.isEmpty()) {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                        Text(
                            "Create a Velocity server first in the Create Server wizard, then return here to configure backends.",
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                } else {
                    Text("Velocity Proxy Server", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        velocityServers.forEach { v ->
                            FilterChip(
                                selected = selectedVelocityId == v.id,
                                onClick = { selectedVelocityId = v.id },
                                label = { Text(v.name) }
                            )
                        }
                    }

                    Text("Add LAN Backend", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(
                        value = backendName,
                        onValueChange = { backendName = it },
                        label = { Text("Backend name (e.g. lobby)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = backendAddress,
                        onValueChange = { backendAddress = it },
                        label = { Text("Backend LAN IP:Port") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            if (backendName.isNotBlank() && backendAddress.isNotBlank()) {
                                backends.add(VelocityBackend(backendName.trim(), backendAddress.trim()))
                            }
                        }
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Add Backend")
                    }

                    backends.forEachIndexed { idx, b ->
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("${b.name} -> ${b.address}", modifier = Modifier.weight(1f))
                                IconButton(onClick = { backends.removeAt(idx) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Remove")
                                }
                            }
                        }
                    }

                    Button(
                        onClick = {
                            val vel = velocityServers.firstOrNull { it.id == selectedVelocityId } ?: return@Button
                            generatedSecret = VelocityClusterManager.configureCluster(vel, backends)
                            Toast.makeText(context, "velocity.toml & forwarding.secret generated!", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) {
                        Text("Write velocity.toml & Forwarding Secret")
                    }
                }

                if (generatedSecret.isNotBlank()) {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f))) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Forwarding Secret: $generatedSecret", style = MaterialTheme.typography.labelLarge)
                            OutlinedButton(onClick = { copyToClipboard(context, "Velocity Secret", generatedSecret) }) {
                                Text("Copy Secret for Other Phones")
                            }
                            paperServers.forEach { p ->
                                OutlinedButton(
                                    onClick = {
                                        VelocityClusterManager.applySecretToLocalPaperBackend(p, generatedSecret)
                                        Toast.makeText(context, "Applied to ${p.name}", Toast.LENGTH_SHORT).show()
                                    }
                                ) {
                                    Text("Apply to local '${p.name}'")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
