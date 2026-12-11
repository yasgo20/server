package io.github.yassir.freemcserver.backup

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import io.github.yassir.freemcserver.data.db.BackupEntity
import io.github.yassir.freemcserver.data.db.ServerEntity
import io.github.yassir.freemcserver.data.model.PerformancePreset
import io.github.yassir.freemcserver.data.model.ServerTemplate
import io.github.yassir.freemcserver.data.model.ServerType
import io.github.yassir.freemcserver.data.model.TunnelMode
import io.github.yassir.freemcserver.data.prefs.AppPreferences
import io.github.yassir.freemcserver.data.repo.ServerRepository
import io.github.yassir.freemcserver.net.HttpClients
import io.github.yassir.freemcserver.runtime.RuntimeSources
import io.github.yassir.freemcserver.util.NetworkUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@Serializable
data class MigrationMetadata(
    val name: String,
    val type: String,
    val mcVersion: String,
    val build: String = "",
    val ramMb: Int,
    val bedrockEnabled: Boolean,
    val preset: String,
    val template: String
)

class BackupManager(
    private val context: Context,
    private val repo: ServerRepository,
    private val prefs: AppPreferences
) {
    private val timestampFmt = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)

    suspend fun createBackup(server: ServerEntity, auto: Boolean = false): BackupEntity =
        withContext(Dispatchers.IO) {
            val serverDir = File(server.folderPath)
            val backupDir = repo.backupDir(server.id)
            val fileName = "${server.name.replace(Regex("[^A-Za-z0-9_-]"), "_")}-${timestampFmt.format(Date())}.zip"
            val zipFile = File(backupDir, fileName)

            val includeRoots = setOf(
                "world", "world_nether", "world_the_end",
                "plugins", "mods", "config",
                "server.properties", "ops.json", "whitelist.json", "banned-players.json", "velocity.toml"
            )

            ZipOutputStream(BufferedOutputStream(FileOutputStream(zipFile))).use { zos ->
                serverDir.listFiles()?.forEach { child ->
                    if (child.name in includeRoots || child.name.startsWith("world")) {
                        zipRecursive(zos, child, child.name)
                    }
                }
            }

            val entity = BackupEntity(
                id = UUID.randomUUID().toString(),
                serverId = server.id,
                fileUriOrPath = zipFile.absolutePath,
                sizeBytes = zipFile.length(),
                createdAt = System.currentTimeMillis(),
                auto = auto
            )
            repo.saveBackup(entity)

            if (auto) {
                val keepCount = prefs.current().autoBackupKeepCount.coerceAtLeast(1)
                val autoBackups = repo.getBackups(server.id).filter { it.auto }
                if (autoBackups.size > keepCount) {
                    autoBackups.drop(keepCount).forEach { old ->
                        repo.deleteBackup(old)
                    }
                }
            }

            // Copy to SAF folder if configured
            val safTree = prefs.current().safBackupTreeUri
            if (safTree.isNotBlank()) {
                runCatching { exportBackupToSafTree(zipFile, Uri.parse(safTree)) }
            }

            entity
        }

    suspend fun restoreBackup(server: ServerEntity, backup: BackupEntity) =
        withContext(Dispatchers.IO) {
            val zipFile = File(backup.fileUriOrPath)
            if (!zipFile.exists()) {
                throw IllegalStateException("Backup archive not found: ${zipFile.name}")
            }
            // Safety rule: automatically create a pre-restore backup before modifying world files
            runCatching { createBackup(server, auto = true) }
            val serverDir = File(server.folderPath)
            unzipSafe(zipFile.inputStream(), serverDir)
        }

    suspend fun exportBackupToSafTree(backupFile: File, treeUri: Uri) = withContext(Dispatchers.IO) {
        val docTree = DocumentFile.fromTreeUri(context, treeUri)
            ?: throw IllegalStateException("Invalid SAF backup folder")
        val docFile = docTree.createFile("application/zip", backupFile.name)
            ?: throw IllegalStateException("Unable to create file in SAF folder")
        context.contentResolver.openOutputStream(docFile.uri)?.use { out ->
            FileInputStream(backupFile).use { inp -> inp.copyTo(out) }
        } ?: throw IllegalStateException("Unable to write to SAF folder")
    }

    suspend fun exportBackupToDocument(backup: BackupEntity, destUri: Uri) = withContext(Dispatchers.IO) {
        val src = File(backup.fileUriOrPath)
        context.contentResolver.openOutputStream(destUri)?.use { out ->
            FileInputStream(src).use { inp -> inp.copyTo(out) }
        } ?: throw IllegalStateException("Unable to open destination file")
    }

    suspend fun importWorldZip(server: ServerEntity, zipUri: Uri) = withContext(Dispatchers.IO) {
        val worldDir = File(server.folderPath, "world")
        if (worldDir.exists()) worldDir.deleteRecursively()
        worldDir.mkdirs()
        context.contentResolver.openInputStream(zipUri)?.use { inp ->
            unzipSafe(inp, worldDir)
        } ?: throw IllegalStateException("Unable to open world zip")
    }

    suspend fun exportMigrationBundle(server: ServerEntity, destUri: Uri) = withContext(Dispatchers.IO) {
        val serverDir = File(server.folderPath)
        val meta = MigrationMetadata(
            name = server.name,
            type = server.type.name,
            mcVersion = server.mcVersion,
            build = server.build,
            ramMb = server.ramMb,
            bedrockEnabled = server.bedrockEnabled,
            preset = server.preset.name,
            template = server.template.name
        )
        val metaJson = HttpClients.json.encodeToString(meta)

        context.contentResolver.openOutputStream(destUri)?.use { rawOut ->
            ZipOutputStream(BufferedOutputStream(rawOut)).use { zos ->
                zos.putNextEntry(ZipEntry("blockhost-server.json"))
                zos.write(metaJson.toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                serverDir.listFiles()?.forEach { child ->
                    if (child.name != "logs" && child.name != "cache") {
                        zipRecursive(zos, child, child.name)
                    }
                }
            }
        } ?: throw IllegalStateException("Unable to write migration bundle")
    }

    suspend fun importMigrationBundle(srcUri: Uri): ServerEntity = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val serverDir = repo.serverDir(id)
        context.contentResolver.openInputStream(srcUri)?.use { inp ->
            unzipSafe(inp, serverDir)
        } ?: throw IllegalStateException("Unable to open migration bundle")

        val metaFile = File(serverDir, "blockhost-server.json")
        if (!metaFile.exists()) {
            serverDir.deleteRecursively()
            throw IllegalStateException("Not a valid BlockHost migration bundle (missing blockhost-server.json)")
        }
        val meta = HttpClients.json.decodeFromString<MigrationMetadata>(metaFile.readText())
        val (mcPort, rconPort) = repo.nextFreePorts()
        val entity = ServerEntity(
            id = id,
            name = meta.name,
            type = runCatching { ServerType.valueOf(meta.type) }.getOrDefault(ServerType.PAPER),
            mcVersion = meta.mcVersion,
            build = meta.build,
            javaMajor = RuntimeSources.requiredJavaMajor(meta.mcVersion),
            ramMb = meta.ramMb,
            port = mcPort,
            rconPort = rconPort,
            rconPassword = NetworkUtils.generateRandomSecret(24),
            bedrockEnabled = meta.bedrockEnabled,
            bedrockPort = 19132,
            autoRestart = true,
            preset = runCatching { PerformancePreset.valueOf(meta.preset) }.getOrDefault(PerformancePreset.BALANCED),
            template = runCatching { ServerTemplate.valueOf(meta.template) }.getOrDefault(ServerTemplate.SURVIVAL),
            tunnelMode = TunnelMode.NONE,
            createdAt = System.currentTimeMillis(),
            lastStartedAt = 0L,
            folderPath = serverDir.absolutePath
        )
        repo.saveServer(entity)
        entity
    }

    private fun zipRecursive(zos: ZipOutputStream, file: File, entryPath: String) {
        if (file.isDirectory) {
            val children = file.listFiles().orEmpty()
            if (children.isEmpty()) {
                zos.putNextEntry(ZipEntry("$entryPath/"))
                zos.closeEntry()
            } else {
                children.forEach { child ->
                    zipRecursive(zos, child, "$entryPath/${child.name}")
                }
            }
        } else {
            zos.putNextEntry(ZipEntry(entryPath))
            FileInputStream(file).use { fis ->
                fis.copyTo(zos)
            }
            zos.closeEntry()
        }
    }

    private fun unzipSafe(stream: java.io.InputStream, destDir: File) {
        val canonicalDest = destDir.canonicalPath
        ZipInputStream(BufferedInputStream(stream)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val outFile = File(destDir, entry.name)
                if (!outFile.canonicalPath.startsWith(canonicalDest)) {
                    throw SecurityException("Blocked unsafe zip entry: ${entry.name}")
                }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { out -> zis.copyTo(out) }
                }
                entry = zis.nextEntry
            }
        }
    }
}
