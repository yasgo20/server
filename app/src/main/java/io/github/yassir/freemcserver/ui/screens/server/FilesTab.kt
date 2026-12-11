package io.github.yassir.freemcserver.ui.screens.server

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.documentfile.provider.DocumentFile
import com.example.R
import io.github.yassir.freemcserver.data.db.ServerEntity
import io.github.yassir.freemcserver.ui.components.ErrorBannerWithCopy
import io.github.yassir.freemcserver.util.NetworkUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

private val TEXT_EDITABLE_EXTENSIONS = setOf("yml", "yaml", "json", "properties", "toml", "txt", "cfg", "conf", "log")

@Composable
fun FilesTab(server: ServerEntity) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val rootDir = remember(server.folderPath) { File(server.folderPath) }
    var currentDir by remember(server.folderPath) { mutableStateOf(rootDir) }
    var refreshTrigger by remember { mutableIntStateOf(0) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    var editingFile by remember { mutableStateOf<File?>(null) }
    var editorText by remember { mutableStateOf("") }
    var confirmSave by remember { mutableStateOf(false) }

    var createDialogType by remember { mutableStateOf<String?>(null) } // "file" or "folder"
    var newEntryName by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<File?>(null) }
    var deleteTarget by remember { mutableStateOf<File?>(null) }
    var exportTarget by remember { mutableStateOf<File?>(null) }

    val uploadLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        val name = DocumentFile.fromSingleUri(context, uri)?.name ?: "uploaded_file"
                        val dest = File(currentDir, name)
                        context.contentResolver.openInputStream(uri)?.use { inp ->
                            FileOutputStream(dest).use { out -> inp.copyTo(out) }
                        }
                    }
                    refreshTrigger++
                }.onFailure { errorMsg = it.message }
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        val src = exportTarget
        exportTarget = null
        if (uri != null && src != null) {
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            FileInputStream(src).use { inp -> inp.copyTo(out) }
                        }
                    }
                }.onFailure { errorMsg = it.message }
            }
        }
    }

    val entries = remember(currentDir, refreshTrigger) {
        currentDir.listFiles()?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() })).orEmpty()
    }

    val openEditor = editingFile
    if (openEditor != null) {
        Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                IconButton(onClick = { editingFile = null }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                }
                Text(openEditor.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Button(onClick = { confirmSave = true }) {
                    Icon(Icons.Default.Save, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.save))
                }
            }
            Spacer(Modifier.height(8.dp))
            val lineCount = editorText.lines().size.coerceAtLeast(1)
            val lineNumbers = (1..lineCount).joinToString("\n")
            Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                Text(
                    text = lineNumbers,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(end = 8.dp, top = 14.dp)
                )
                OutlinedTextField(
                    value = editorText,
                    onValueChange = { editorText = it },
                    modifier = Modifier.weight(1f).fillMaxSize(),
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                )
            }
        }
        if (confirmSave) {
            AlertDialog(
                onDismissRequest = { confirmSave = false },
                title = { Text(stringResource(R.string.confirm_save_title)) },
                text = { Text(stringResource(R.string.confirm_save_msg, openEditor.name)) },
                confirmButton = {
                    Button(onClick = {
                        openEditor.writeText(editorText)
                        confirmSave = false
                        editingFile = null
                    }) { Text(stringResource(R.string.save)) }
                },
                dismissButton = {
                    TextButton(onClick = { confirmSave = false }) { Text(stringResource(R.string.cancel)) }
                }
            )
        }
        return
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        errorMsg?.let { ErrorBannerWithCopy(it) { errorMsg = null } }

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            if (currentDir != rootDir) {
                IconButton(onClick = { currentDir = currentDir.parentFile ?: rootDir }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                }
            }
            Text(
                text = "/" + currentDir.relativeTo(rootDir).path.ifBlank { "" },
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = {
                newEntryName = ""
                createDialogType = "file"
            }) { Icon(Icons.Default.NoteAdd, contentDescription = "New file") }
            IconButton(onClick = {
                newEntryName = ""
                createDialogType = "folder"
            }) { Icon(Icons.Default.CreateNewFolder, contentDescription = "New folder") }
            IconButton(onClick = { uploadLauncher.launch(arrayOf("*/*")) }) {
                Icon(Icons.Default.UploadFile, contentDescription = "Upload")
            }
        }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(entries, key = { it.absolutePath }) { file ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            if (file.isDirectory) {
                                currentDir = file
                            } else if (file.extension.lowercase() in TEXT_EDITABLE_EXTENSIONS && file.length() < 512_000) {
                                editorText = file.readText()
                                editingFile = file
                            }
                        },
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    )
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            if (file.isDirectory) Icons.Default.Folder else Icons.Default.Description,
                            contentDescription = null,
                            tint = if (file.isDirectory) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(file.name, style = MaterialTheme.typography.bodyMedium)
                            if (!file.isDirectory) {
                                Text(
                                    NetworkUtils.formatBytes(file.length()),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (!file.isDirectory) {
                            IconButton(onClick = {
                                exportTarget = file
                                exportLauncher.launch(file.name)
                            }) { Icon(Icons.Default.Download, contentDescription = "Export") }
                        }
                        IconButton(onClick = {
                            newEntryName = file.name
                            renameTarget = file
                        }) { Icon(Icons.Default.DriveFileRenameOutline, contentDescription = "Rename") }
                        IconButton(onClick = { deleteTarget = file }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete")
                        }
                    }
                }
            }
        }
    }

    createDialogType?.let { kind ->
        AlertDialog(
            onDismissRequest = { createDialogType = null },
            title = { Text(if (kind == "folder") "New Folder" else "New File") },
            text = {
                OutlinedTextField(
                    value = newEntryName,
                    onValueChange = { newEntryName = it },
                    singleLine = true,
                    label = { Text("Name") }
                )
            },
            confirmButton = {
                Button(onClick = {
                    val safeName = newEntryName.trim().replace("/", "")
                    if (safeName.isNotEmpty()) {
                        val target = File(currentDir, safeName)
                        if (kind == "folder") target.mkdirs() else target.createNewFile()
                        refreshTrigger++
                    }
                    createDialogType = null
                }) { Text(stringResource(R.string.create)) }
            },
            dismissButton = { TextButton(onClick = { createDialogType = null }) { Text(stringResource(R.string.cancel)) } }
        )
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename ${target.name}") },
            text = {
                OutlinedTextField(value = newEntryName, onValueChange = { newEntryName = it }, singleLine = true)
            },
            confirmButton = {
                Button(onClick = {
                    val safeName = newEntryName.trim().replace("/", "")
                    if (safeName.isNotEmpty()) {
                        target.renameTo(File(target.parentFile, safeName))
                        refreshTrigger++
                    }
                    renameTarget = null
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text(stringResource(R.string.cancel)) } }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(stringResource(R.string.confirm_delete_title)) },
            text = { Text("Delete '${target.name}' permanently?") },
            confirmButton = {
                Button(onClick = {
                    target.deleteRecursively()
                    refreshTrigger++
                    deleteTarget = null
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text(stringResource(R.string.cancel)) } }
        )
    }
}
