package io.github.yassir.freemcserver.net

import io.github.yassir.freemcserver.data.model.ServerType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

data class ServerVersionInfo(
    val version: String,
    val recommended: Boolean = false,
    val buildLabel: String = "",
    val downloadUrl: String = "",
    val hash: String? = null,
    val hashAlgorithm: HashAlgorithm = HashAlgorithm.SHA256
)

data class GeyserDownloadInfo(
    val url: String,
    val sha256: String?,
    val fileName: String
)

// --- PaperMC Fill v3 ---
@Serializable
private data class FillProjectResponse(
    val versions: Map<String, List<String>> = emptyMap()
)

@Serializable
private data class FillBuildResponse(
    val id: Int = 0,
    val channel: String = "STABLE",
    val downloads: Map<String, FillDownload> = emptyMap()
)

@Serializable
private data class FillDownload(
    val name: String = "",
    val url: String = "",
    val checksums: FillChecksums = FillChecksums()
)

@Serializable
private data class FillChecksums(
    val sha256: String = ""
)

// --- Purpur v2 ---
@Serializable
private data class PurpurProjectResponse(
    val versions: List<String> = emptyList()
)

@Serializable
private data class PurpurBuildResponse(
    val build: String = "",
    val md5: String = ""
)

// --- Fabric / Quilt Meta ---
@Serializable
private data class MetaGameVersion(
    val version: String = "",
    val stable: Boolean = false
)

@Serializable
private data class MetaLoaderVersion(
    val version: String = "",
    val stable: Boolean = true
)

@Serializable
private data class MetaInstallerVersion(
    val version: String = "",
    val url: String = "",
    val stable: Boolean = true
)

// --- Mojang Piston Meta v2 ---
@Serializable
private data class MojangManifest(
    val latest: MojangLatest = MojangLatest(),
    val versions: List<MojangVersionEntry> = emptyList()
)

@Serializable
private data class MojangLatest(
    val release: String = "",
    val snapshot: String = ""
)

@Serializable
private data class MojangVersionEntry(
    val id: String = "",
    val type: String = "",
    val url: String = "",
    val sha1: String = ""
)

@Serializable
private data class MojangVersionDetail(
    val downloads: MojangDownloads = MojangDownloads()
)

@Serializable
private data class MojangDownloads(
    val server: MojangDownloadFile? = null
)

@Serializable
private data class MojangDownloadFile(
    val sha1: String = "",
    val size: Long = 0L,
    val url: String = ""
)

// --- GeyserMC v2 ---
@Serializable
private data class GeyserBuildResponse(
    val build: Int = 0,
    val downloads: Map<String, GeyserDownloadEntry> = emptyMap()
)

@Serializable
private data class GeyserDownloadEntry(
    val name: String = "",
    val sha256: String = ""
)

object ServerSoftwareApi {

    suspend fun fetchVersions(type: ServerType): List<ServerVersionInfo> = withContext(Dispatchers.IO) {
        when (type) {
            ServerType.PAPER, ServerType.SPIGOT -> fetchFillVersions("paper")
            ServerType.FOLIA -> fetchFillVersions("folia")
            ServerType.VELOCITY -> fetchFillVersions("velocity")
            ServerType.PURPUR -> fetchPurpurVersions()
            ServerType.FABRIC -> fetchFabricVersions()
            ServerType.QUILT -> fetchQuiltVersions()
            ServerType.NEOFORGE -> fetchNeoForgeVersions()
            ServerType.FORGE -> fetchForgeVersions()
            ServerType.VANILLA -> fetchVanillaVersions()
            ServerType.CUSTOM -> emptyList()
        }
    }

    suspend fun resolveDownload(type: ServerType, version: String): ServerVersionInfo =
        withContext(Dispatchers.IO) {
            when (type) {
                ServerType.PAPER, ServerType.SPIGOT -> resolveFillBuild("paper", version)
                ServerType.FOLIA -> resolveFillBuild("folia", version)
                ServerType.VELOCITY -> resolveFillBuild("velocity", version)
                ServerType.PURPUR -> resolvePurpurBuild(version)
                ServerType.FABRIC -> resolveFabricDownload(version)
                ServerType.QUILT -> resolveQuiltDownload(version)
                ServerType.NEOFORGE -> resolveNeoForgeDownload(version)
                ServerType.FORGE -> resolveForgeDownload(version)
                ServerType.VANILLA -> resolveVanillaDownload(version)
                ServerType.CUSTOM -> ServerVersionInfo(version = version)
            }
        }

    private fun fetchFillVersions(project: String): List<ServerVersionInfo> {
        val body = HttpClients.fetchString("https://fill.papermc.io/v3/projects/$project")
        val parsed = HttpClients.json.decodeFromString<FillProjectResponse>(body)
        val all = parsed.versions.values.flatten().distinct()
        val ordered = all.sortedWith(versionComparator).reversed()
        return ordered.mapIndexed { idx, ver ->
            ServerVersionInfo(
                version = ver,
                recommended = idx == 0 && !ver.contains("pre", ignoreCase = true) && !ver.contains("rc", ignoreCase = true)
            )
        }
    }

    private fun resolveFillBuild(project: String, version: String): ServerVersionInfo {
        val body = HttpClients.fetchString("https://fill.papermc.io/v3/projects/$project/versions/$version/builds")
        val builds = HttpClients.json.decodeFromString<List<FillBuildResponse>>(body)
        val chosen = builds.firstOrNull { it.channel == "RECOMMENDED" || it.channel == "STABLE" }
            ?: builds.firstOrNull()
            ?: throw IllegalStateException("No builds available for $project $version")
        val dl = chosen.downloads["server:default"]
            ?: chosen.downloads.values.firstOrNull()
            ?: throw IllegalStateException("No server jar download found for $project $version build ${chosen.id}")
        return ServerVersionInfo(
            version = version,
            recommended = chosen.channel == "RECOMMENDED" || chosen.channel == "STABLE",
            buildLabel = chosen.id.toString(),
            downloadUrl = dl.url,
            hash = dl.checksums.sha256.ifBlank { null },
            hashAlgorithm = HashAlgorithm.SHA256
        )
    }

    private fun fetchPurpurVersions(): List<ServerVersionInfo> {
        val body = HttpClients.fetchString("https://api.purpurmc.org/v2/purpur")
        val parsed = HttpClients.json.decodeFromString<PurpurProjectResponse>(body)
        val ordered = parsed.versions.reversed()
        return ordered.mapIndexed { idx, ver ->
            ServerVersionInfo(version = ver, recommended = idx == 0)
        }
    }

    private fun resolvePurpurBuild(version: String): ServerVersionInfo {
        val meta = HttpClients.fetchString("https://api.purpurmc.org/v2/purpur/$version/latest")
        val parsed = HttpClients.json.decodeFromString<PurpurBuildResponse>(meta)
        return ServerVersionInfo(
            version = version,
            recommended = true,
            buildLabel = parsed.build,
            downloadUrl = "https://api.purpurmc.org/v2/purpur/$version/latest/download",
            hash = parsed.md5.ifBlank { null },
            hashAlgorithm = HashAlgorithm.MD5
        )
    }

    private fun fetchFabricVersions(): List<ServerVersionInfo> {
        val body = HttpClients.fetchString("https://meta.fabricmc.net/v2/versions/game")
        val games = HttpClients.json.decodeFromString<List<MetaGameVersion>>(body)
        val stables = games.filter { it.stable }
        val latestStable = stables.firstOrNull()?.version
        return stables.map { g ->
            ServerVersionInfo(
                version = g.version,
                recommended = g.version == latestStable
            )
        }
    }

    private fun resolveFabricDownload(gameVersion: String): ServerVersionInfo {
        val loaderBody = HttpClients.fetchString("https://meta.fabricmc.net/v2/versions/loader")
        val loaders = HttpClients.json.decodeFromString<List<MetaLoaderVersion>>(loaderBody)
        val loader = loaders.firstOrNull { it.stable }?.version
            ?: loaders.firstOrNull()?.version
            ?: throw IllegalStateException("No Fabric loader version found")

        val instBody = HttpClients.fetchString("https://meta.fabricmc.net/v2/versions/installer")
        val installers = HttpClients.json.decodeFromString<List<MetaInstallerVersion>>(instBody)
        val installer = installers.firstOrNull { it.stable }?.version
            ?: installers.firstOrNull()?.version
            ?: throw IllegalStateException("No Fabric installer version found")

        val url = "https://meta.fabricmc.net/v2/versions/loader/$gameVersion/$loader/$installer/server/jar"
        return ServerVersionInfo(
            version = gameVersion,
            recommended = true,
            buildLabel = "loader-$loader",
            downloadUrl = url,
            hash = null
        )
    }

    private fun fetchQuiltVersions(): List<ServerVersionInfo> {
        val body = HttpClients.fetchString("https://meta.quiltmc.org/v3/versions/game")
        val games = HttpClients.json.decodeFromString<List<MetaGameVersion>>(body)
        val stables = games.filter { it.stable }
        val latestStable = stables.firstOrNull()?.version
        return stables.map { g ->
            ServerVersionInfo(
                version = g.version,
                recommended = g.version == latestStable
            )
        }
    }

    private fun resolveQuiltDownload(gameVersion: String): ServerVersionInfo {
        val loaderBody = HttpClients.fetchString("https://meta.quiltmc.org/v3/versions/loader")
        val loaders = HttpClients.json.decodeFromString<List<MetaLoaderVersion>>(loaderBody)
        val loader = loaders.firstOrNull { !it.version.contains("beta", true) }?.version
            ?: loaders.firstOrNull()?.version
            ?: throw IllegalStateException("No Quilt loader version found")

        val instBody = HttpClients.fetchString("https://meta.quiltmc.org/v3/versions/installer")
        val installers = HttpClients.json.decodeFromString<List<MetaInstallerVersion>>(instBody)
        val installer = installers.firstOrNull { it.url.isNotBlank() }
            ?: throw IllegalStateException("No Quilt installer version found")
        val sha256 = runCatching {
            HttpClients.fetchString("${installer.url}.sha256").trim().split(Regex("\\s+")).firstOrNull()
        }.getOrNull()

        return ServerVersionInfo(
            version = gameVersion,
            recommended = true,
            buildLabel = "quilt-$loader",
            downloadUrl = installer.url,
            hash = sha256?.ifBlank { null },
            hashAlgorithm = HashAlgorithm.SHA256
        )
    }

    private fun fetchNeoForgeVersions(): List<ServerVersionInfo> {
        val xml = HttpClients.fetchString(
            "https://maven.neoforged.net/releases/net/neoforged/neoforge/maven-metadata.xml"
        )
        val regex = Regex("<version>([^<]+)</version>")
        val versions = regex.findAll(xml).map { it.groupValues[1].trim() }.toList().reversed()
        val firstStable = versions.firstOrNull { !it.contains("alpha", true) }
        return versions.take(80).map { nfVer ->
            ServerVersionInfo(
                version = nfVer,
                recommended = nfVer == firstStable,
                buildLabel = nfVer
            )
        }
    }

    private fun resolveNeoForgeDownload(nfVersion: String): ServerVersionInfo {
        val jarUrl =
            "https://maven.neoforged.net/releases/net/neoforged/neoforge/$nfVersion/neoforge-$nfVersion-installer.jar"
        val sha256 = runCatching {
            HttpClients.fetchString("$jarUrl.sha256").trim().split(Regex("\\s+")).firstOrNull()
        }.getOrNull()
        return ServerVersionInfo(
            version = nfVersion,
            recommended = !nfVersion.contains("alpha", true),
            buildLabel = nfVersion,
            downloadUrl = jarUrl,
            hash = sha256,
            hashAlgorithm = HashAlgorithm.SHA256
        )
    }

    private fun fetchForgeVersions(): List<ServerVersionInfo> {
        val xml = HttpClients.fetchString(
            "https://maven.minecraftforge.net/net/minecraftforge/forge/maven-metadata.xml"
        )
        val regex = Regex("<version>([^<]+)</version>")
        val versions = regex.findAll(xml)
            .map { it.groupValues[1].trim() }
            .filter { it.contains('-') }
            .toList()
            .reversed()
        val first = versions.firstOrNull()
        return versions.take(100).map { forgeVer ->
            ServerVersionInfo(
                version = forgeVer,
                recommended = forgeVer == first,
                buildLabel = forgeVer.substringAfter('-')
            )
        }
    }

    private fun resolveForgeDownload(forgeVersion: String): ServerVersionInfo {
        val jarUrl =
            "https://maven.minecraftforge.net/net/minecraftforge/forge/$forgeVersion/forge-$forgeVersion-installer.jar"
        val sha1 = runCatching {
            HttpClients.fetchString("$jarUrl.sha1").trim().split(Regex("\\s+")).firstOrNull()
        }.getOrNull()
        return ServerVersionInfo(
            version = forgeVersion,
            recommended = true,
            buildLabel = forgeVersion.substringAfter('-'),
            downloadUrl = jarUrl,
            hash = sha1?.ifBlank { null },
            hashAlgorithm = HashAlgorithm.SHA1
        )
    }

    private fun fetchVanillaVersions(): List<ServerVersionInfo> {
        val body = HttpClients.fetchString("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json")
        val manifest = HttpClients.json.decodeFromString<MojangManifest>(body)
        return manifest.versions
            .filter { it.type == "release" }
            .map { entry ->
                ServerVersionInfo(
                    version = entry.id,
                    recommended = entry.id == manifest.latest.release
                )
            }
    }

    private fun resolveVanillaDownload(version: String): ServerVersionInfo {
        val manifestBody = HttpClients.fetchString("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json")
        val manifest = HttpClients.json.decodeFromString<MojangManifest>(manifestBody)
        val entry = manifest.versions.firstOrNull { it.id == version }
            ?: throw IllegalStateException("Vanilla version $version not found in Mojang manifest")
        val detailBody = HttpClients.fetchString(entry.url)
        val detail = HttpClients.json.decodeFromString<MojangVersionDetail>(detailBody)
        val serverDl = detail.downloads.server
            ?: throw IllegalStateException("Vanilla $version does not provide a dedicated server jar")
        return ServerVersionInfo(
            version = version,
            recommended = version == manifest.latest.release,
            buildLabel = "mojang",
            downloadUrl = serverDl.url,
            hash = serverDl.sha1.ifBlank { null },
            hashAlgorithm = HashAlgorithm.SHA1
        )
    }

    suspend fun resolveGeyserPlugin(project: String, platform: String): GeyserDownloadInfo =
        withContext(Dispatchers.IO) {
            val base = "https://download.geysermc.org/v2/projects/$project/versions/latest/builds/latest"
            val body = HttpClients.fetchString(base)
            val parsed = HttpClients.json.decodeFromString<GeyserBuildResponse>(body)
            val entry = parsed.downloads[platform]
                ?: throw IllegalStateException("GeyserMC $project has no download for platform '$platform'")
            GeyserDownloadInfo(
                url = "$base/downloads/$platform",
                sha256 = entry.sha256.ifBlank { null },
                fileName = entry.name.ifBlank { "$project-$platform.jar" }
            )
        }

    fun neoForgeToMcVersion(nfVersion: String): String {
        val parts = nfVersion.substringBefore('-').split('.')
        val major = parts.getOrNull(0)?.toIntOrNull() ?: return "1.21.4"
        val minor = parts.getOrNull(1)?.toIntOrNull() ?: 0
        return if (minor == 0) "1.$major" else "1.$major.$minor"
    }

    fun forgeToMcVersion(forgeVersion: String): String {
        return forgeVersion.substringBefore('-')
    }

    private val versionComparator = Comparator<String> { a, b ->
        val pa = a.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val pb = b.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val max = maxOf(pa.size, pb.size)
        for (i in 0 until max) {
            val va = pa.getOrElse(i) { 0 }
            val vb = pb.getOrElse(i) { 0 }
            if (va != vb) return@Comparator va.compareTo(vb)
        }
        a.compareTo(b)
    }
}
