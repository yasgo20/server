package io.github.yassir.freemcserver.content

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import io.github.yassir.freemcserver.backup.BackupManager
import io.github.yassir.freemcserver.data.db.InstalledContentEntity
import io.github.yassir.freemcserver.data.db.ServerEntity
import io.github.yassir.freemcserver.data.model.ContentKind
import io.github.yassir.freemcserver.data.model.ContentSource
import io.github.yassir.freemcserver.data.model.ServerType
import io.github.yassir.freemcserver.data.repo.ServerRepository
import io.github.yassir.freemcserver.net.Downloader
import io.github.yassir.freemcserver.net.HashAlgorithm
import io.github.yassir.freemcserver.net.ServerSoftwareApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class ModInstallResult(
    val primary: InstalledContentEntity,
    val installedDependencies: List<InstalledContentEntity>,
    val conflictWarnings: List<String>
)

data class ContentUpdateCandidate(
    val installed: InstalledContentEntity,
    val latestVersion: ModrinthVersion
)

class ContentInstaller(
    private val context: Context,
    private val repo: ServerRepository,
    private val backupManager: BackupManager
) {

    fun targetFolder(server: ServerEntity, kind: ContentKind): File {
        val dir = File(server.folderPath)
        val sub = when {
            kind == ContentKind.DATAPACK -> "world/datapacks"
            server.type.supportsMods && !server.type.supportsPlugins -> "mods"
            else -> "plugins"
        }
        return File(dir, sub).apply { mkdirs() }
    }

    suspend fun installFromModrinth(
        server: ServerEntity,
        projectIdOrSlug: String,
        displayName: String,
        kind: ContentKind,
        preferredVersion: ModrinthVersion? = null,
        onProgress: (String) -> Unit = {}
    ): InstalledContentEntity {
        return installModWithDependencies(
            server = server,
            projectIdOrSlug = projectIdOrSlug,
            displayName = displayName,
            kind = kind,
            preferredVersion = preferredVersion,
            onProgress = onProgress
        ).primary
    }

    suspend fun installModWithDependencies(
        server: ServerEntity,
        projectIdOrSlug: String,
        displayName: String,
        kind: ContentKind,
        preferredVersion: ModrinthVersion? = null,
        onProgress: (String) -> Unit = {}
    ): ModInstallResult = withContext(Dispatchers.IO) {
        val alreadyInstalled = repo.getInstalledContent(server.id)
        val installedProjectIds = alreadyInstalled.map { it.projectId }.toMutableSet()
        val visited = mutableSetOf<String>()
        val installedDeps = mutableListOf<InstalledContentEntity>()
        val conflicts = mutableListOf<String>()

        suspend fun installRecursive(
            projIdOrSlug: String,
            label: String,
            explicitVersion: ModrinthVersion?,
            isRoot: Boolean
        ): InstalledContentEntity {
            val cleanId = ModrinthApi.parseModrinthSlugOrUrl(projIdOrSlug)
            if (!isRoot && (cleanId in visited || cleanId in installedProjectIds)) {
                return alreadyInstalled.firstOrNull { it.projectId == cleanId }
                    ?: installedDeps.first { it.projectId == cleanId }
            }
            visited += cleanId

            onProgress("Resolving $label for ${server.type.displayName} ${server.mcVersion}...")
            val project = runCatching { ModrinthApi.getProject(cleanId) }.getOrNull()
            val resolvedProjectId = project?.id?.ifBlank { cleanId } ?: cleanId
            val resolvedName = project?.title?.ifBlank { label } ?: label

            if (!isRoot && resolvedProjectId in installedProjectIds) {
                return alreadyInstalled.first { it.projectId == resolvedProjectId }
            }

            val versions = ModrinthApi.getCompatibleVersions(resolvedProjectId, server.type, server.mcVersion)
            val version = explicitVersion ?: versions.firstOrNull()
                ?: throw IllegalStateException(
                    "No Modrinth release of $resolvedName matches ${server.type.displayName} ${server.mcVersion}"
                )

            // Check incompatibilities against currently installed items
            version.dependencies
                .filter { it.dependencyType == "incompatible" && !it.projectId.isNullOrBlank() }
                .forEach { dep ->
                    val hit = alreadyInstalled.firstOrNull { it.projectId == dep.projectId && it.enabled }
                    if (hit != null) {
                        conflicts += "$resolvedName is marked incompatible with ${hit.displayName}"
                    }
                }

            // Install required dependencies first
            for (dep in version.dependencies) {
                if (dep.dependencyType == "required" && !dep.projectId.isNullOrBlank()) {
                    if (dep.projectId !in installedProjectIds && dep.projectId !in visited) {
                        val depEntity = runCatching {
                            installRecursive(dep.projectId, "Dependency (${dep.projectId})", null, isRoot = false)
                        }.getOrNull()
                        if (depEntity != null) {
                            installedDeps += depEntity
                        } else {
                            conflicts += "Could not auto-install required dependency ${dep.projectId}"
                        }
                    }
                }
            }

            val file = version.files.firstOrNull { it.primary } ?: version.files.firstOrNull()
                ?: throw IllegalStateException("Version ${version.versionNumber} has no downloadable files")

            val destDir = targetFolder(server, kind)
            val destFile = File(destDir, file.filename)
            val sha512 = file.hashes["sha512"]
            val sha256 = file.hashes["sha256"]
            val sha1 = file.hashes["sha1"]
            val (hash, algo) = when {
                !sha512.isNullOrBlank() -> sha512 to HashAlgorithm.SHA512
                !sha256.isNullOrBlank() -> sha256 to HashAlgorithm.SHA256
                !sha1.isNullOrBlank() -> sha1 to HashAlgorithm.SHA1
                else -> null to HashAlgorithm.SHA512
            }

            onProgress("Downloading ${file.filename}...")
            Downloader.downloadFile(
                url = file.url,
                destination = destFile,
                expectedHash = hash,
                algorithm = algo,
                label = file.filename
            )

            // Remove older file if replacing an existing record for the same project
            val existing = alreadyInstalled.firstOrNull { it.projectId == resolvedProjectId }
            if (existing != null && existing.fileName != file.filename) {
                File(destDir, existing.fileName).delete()
            }

            val entity = InstalledContentEntity(
                id = existing?.id ?: UUID.randomUUID().toString(),
                serverId = server.id,
                source = ContentSource.MODRINTH,
                projectId = resolvedProjectId,
                versionId = version.id,
                fileName = file.filename,
                displayName = resolvedName,
                kind = kind,
                enabled = true,
                installedAt = System.currentTimeMillis()
            )
            repo.saveInstalledContent(entity)
            installedProjectIds += resolvedProjectId
            return entity
        }

        val rootEntity = installRecursive(projectIdOrSlug, displayName, preferredVersion, isRoot = true)
        ModInstallResult(
            primary = rootEntity,
            installedDependencies = installedDeps,
            conflictWarnings = conflicts
        )
    }

    suspend fun installFromHangar(
        server: ServerEntity,
        slug: String,
        displayName: String,
        onProgress: (String) -> Unit = {}
    ): InstalledContentEntity = withContext(Dispatchers.IO) {
        onProgress("Fetching Hangar release for $displayName...")
        val version = HangarApi.getLatestPaperVersion(slug)
            ?: throw IllegalStateException("No Paper download found on Hangar for $slug")
        val dl = version.downloads["PAPER"]
            ?: throw IllegalStateException("Hangar version ${version.name} missing PAPER download")
        val url = dl.downloadUrl ?: dl.externalUrl
            ?: throw IllegalStateException("Hangar download URL missing for $slug")
        val fileName = dl.fileInfo?.name?.ifBlank { "$slug-${version.name}.jar" } ?: "$slug-${version.name}.jar"
        val destDir = targetFolder(server, ContentKind.PLUGIN)
        val destFile = File(destDir, fileName)

        onProgress("Downloading $fileName...")
        Downloader.downloadFile(
            url = url,
            destination = destFile,
            expectedHash = dl.fileInfo?.sha256Hash?.ifBlank { null },
            algorithm = HashAlgorithm.SHA256,
            label = fileName
        )

        val entity = InstalledContentEntity(
            id = UUID.randomUUID().toString(),
            serverId = server.id,
            source = ContentSource.HANGAR,
            projectId = slug,
            versionId = version.name,
            fileName = fileName,
            displayName = displayName,
            kind = ContentKind.PLUGIN,
            enabled = true,
            installedAt = System.currentTimeMillis()
        )
        repo.saveInstalledContent(entity)
        entity
    }

    suspend fun importLocalJar(
        server: ServerEntity,
        uri: Uri,
        kind: ContentKind
    ): InstalledContentEntity = withContext(Dispatchers.IO) {
        val resolvedName = queryDisplayName(uri) ?: "imported-${System.currentTimeMillis()}.jar"
        val safeName = resolvedName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            .let { if (it.endsWith(".jar", ignoreCase = true)) it else "$it.jar" }
        val destDir = targetFolder(server, kind)
        val destFile = File(destDir, safeName)
        context.contentResolver.openInputStream(uri)?.use { inp ->
            FileOutputStream(destFile).use { out -> inp.copyTo(out) }
        } ?: throw IllegalStateException("Unable to read selected .jar file")

        val entity = InstalledContentEntity(
            id = UUID.randomUUID().toString(),
            serverId = server.id,
            source = ContentSource.MANUAL,
            projectId = "local:$safeName",
            versionId = "manual",
            fileName = safeName,
            displayName = safeName.removeSuffix(".jar"),
            kind = kind,
            enabled = true,
            installedAt = System.currentTimeMillis()
        )
        repo.saveInstalledContent(entity)
        entity
    }

    suspend fun toggleContentEnabled(
        server: ServerEntity,
        item: InstalledContentEntity
    ): InstalledContentEntity = withContext(Dispatchers.IO) {
        val folder = targetFolder(server, item.kind)
        val currentFile = File(folder, item.fileName)
        val newEnabled = !item.enabled
        val newName = if (newEnabled) {
            item.fileName.removeSuffix(".disabled")
        } else {
            if (item.fileName.endsWith(".disabled")) item.fileName else "${item.fileName}.disabled"
        }
        val targetFile = File(folder, newName)
        if (currentFile.exists() && currentFile.absolutePath != targetFile.absolutePath) {
            currentFile.renameTo(targetFile)
        }
        repo.setInstalledContentEnabled(item.id, newEnabled, newName)
        item.copy(enabled = newEnabled, fileName = newName)
    }

    suspend fun findAvailableUpdates(server: ServerEntity): List<ContentUpdateCandidate> =
        withContext(Dispatchers.IO) {
            val installed = repo.getInstalledContent(server.id)
                .filter { it.source == ContentSource.MODRINTH && it.kind != ContentKind.MODPACK }
            installed.mapNotNull { item ->
                val latest = runCatching {
                    ModrinthApi.getCompatibleVersions(item.projectId, server.type, server.mcVersion)
                        .firstOrNull()
                }.getOrNull() ?: return@mapNotNull null
                if (latest.id != item.versionId) ContentUpdateCandidate(item, latest) else null
            }
        }

    suspend fun applyContentUpdate(
        server: ServerEntity,
        item: InstalledContentEntity,
        latestVersion: ModrinthVersion,
        createBackupFirst: Boolean = true,
        onProgress: (String) -> Unit = {}
    ): InstalledContentEntity = withContext(Dispatchers.IO) {
        if (createBackupFirst) {
            onProgress("Creating automatic backup before updating ${item.displayName}...")
            backupManager.createBackup(server, auto = true)
        }
        val file = latestVersion.files.firstOrNull { it.primary } ?: latestVersion.files.firstOrNull()
            ?: throw IllegalStateException("Update has no downloadable file")
        val destDir = targetFolder(server, item.kind)
        File(destDir, item.fileName).delete()

        val finalName = if (item.enabled) file.filename else "${file.filename}.disabled"
        val destFile = File(destDir, finalName)
        val sha512 = file.hashes["sha512"]
        val sha256 = file.hashes["sha256"]
        val sha1 = file.hashes["sha1"]
        val (hash, algo) = when {
            !sha512.isNullOrBlank() -> sha512 to HashAlgorithm.SHA512
            !sha256.isNullOrBlank() -> sha256 to HashAlgorithm.SHA256
            !sha1.isNullOrBlank() -> sha1 to HashAlgorithm.SHA1
            else -> null to HashAlgorithm.SHA512
        }

        onProgress("Downloading ${file.filename}...")
        Downloader.downloadFile(file.url, destFile, hash, algo, file.filename)
        repo.updateInstalledContentVersion(item.id, latestVersion.id, finalName)
        item.copy(versionId = latestVersion.id, fileName = finalName)
    }

    suspend fun detectConflicts(server: ServerEntity): List<String> = withContext(Dispatchers.IO) {
        val items = repo.getInstalledContent(server.id).filter { it.enabled }
        val warnings = mutableListOf<String>()
        val bySlug = items.groupBy { it.projectId }
        bySlug.forEach { (pid, list) ->
            if (list.size > 1 && !pid.startsWith("local:")) {
                warnings += "Duplicate entries for ${list.first().displayName}"
            }
        }
        val modsDir = File(server.folderPath, "mods")
        if (modsDir.exists()) {
            val jars = modsDir.listFiles()?.filter { it.isFile && it.name.endsWith(".jar") }.orEmpty()
            val prefixGroups = jars.groupBy {
                it.name.substringBefore('-').substringBefore('_').lowercase()
            }
            prefixGroups.forEach { (prefix, files) ->
                if (files.size > 1 && prefix.length > 3) {
                    warnings += "Possible duplicate mod JARs: ${files.joinToString { it.name }}"
                }
            }
        }
        warnings.distinct()
    }

    suspend fun installGeyserAndFloodgate(
        server: ServerEntity,
        onProgress: (String) -> Unit = {}
    ) = withContext(Dispatchers.IO) {
        val platform = when (server.type) {
            ServerType.PAPER, ServerType.SPIGOT, ServerType.PURPUR, ServerType.FOLIA -> "spigot"
            ServerType.FABRIC, ServerType.QUILT -> "fabric"
            ServerType.NEOFORGE -> "neoforge"
            ServerType.VELOCITY -> "velocity"
            else -> throw IllegalStateException("Geyser is not supported on ${server.type.displayName}")
        }
        val kind = if (platform == "spigot" || platform == "velocity") ContentKind.PLUGIN else ContentKind.MOD
        val destDir = targetFolder(server, kind)

        for (project in listOf("geyser", "floodgate")) {
            onProgress("Resolving $project for $platform...")
            val info = ServerSoftwareApi.resolveGeyserPlugin(project, platform)
            val destFile = File(destDir, info.fileName)
            onProgress("Downloading ${info.fileName}...")
            Downloader.downloadFile(
                url = info.url,
                destination = destFile,
                expectedHash = info.sha256,
                algorithm = HashAlgorithm.SHA256,
                label = info.fileName
            )
            repo.saveInstalledContent(
                InstalledContentEntity(
                    id = UUID.randomUUID().toString(),
                    serverId = server.id,
                    source = ContentSource.MANUAL,
                    projectId = project,
                    versionId = "latest",
                    fileName = info.fileName,
                    displayName = project.replaceFirstChar { it.uppercase() },
                    kind = kind,
                    enabled = true,
                    installedAt = System.currentTimeMillis()
                )
            )
        }
    }

    suspend fun installChunky(server: ServerEntity, onProgress: (String) -> Unit = {}): InstalledContentEntity {
        val kind = if (server.type.supportsMods) ContentKind.MOD else ContentKind.PLUGIN
        return installFromModrinth(server, "chunky", "Chunky", kind, onProgress = onProgress)
    }

    suspend fun installBlueMap(server: ServerEntity, onProgress: (String) -> Unit = {}): InstalledContentEntity {
        val kind = if (server.type.supportsMods) ContentKind.MOD else ContentKind.PLUGIN
        return installFromModrinth(server, "bluemap", "BlueMap", kind, onProgress = onProgress)
    }

    suspend fun checkModrinthUpdate(server: ServerEntity, item: InstalledContentEntity): String? {
        if (item.source != ContentSource.MODRINTH) return null
        val versions = runCatching {
            ModrinthApi.getCompatibleVersions(item.projectId, server.type, server.mcVersion)
        }.getOrNull() ?: return null
        val latest = versions.firstOrNull() ?: return null
        return if (latest.id != item.versionId) latest.versionNumber else null
    }

    suspend fun removeContent(server: ServerEntity, item: InstalledContentEntity) = withContext(Dispatchers.IO) {
        val folder = targetFolder(server, item.kind)
        File(folder, item.fileName).delete()
        File(folder, item.fileName.removeSuffix(".disabled")).delete()
        File(folder, "${item.fileName}.disabled").delete()
        repo.deleteInstalledContent(item.id)
    }

    private fun queryDisplayName(uri: Uri): String? {
        return context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
        }
    }
}
