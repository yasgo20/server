package io.github.yassir.freemcserver.server

import io.github.yassir.freemcserver.backup.BackupManager
import io.github.yassir.freemcserver.content.ModrinthApi
import io.github.yassir.freemcserver.data.db.InstalledContentEntity
import io.github.yassir.freemcserver.data.db.ServerEntity
import io.github.yassir.freemcserver.data.model.ContentSource
import io.github.yassir.freemcserver.data.repo.ServerRepository
import io.github.yassir.freemcserver.net.Downloader
import io.github.yassir.freemcserver.net.ServerSoftwareApi
import io.github.yassir.freemcserver.runtime.RuntimeManager
import io.github.yassir.freemcserver.runtime.RuntimeSources
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class UpgradeCompatibilityReport(
    val targetVersion: String,
    val compatible: List<InstalledContentEntity>,
    val incompatible: List<InstalledContentEntity>
)

class UpgradeManager(
    private val repo: ServerRepository,
    private val backupManager: BackupManager,
    private val runtimeManager: RuntimeManager
) {
    suspend fun checkCompatibility(
        server: ServerEntity,
        targetVersion: String
    ): UpgradeCompatibilityReport = withContext(Dispatchers.IO) {
        val installed = repo.getInstalledContent(server.id)
        val compatible = mutableListOf<InstalledContentEntity>()
        val incompatible = mutableListOf<InstalledContentEntity>()
        for (item in installed) {
            if (item.source == ContentSource.MODRINTH) {
                val versions = runCatching {
                    ModrinthApi.getCompatibleVersions(item.projectId, server.type, targetVersion)
                }.getOrDefault(emptyList())
                if (versions.isNotEmpty()) compatible += item else incompatible += item
            } else {
                compatible += item
            }
        }
        UpgradeCompatibilityReport(targetVersion, compatible, incompatible)
    }

    suspend fun performUpgrade(
        server: ServerEntity,
        targetVersion: String,
        onProgress: (String) -> Unit
    ): ServerEntity = withContext(Dispatchers.IO) {
        onProgress("Creating automatic safety backup...")
        backupManager.createBackup(server, auto = false)

        val newJava = RuntimeSources.requiredJavaMajor(targetVersion)
        onProgress("Ensuring Java $newJava runtime...")
        runtimeManager.ensureRuntime(newJava) { msg, _ -> onProgress(msg) }

        onProgress("Resolving ${server.type.displayName} $targetVersion...")
        val dl = ServerSoftwareApi.resolveDownload(server.type, targetVersion)
        val serverDir = File(server.folderPath)
        val destName = when (server.type) {
            io.github.yassir.freemcserver.data.model.ServerType.NEOFORGE -> "neoforge-installer.jar"
            io.github.yassir.freemcserver.data.model.ServerType.FORGE -> "forge-installer.jar"
            io.github.yassir.freemcserver.data.model.ServerType.QUILT -> "quilt-installer.jar"
            else -> "server.jar"
        }
        val destJar = File(serverDir, destName)
        onProgress("Downloading ${server.type.displayName} $targetVersion...")
        Downloader.downloadFile(dl.downloadUrl, destJar, dl.hash, dl.hashAlgorithm, destName)

        val updated = server.copy(
            mcVersion = targetVersion,
            build = dl.buildLabel,
            javaMajor = newJava
        )
        repo.updateServer(updated)
        onProgress("Upgrade complete!")
        updated
    }
}
