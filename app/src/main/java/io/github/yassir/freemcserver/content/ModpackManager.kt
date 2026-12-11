package io.github.yassir.freemcserver.content

import android.content.Context
import android.net.Uri
import io.github.yassir.freemcserver.backup.BackupManager
import io.github.yassir.freemcserver.data.db.ServerEntity
import io.github.yassir.freemcserver.data.model.PerformancePreset
import io.github.yassir.freemcserver.data.model.ServerTemplate
import io.github.yassir.freemcserver.data.model.ServerType
import io.github.yassir.freemcserver.data.repo.ServerRepository
import io.github.yassir.freemcserver.net.Downloader
import io.github.yassir.freemcserver.net.HashAlgorithm
import io.github.yassir.freemcserver.net.HttpClients
import io.github.yassir.freemcserver.server.CreateServerRequest
import io.github.yassir.freemcserver.server.ServerInstaller
import io.github.yassir.freemcserver.util.NetworkUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import org.apache.commons.compress.archivers.zip.ZipArchiveInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicInteger

data class ModpackProgress(
    val stage: String,
    val completedFiles: Int = 0,
    val totalFiles: Int = 0,
    val currentFile: String = "",
    val fraction: Float = -1f
)

data class ModpackInstallSummary(
    val server: ServerEntity,
    val downloadedFiles: Int,
    val skippedClientOnly: Int,
    val overrideFiles: Int,
    val recommendedRamMb: Int
)

data class ModpackVerifyResult(
    val checked: Int,
    val repaired: Int,
    val skippedClientOnly: Int
)

data class ParsedModpackPreview(
    val name: String,
    val mcVersion: String,
    val serverType: ServerType,
    val serverFileCount: Int,
    val clientSkippedCount: Int,
    val recommendedRamMb: Int
)

class ModpackManager(
    private val context: Context,
    private val repo: ServerRepository,
    private val backupManager: BackupManager,
    private val serverInstaller: ServerInstaller
) {
    companion object {
        private const val INDEX_SNAPSHOT_NAME = ".blockhost-modpack-index.json"
        private const val MAX_PARALLEL_DOWNLOADS = 4
        private const val MAX_RETRIES = 3

        fun recommendedRamMb(fileCount: Int, categories: List<String> = emptyList()): Int {
            val isHeavy = fileCount > 120 || categories.any {
                it.contains("kitchen-sink", true) || it.contains("magic", true) || it.contains("tech", true)
            }
            val isLightweight = fileCount < 45 || categories.any {
                it.contains("optimization", true) || it.contains("lightweight", true)
            }
            return when {
                isHeavy -> 4096
                isLightweight -> 2048
                else -> 3072
            }
        }
    }

    suspend fun createServerFromModrinthModpack(
        projectIdOrSlug: String,
        versionId: String? = null,
        serverName: String?,
        ramMb: Int?,
        eulaAccepted: Boolean,
        whitelistEnabled: Boolean = true,
        onProgress: (ModpackProgress) -> Unit
    ): ModpackInstallSummary = withContext(Dispatchers.IO) {
        if (!eulaAccepted) {
            throw IllegalStateException("Minecraft EULA must be accepted first.")
        }

        val cleanId = ModrinthApi.parseModrinthSlugOrUrl(projectIdOrSlug)
        onProgress(ModpackProgress("Fetching modpack details..."))
        val project = ModrinthApi.getProject(cleanId)
        val versions = ModrinthApi.getVersionsAll(project.id)
        val chosenVersion = (if (versionId != null) versions.firstOrNull { it.id == versionId } else versions.firstOrNull())
            ?: throw IllegalStateException("No downloadable versions found for ${project.title}")
        val file = chosenVersion.files.firstOrNull { it.filename.endsWith(".mrpack", true) }
            ?: chosenVersion.files.firstOrNull()
            ?: throw IllegalStateException("Version ${chosenVersion.versionNumber} has no .mrpack file")

        val tempMrpack = File(context.cacheDir, "modpack-${chosenVersion.id}.mrpack")
        try {
            val (hash, algo) = bestHash(file.hashes)
            onProgress(ModpackProgress("Downloading ${file.filename}..."))
            Downloader.downloadFile(file.url, tempMrpack, hash, algo, file.filename) { dp ->
                onProgress(ModpackProgress("Downloading ${file.filename}...", fraction = dp.fraction))
            }

            val preview = inspectMrpack(tempMrpack, project.categories)
            val (_, maxPhoneRam) = NetworkUtils.getDeviceRamInfo(context)
            val chosenRam = (ramMb ?: preview.recommendedRamMb).coerceIn(1024, maxPhoneRam.coerceAtLeast(1024))

            val server = serverInstaller.createAndInstall(
                CreateServerRequest(
                    name = serverName?.takeIf { it.isNotBlank() } ?: project.title,
                    type = preview.serverType,
                    mcVersion = preview.mcVersion,
                    template = ServerTemplate.SURVIVAL,
                    ramMb = chosenRam,
                    bedrockEnabled = false,
                    preset = PerformancePreset.BALANCED,
                    performanceMode = true,
                    whitelistEnabled = whitelistEnabled,
                    eulaAccepted = true
                )
            ) { msg, pct ->
                onProgress(ModpackProgress(msg, fraction = pct))
            }

            val summary = applyMrpackToServer(
                server = server,
                mrpackFile = tempMrpack,
                preserveUserConfigs = false,
                onProgress = onProgress
            )
            val updated = server.copy(
                modpackProjectId = project.id,
                modpackVersionId = chosenVersion.id,
                modpackName = project.title
            )
            repo.updateServer(updated)
            summary.copy(server = updated, recommendedRamMb = preview.recommendedRamMb)
        } finally {
            tempMrpack.delete()
        }
    }

    suspend fun createServerFromLocalMrpack(
        uri: Uri,
        serverName: String?,
        ramMb: Int?,
        eulaAccepted: Boolean,
        whitelistEnabled: Boolean = true,
        onProgress: (ModpackProgress) -> Unit
    ): ModpackInstallSummary = withContext(Dispatchers.IO) {
        if (!eulaAccepted) {
            throw IllegalStateException("Minecraft EULA must be accepted first.")
        }
        val tempMrpack = File(context.cacheDir, "local-import-${System.currentTimeMillis()}.mrpack")
        try {
            onProgress(ModpackProgress("Reading selected .mrpack file..."))
            context.contentResolver.openInputStream(uri)?.use { inp ->
                FileOutputStream(tempMrpack).use { out -> inp.copyTo(out) }
            } ?: throw IllegalStateException("Cannot open selected .mrpack file")

            val preview = inspectMrpack(tempMrpack)
            val (_, maxPhoneRam) = NetworkUtils.getDeviceRamInfo(context)
            val chosenRam = (ramMb ?: preview.recommendedRamMb).coerceIn(1024, maxPhoneRam.coerceAtLeast(1024))

            val server = serverInstaller.createAndInstall(
                CreateServerRequest(
                    name = serverName?.takeIf { it.isNotBlank() } ?: preview.name,
                    type = preview.serverType,
                    mcVersion = preview.mcVersion,
                    template = ServerTemplate.SURVIVAL,
                    ramMb = chosenRam,
                    bedrockEnabled = false,
                    preset = PerformancePreset.BALANCED,
                    performanceMode = true,
                    whitelistEnabled = whitelistEnabled,
                    eulaAccepted = true
                )
            ) { msg, pct ->
                onProgress(ModpackProgress(msg, fraction = pct))
            }

            val summary = applyMrpackToServer(server, tempMrpack, preserveUserConfigs = false, onProgress = onProgress)
            val updated = server.copy(
                modpackProjectId = "local",
                modpackVersionId = preview.mcVersion,
                modpackName = preview.name
            )
            repo.updateServer(updated)
            summary.copy(server = updated, recommendedRamMb = preview.recommendedRamMb)
        } finally {
            tempMrpack.delete()
        }
    }

    suspend fun createServerFromZipPack(
        uri: Uri,
        serverName: String,
        serverType: ServerType,
        mcVersion: String,
        ramMb: Int,
        eulaAccepted: Boolean,
        whitelistEnabled: Boolean = true,
        onProgress: (ModpackProgress) -> Unit
    ): ServerEntity = withContext(Dispatchers.IO) {
        if (!eulaAccepted) {
            throw IllegalStateException("Minecraft EULA must be accepted first.")
        }
        onProgress(ModpackProgress("Installing base ${serverType.displayName} $mcVersion server..."))
        val server = serverInstaller.createAndInstall(
            CreateServerRequest(
                name = serverName,
                type = serverType,
                mcVersion = mcVersion,
                template = ServerTemplate.SURVIVAL,
                ramMb = ramMb,
                bedrockEnabled = false,
                preset = PerformancePreset.BALANCED,
                performanceMode = true,
                whitelistEnabled = whitelistEnabled,
                eulaAccepted = true
            )
        ) { msg, pct ->
            onProgress(ModpackProgress(msg, fraction = pct))
        }

        onProgress(ModpackProgress("Extracting server pack .zip..."))
        val serverDir = File(server.folderPath)
        val canonical = serverDir.canonicalPath
        context.contentResolver.openInputStream(uri)?.use { inp ->
            ZipArchiveInputStream(inp).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val outFile = File(serverDir, entry.name)
                    if (!outFile.canonicalPath.startsWith(canonical)) {
                        throw SecurityException("Blocked path traversal in zip: ${entry.name}")
                    }
                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else if (!entry.name.equals("eula.txt", ignoreCase = true)) {
                        outFile.parentFile?.mkdirs()
                        FileOutputStream(outFile).use { out -> zis.copyTo(out) }
                    }
                    entry = zis.nextEntry
                }
            }
        } ?: throw IllegalStateException("Unable to read selected server pack .zip")

        val updated = server.copy(modpackProjectId = "zip", modpackName = serverName)
        repo.updateServer(updated)
        updated
    }

    suspend fun updateServerModpack(
        server: ServerEntity,
        onProgress: (ModpackProgress) -> Unit
    ): ModpackInstallSummary = withContext(Dispatchers.IO) {
        val projectId = server.modpackProjectId
            ?: throw IllegalStateException("This server is not linked to a Modrinth modpack.")
        if (projectId == "local" || projectId == "zip") {
            throw IllegalStateException("Local modpacks must be updated by importing a new pack.")
        }

        onProgress(ModpackProgress("Creating automatic safety backup..."))
        backupManager.createBackup(server, auto = true)

        val versions = ModrinthApi.getVersionsAll(projectId)
        val latest = versions.firstOrNull()
            ?: throw IllegalStateException("No updates found on Modrinth.")
        val file = latest.files.firstOrNull { it.filename.endsWith(".mrpack", true) }
            ?: latest.files.firstOrNull()
            ?: throw IllegalStateException("Latest release has no .mrpack file")

        val tempMrpack = File(context.cacheDir, "modpack-update-${latest.id}.mrpack")
        try {
            val (hash, algo) = bestHash(file.hashes)
            onProgress(ModpackProgress("Downloading ${file.filename}..."))
            Downloader.downloadFile(file.url, tempMrpack, hash, algo, file.filename)

            // Diff against old index and remove obsolete modpack files
            val serverDir = File(server.folderPath)
            val oldIndexFile = File(serverDir, INDEX_SNAPSHOT_NAME)
            val oldPaths = if (oldIndexFile.exists()) {
                runCatching {
                    HttpClients.json.decodeFromString<MrpackIndex>(oldIndexFile.readText())
                        .files.map { it.path }.toSet()
                }.getOrDefault(emptySet())
            } else emptySet()

            val newPreviewIndex = readIndexOnly(tempMrpack)
            val newPaths = newPreviewIndex.files.filter { it.env?.server != "unsupported" }.map { it.path }.toSet()
            val removedPaths = oldPaths - newPaths
            removedPaths.forEach { rel ->
                val target = File(serverDir, rel)
                if (target.canonicalPath.startsWith(serverDir.canonicalPath)) {
                    target.delete()
                }
            }

            val summary = applyMrpackToServer(server, tempMrpack, preserveUserConfigs = true, onProgress = onProgress)
            val updated = server.copy(modpackVersionId = latest.id)
            repo.updateServer(updated)
            summary.copy(server = updated)
        } finally {
            tempMrpack.delete()
        }
    }

    suspend fun reverifyModpackFiles(
        server: ServerEntity,
        onProgress: (ModpackProgress) -> Unit
    ): ModpackVerifyResult = withContext(Dispatchers.IO) {
        val serverDir = File(server.folderPath)
        val indexFile = File(serverDir, INDEX_SNAPSHOT_NAME)
        if (!indexFile.exists()) {
            throw IllegalStateException("No modpack manifest found in this server folder.")
        }
        val manifest = HttpClients.json.decodeFromString<MrpackIndex>(indexFile.readText())
        val serverFiles = manifest.files.filter { it.env?.server != "unsupported" }
        val skipped = manifest.files.size - serverFiles.size
        var checked = 0
        var repaired = 0

        for ((idx, entry) in serverFiles.withIndex()) {
            checked++
            val target = File(serverDir, entry.path)
            if (!target.canonicalPath.startsWith(serverDir.canonicalPath)) continue
            val (expectedHash, algo) = bestHash(entry.hashes)
            val needsRedownload = if (!target.exists()) {
                true
            } else if (!expectedHash.isNullOrBlank()) {
                !Downloader.computeHash(target, algo).equals(expectedHash, ignoreCase = true)
            } else false

            if (needsRedownload) {
                val url = entry.downloads.firstOrNull() ?: continue
                onProgress(
                    ModpackProgress(
                        stage = "Re-downloading missing/corrupted file ${target.name}...",
                        completedFiles = idx + 1,
                        totalFiles = serverFiles.size,
                        currentFile = target.name,
                        fraction = (idx + 1).toFloat() / serverFiles.size.coerceAtLeast(1)
                    )
                )
                downloadWithRetry(url, target, expectedHash, algo, target.name)
                repaired++
            }
        }
        ModpackVerifyResult(checked = checked, repaired = repaired, skippedClientOnly = skipped)
    }

    private suspend fun applyMrpackToServer(
        server: ServerEntity,
        mrpackFile: File,
        preserveUserConfigs: Boolean,
        onProgress: (ModpackProgress) -> Unit
    ): ModpackInstallSummary {
        val serverDir = File(server.folderPath)
        val canonicalServer = serverDir.canonicalPath
        var index: MrpackIndex? = null
        var overrideCount = 0

        onProgress(ModpackProgress("Unpacking modpack overrides..."))
        FileInputStream(mrpackFile).use { fis ->
            ZipArchiveInputStream(fis).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        when {
                            entry.name == "modrinth.index.json" -> {
                                val jsonStr = zis.readBytes().toString(Charsets.UTF_8)
                                index = HttpClients.json.decodeFromString<MrpackIndex>(jsonStr)
                            }
                            entry.name.startsWith("overrides/") || entry.name.startsWith("server-overrides/") -> {
                                val rel = entry.name
                                    .removePrefix("server-overrides/")
                                    .removePrefix("overrides/")
                                if (rel.isNotEmpty() && !rel.equals("eula.txt", ignoreCase = true)) {
                                    val target = File(serverDir, rel)
                                    if (!target.canonicalPath.startsWith(canonicalServer)) {
                                        throw SecurityException("Blocked path traversal in mrpack: $rel")
                                    }
                                    val isPreserved = preserveUserConfigs && (
                                        rel.startsWith("world") ||
                                            rel == "server.properties" ||
                                            rel == "ops.json" ||
                                            rel == "whitelist.json" ||
                                            rel == "banned-players.json" ||
                                            (rel.startsWith("config/") && target.exists())
                                        )
                                    if (!isPreserved) {
                                        target.parentFile?.mkdirs()
                                        FileOutputStream(target).use { out -> zis.copyTo(out) }
                                        overrideCount++
                                    }
                                }
                            }
                        }
                    }
                    entry = zis.nextEntry
                }
            }
        }

        val manifest = index ?: throw IllegalStateException("Invalid .mrpack: modrinth.index.json missing")
        File(serverDir, INDEX_SNAPSHOT_NAME).writeText(HttpClients.json.encodeToString(manifest))

        val serverFiles = manifest.files.filter { it.env?.server != "unsupported" }
        val skipped = manifest.files.size - serverFiles.size
        val total = serverFiles.size
        val completed = AtomicInteger(0)
        val semaphore = Semaphore(MAX_PARALLEL_DOWNLOADS)

        coroutineScope {
            serverFiles.map { entry ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        val url = entry.downloads.firstOrNull() ?: return@withPermit
                        val target = File(serverDir, entry.path)
                        if (!target.canonicalPath.startsWith(canonicalServer)) {
                            throw SecurityException("Blocked path traversal in mrpack index: ${entry.path}")
                        }
                        val (hash, algo) = bestHash(entry.hashes)
                        val alreadyValid = target.exists() &&
                            !hash.isNullOrBlank() &&
                            Downloader.computeHash(target, algo).equals(hash, ignoreCase = true)
                        if (!alreadyValid) {
                            downloadWithRetry(url, target, hash, algo, target.name)
                        }
                        val done = completed.incrementAndGet()
                        onProgress(
                            ModpackProgress(
                                stage = "Downloading modpack files ($done/$total)...",
                                completedFiles = done,
                                totalFiles = total,
                                currentFile = target.name,
                                fraction = done.toFloat() / total.coerceAtLeast(1)
                            )
                        )
                    }
                }
            }.awaitAll()
        }

        return ModpackInstallSummary(
            server = server,
            downloadedFiles = total,
            skippedClientOnly = skipped,
            overrideFiles = overrideCount,
            recommendedRamMb = recommendedRamMb(total)
        )
    }

    private suspend fun downloadWithRetry(
        url: String,
        destination: File,
        expectedHash: String?,
        algorithm: HashAlgorithm,
        label: String
    ) {
        var lastErr: Throwable? = null
        repeat(MAX_RETRIES) { attempt ->
            try {
                Downloader.downloadFile(url, destination, expectedHash, algorithm, label)
                return
            } catch (t: Throwable) {
                lastErr = t
                if (attempt < MAX_RETRIES - 1) {
                    kotlinx.coroutines.delay(800L * (attempt + 1))
                }
            }
        }
        throw lastErr ?: IllegalStateException("Failed to download $label")
    }

    private fun inspectMrpack(mrpackFile: File, categories: List<String> = emptyList()): ParsedModpackPreview {
        val manifest = readIndexOnly(mrpackFile)
        val mcVer = manifest.dependencies["minecraft"] ?: "1.21.4"
        val (type, resolvedVersion) = when {
            manifest.dependencies.containsKey("fabric-loader") -> ServerType.FABRIC to mcVer
            manifest.dependencies.containsKey("quilt-loader") -> ServerType.QUILT to mcVer
            manifest.dependencies.containsKey("neoforge") -> {
                val nfVer = manifest.dependencies["neoforge"].orEmpty()
                ServerType.NEOFORGE to if (nfVer.isNotBlank()) nfVer else mcVer
            }
            manifest.dependencies.containsKey("forge") -> {
                val forgeVer = manifest.dependencies["forge"].orEmpty()
                val full = if (forgeVer.contains("-")) forgeVer else "$mcVer-$forgeVer"
                ServerType.FORGE to full
            }
            else -> ServerType.FABRIC to mcVer
        }
        val serverCount = manifest.files.count { it.env?.server != "unsupported" }
        val clientSkipped = manifest.files.size - serverCount
        return ParsedModpackPreview(
            name = manifest.name.ifBlank { "Modpack Server" },
            mcVersion = resolvedVersion,
            serverType = type,
            serverFileCount = serverCount,
            clientSkippedCount = clientSkipped,
            recommendedRamMb = recommendedRamMb(serverCount, categories)
        )
    }

    private fun readIndexOnly(mrpackFile: File): MrpackIndex {
        FileInputStream(mrpackFile).use { fis ->
            ZipArchiveInputStream(fis).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && entry.name == "modrinth.index.json") {
                        val jsonStr = zis.readBytes().toString(Charsets.UTF_8)
                        return HttpClients.json.decodeFromString<MrpackIndex>(jsonStr)
                    }
                    entry = zis.nextEntry
                }
            }
        }
        throw IllegalStateException("Invalid .mrpack: modrinth.index.json not found")
    }

    private fun bestHash(hashes: Map<String, String>): Pair<String?, HashAlgorithm> {
        val sha512 = hashes["sha512"]
        if (!sha512.isNullOrBlank()) return sha512 to HashAlgorithm.SHA512
        val sha256 = hashes["sha256"]
        if (!sha256.isNullOrBlank()) return sha256 to HashAlgorithm.SHA256
        val sha1 = hashes["sha1"]
        if (!sha1.isNullOrBlank()) return sha1 to HashAlgorithm.SHA1
        return null to HashAlgorithm.SHA512
    }
}
