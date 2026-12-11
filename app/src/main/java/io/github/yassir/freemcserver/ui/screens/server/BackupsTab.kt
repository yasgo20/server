package io.github.yassir.freemcserver.ui.screens.server

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import io.github.yassir.freemcserver.app.AppContainer
import io.github.yassir.freemcserver.backup.TaskScheduler
import io.github.yassir.freemcserver.data.db.BackupEntity
import io.github.yassir.freemcserver.data.db.ScheduledTaskEntity
import io.github.yassir.freemcserver.data.db.ServerEntity
import io.github.yassir.freemcserver.data.model.ServerState
import io.github.yassir.freemcserver.data.model.TaskType
import io.github.yassir.freemcserver.service.ServerService
import io.github.yassir.freemcserver.ui.components.ErrorBannerWithCopy
import io.github.yassir.freemcserver.util.NetworkUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

@Composable
fun BackupsTab(
    server: ServerEntity,
    container: AppContainer
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val backups by container.repo.observeBackups(server.id).collectAsStateWithLifecycle(initialValue = emptyList())
    val tasks by container.repo.observeTasks(server.id).collectAsStateWithLifecycle(initialValue = emptyList())
    val runtimes by container.processManager.runtimes.collectAsStateWithLifecycle()
    val isRunning = (runtimes[server.id]?.state ?: ServerState.STOPPED) != ServerState.STOPPED
    val dateFmt = remember { SimpleDateFormat("MMM dd, HH:mm", Locale.getDefault()) }

    var busy by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var restoreCandidate by remember { mutableStateOf<BackupEntity?>(null) }
    var deleteCandidate by remember { mutableStateOf<BackupEntity?>(null) }
    var exportCandidate by remember { mutableStateOf<BackupEntity?>(null) }
    var showAddTask by remember { mutableStateOf(false) }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        val b = exportCandidate
        exportCandidate = null
        if (uri != null && b != null) {
            scope.launch {
                busy = true
                runCatching { container.backupManager.exportBackupToDocument(b, uri) }
                    .onFailure { errorMsg = it.message }
                busy = false
            }
        }
    }

    val importWorldLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                busy = true
                errorMsg = null
                runCatching {
                    if (isRunning) {
                        ServerService.stopServer(context, server.id)
                        delay(3000)
                    }
                    container.backupManager.importWorldZip(server, uri)
                }.onFailure { errorMsg = it.message }
                busy = false
            }
        }
    }

    val migrationExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                busy = true
                errorMsg = null
                runCatching { container.backupManager.exportMigrationBundle(server, uri) }
                    .onFailure { errorMsg = it.message }
                busy = false
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (busy) {
            item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
        }
        errorMsg?.let { err ->
            item { ErrorBannerWithCopy(err) { errorMsg = null } }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        scope.launch {
                            busy = true
                            errorMsg = null
                            runCatching {
                                if (isRunning) {
                                    container.processManager.sendCommand(server.id, "save-all")
                                    delay(1500)
                                }
                                container.backupManager.createBackup(server, auto = false)
                            }.onFailure { errorMsg = it.message }
                            busy = false
                        }
                    },
                    enabled = !busy,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.create_backup))
                }
                OutlinedButton(
                    onClick = { importWorldLauncher.launch(arrayOf("application/zip", "*/*")) },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.UploadFile, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.import_world))
                }
            }
        }

        item {
            OutlinedButton(
                onClick = { migrationExportLauncher.launch("${server.name}-migration.zip") },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Archive, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.export_migration_bundle))
            }
        }

        items(backups, key = { it.id }) { backup ->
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
                        Text(dateFmt.format(Date(backup.createdAt)), style = MaterialTheme.typography.titleSmall)
                        Text(
                            "${NetworkUtils.formatBytes(backup.sizeBytes)} • ${if (backup.auto) "Auto" else "Manual"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = {
                        exportCandidate = backup
                        exportBackupLauncher.launch("${server.name}-backup.zip")
                    }) { Icon(Icons.Default.Download, contentDescription = "Export") }
                    IconButton(onClick = { restoreCandidate = backup }) {
                        Icon(Icons.Default.Restore, contentDescription = "Restore")
                    }
                    IconButton(onClick = { deleteCandidate = backup }) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete")
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Schedule, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.scheduled_tasks_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = { showAddTask = true }) {
                    Text(stringResource(R.string.add))
                }
            }
        }

        items(tasks, key = { it.id }) { task ->
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                )
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(task.type.label, style = MaterialTheme.typography.titleSmall)
                        Text(
                            "${task.cronLike}${if (task.payload.isNotBlank()) " • ${task.payload}" else ""}",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    Switch(
                        checked = task.enabled,
                        onCheckedChange = { enabled ->
                            scope.launch {
                                val updated = task.copy(enabled = enabled)
                                container.repo.saveTask(updated)
                                TaskScheduler.scheduleOrCancel(context, updated)
                            }
                        }
                    )
                    IconButton(
                        onClick = {
                            scope.launch {
                                TaskScheduler.cancel(context, task.id)
                                container.repo.deleteTask(task.id)
                            }
                        }
                    ) { Icon(Icons.Default.Delete, contentDescription = "Delete task") }
                }
            }
        }
    }

    restoreCandidate?.let { b ->
        AlertDialog(
            onDismissRequest = { restoreCandidate = null },
            title = { Text(stringResource(R.string.confirm_restore_title)) },
            text = { Text(stringResource(R.string.confirm_restore_msg)) },
            confirmButton = {
                Button(onClick = {
                    val target = b
                    restoreCandidate = null
                    scope.launch {
                        busy = true
                        runCatching {
                            if (isRunning) {
                                ServerService.stopServer(context, server.id)
                                delay(4000)
                            }
                            container.backupManager.restoreBackup(server, target)
                        }.onFailure { errorMsg = it.message }
                        busy = false
                    }
                }) { Text("Restore") }
            },
            dismissButton = { TextButton(onClick = { restoreCandidate = null }) { Text(stringResource(R.string.cancel)) } }
        )
    }

    deleteCandidate?.let { b ->
        AlertDialog(
            onDismissRequest = { deleteCandidate = null },
            title = { Text(stringResource(R.string.confirm_delete_title)) },
            text = { Text("Delete this backup?") },
            confirmButton = {
                Button(onClick = {
                    val target = b
                    deleteCandidate = null
                    scope.launch { container.repo.deleteBackup(target) }
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { deleteCandidate = null }) { Text(stringResource(R.string.cancel)) } }
        )
    }

    if (showAddTask) {
        var taskType by remember { mutableStateOf(TaskType.BACKUP) }
        var intervalHours by remember { mutableIntStateOf(6) }
        var payload by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddTask = false },
            title = { Text("New Scheduled Task") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TaskType.entries.take(2).forEach { t ->
                            FilterChip(selected = taskType == t, onClick = { taskType = t }, label = { Text(t.name) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TaskType.entries.drop(2).forEach { t ->
                            FilterChip(selected = taskType == t, onClick = { taskType = t }, label = { Text(t.name) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(1, 6, 12, 24).forEach { h ->
                            FilterChip(
                                selected = intervalHours == h,
                                onClick = { intervalHours = h },
                                label = { Text("${h}h") }
                            )
                        }
                    }
                    if (taskType == TaskType.BROADCAST || taskType == TaskType.COMMAND) {
                        OutlinedTextField(
                            value = payload,
                            onValueChange = { payload = it },
                            label = { Text(if (taskType == TaskType.BROADCAST) "Message" else "Command") }
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val task = ScheduledTaskEntity(
                        id = UUID.randomUUID().toString(),
                        serverId = server.id,
                        type = taskType,
                        cronLike = "every:${intervalHours}h",
                        payload = payload,
                        enabled = true
                    )
                    scope.launch {
                        container.repo.saveTask(task)
                        TaskScheduler.scheduleOrCancel(context, task)
                    }
                    showAddTask = false
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { showAddTask = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }
}
