package io.github.yassir.freemcserver.content

import io.github.yassir.freemcserver.data.model.ContentKind
import io.github.yassir.freemcserver.data.model.ServerType
import io.github.yassir.freemcserver.net.HttpClients
import io.github.yassir.freemcserver.net.ServerSoftwareApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.net.URLEncoder

enum class ModrinthSort(val apiValue: String, val label: String) {
    RELEVANCE("relevance", "Relevance"),
    DOWNLOADS("downloads", "Downloads"),
    FOLLOWS("follows", "Popular"),
    NEWEST("newest", "Newest"),
    UPDATED("updated", "Updated")
}

@Serializable
data class ModrinthSearchResponse(
    val hits: List<ModrinthHit> = emptyList(),
    @SerialName("total_hits") val totalHits: Int = 0
)

@Serializable
data class ModrinthHit(
    @SerialName("project_id") val projectId: String = "",
    val slug: String = "",
    val title: String = "",
    val description: String = "",
    val author: String = "",
    @SerialName("icon_url") val iconUrl: String? = null,
    val categories: List<String> = emptyList(),
    @SerialName("project_type") val projectType: String = "mod",
    @SerialName("client_side") val clientSide: String = "optional",
    @SerialName("server_side") val serverSide: String = "optional",
    val downloads: Long = 0L,
    val follows: Int = 0,
    @SerialName("date_modified") val dateModified: String = "",
    @SerialName("latest_version") val latestVersion: String = ""
)

@Serializable
data class ModrinthGalleryItem(
    val url: String = "",
    val featured: Boolean = false,
    val title: String? = null,
    val description: String? = null
)

@Serializable
data class ModrinthProjectDetail(
    val id: String = "",
    val slug: String = "",
    val title: String = "",
    val description: String = "",
    val body: String = "",
    @SerialName("icon_url") val iconUrl: String? = null,
    val categories: List<String> = emptyList(),
    @SerialName("client_side") val clientSide: String = "optional",
    @SerialName("server_side") val serverSide: String = "optional",
    val downloads: Long = 0L,
    val followers: Int = 0,
    val updated: String = "",
    val gallery: List<ModrinthGalleryItem> = emptyList(),
    @SerialName("game_versions") val gameVersions: List<String> = emptyList(),
    val loaders: List<String> = emptyList(),
    @SerialName("project_type") val projectType: String = "mod"
)

@Serializable
data class ModrinthDependency(
    @SerialName("version_id") val versionId: String? = null,
    @SerialName("project_id") val projectId: String? = null,
    @SerialName("file_name") val fileName: String? = null,
    @SerialName("dependency_type") val dependencyType: String = "required"
)

@Serializable
data class ModrinthVersion(
    val id: String = "",
    @SerialName("project_id") val projectId: String = "",
    val name: String = "",
    @SerialName("version_number") val versionNumber: String = "",
    val changelog: String? = null,
    @SerialName("version_type") val versionType: String = "release",
    @SerialName("date_published") val datePublished: String = "",
    @SerialName("game_versions") val gameVersions: List<String> = emptyList(),
    val loaders: List<String> = emptyList(),
    val dependencies: List<ModrinthDependency> = emptyList(),
    val files: List<ModrinthFile> = emptyList()
)

@Serializable
data class ModrinthFile(
    val hashes: Map<String, String> = emptyMap(),
    val url: String = "",
    val filename: String = "",
    val primary: Boolean = false,
    val size: Long = 0L
)

@Serializable
data class MrpackIndex(
    val formatVersion: Int = 1,
    val game: String = "minecraft",
    val versionId: String = "",
    val name: String = "",
    val summary: String? = null,
    val files: List<MrpackFileEntry> = emptyList(),
    val dependencies: Map<String, String> = emptyMap()
)

@Serializable
data class MrpackEnv(
    val client: String? = null,
    val server: String? = null
)

@Serializable
data class MrpackFileEntry(
    val path: String = "",
    val hashes: Map<String, String> = emptyMap(),
    val env: MrpackEnv? = null,
    val downloads: List<String> = emptyList(),
    val fileSize: Long = 0L
)

object ModrinthApi {
    private const val BASE = "https://api.modrinth.com/v2"

    fun loaderSlugsFor(type: ServerType): List<String> = when (type) {
        ServerType.PAPER, ServerType.SPIGOT -> listOf("paper", "spigot", "bukkit")
        ServerType.PURPUR -> listOf("purpur", "paper", "spigot", "bukkit")
        ServerType.FOLIA -> listOf("folia", "paper")
        ServerType.FABRIC -> listOf("fabric")
        ServerType.QUILT -> listOf("quilt", "fabric")
        ServerType.NEOFORGE -> listOf("neoforge")
        ServerType.FORGE -> listOf("forge")
        ServerType.VELOCITY -> listOf("velocity")
        ServerType.VANILLA, ServerType.CUSTOM -> emptyList()
    }

    fun cleanMcVersion(serverType: ServerType, mcVersion: String): String = when (serverType) {
        ServerType.NEOFORGE -> ServerSoftwareApi.neoForgeToMcVersion(mcVersion)
        ServerType.FORGE -> ServerSoftwareApi.forgeToMcVersion(mcVersion)
        else -> mcVersion
    }

    suspend fun search(
        query: String,
        serverType: ServerType?,
        mcVersion: String,
        kind: ContentKind,
        categories: List<String> = emptyList(),
        sort: ModrinthSort = ModrinthSort.DOWNLOADS,
        excludeClientOnly: Boolean = true,
        limit: Int = 25
    ): List<ModrinthHit> = withContext(Dispatchers.IO) {
        val facets = mutableListOf<String>()
        val projType = when (kind) {
            ContentKind.MOD -> "mod"
            ContentKind.PLUGIN -> "plugin"
            ContentKind.MODPACK -> "modpack"
            ContentKind.DATAPACK -> "datapack"
        }
        facets.add("[\"project_type:$projType\"]")

        if (excludeClientOnly && (kind == ContentKind.MOD || kind == ContentKind.MODPACK)) {
            facets.add("[\"server_side!=unsupported\"]")
        }

        if (serverType != null && (kind == ContentKind.MOD || kind == ContentKind.PLUGIN)) {
            val loaders = loaderSlugsFor(serverType)
            if (loaders.isNotEmpty()) {
                val orGroup = loaders.joinToString(",") { "\"categories:$it\"" }
                facets.add("[$orGroup]")
            }
        }

        if (categories.isNotEmpty()) {
            val catGroup = categories.joinToString(",") { "\"categories:$it\"" }
            facets.add("[$catGroup]")
        }

        if (mcVersion.isNotBlank() && serverType != ServerType.VELOCITY) {
            val cleanVer = if (serverType != null) cleanMcVersion(serverType, mcVersion) else mcVersion
            facets.add("[\"versions:$cleanVer\"]")
        }

        val facetsJson = "[${facets.joinToString(",")}]"
        val encodedQuery = URLEncoder.encode(query.trim(), "UTF-8")
        val encodedFacets = URLEncoder.encode(facetsJson, "UTF-8")
        val url = "$BASE/search?query=$encodedQuery&facets=$encodedFacets&index=${sort.apiValue}&limit=$limit"
        val body = HttpClients.fetchString(url)
        HttpClients.json.decodeFromString<ModrinthSearchResponse>(body).hits
    }

    suspend fun getProject(projectIdOrSlug: String): ModrinthProjectDetail = withContext(Dispatchers.IO) {
        val clean = parseModrinthSlugOrUrl(projectIdOrSlug)
        val body = HttpClients.fetchString("$BASE/project/$clean")
        HttpClients.json.decodeFromString<ModrinthProjectDetail>(body)
    }

    suspend fun getCompatibleVersions(
        projectIdOrSlug: String,
        serverType: ServerType,
        mcVersion: String
    ): List<ModrinthVersion> = withContext(Dispatchers.IO) {
        val cleanId = parseModrinthSlugOrUrl(projectIdOrSlug)
        val cleanVer = cleanMcVersion(serverType, mcVersion)
        val loaderList = loaderSlugsFor(serverType)
        val loadersParam = if (loaderList.isNotEmpty()) {
            loaderList.joinToString(",", "[", "]") { "\"$it\"" }
        } else null
        val params = buildList {
            if (loadersParam != null) add("loaders=${URLEncoder.encode(loadersParam, "UTF-8")}")
            if (cleanVer.isNotBlank() && serverType != ServerType.VELOCITY) {
                add("game_versions=${URLEncoder.encode("[\"$cleanVer\"]", "UTF-8")}")
            }
        }
        val query = if (params.isEmpty()) "" else "?" + params.joinToString("&")
        val body = HttpClients.fetchString("$BASE/project/$cleanId/version$query")
        HttpClients.json.decodeFromString<List<ModrinthVersion>>(body)
    }

    suspend fun getVersionsAll(projectIdOrSlug: String): List<ModrinthVersion> = withContext(Dispatchers.IO) {
        val cleanId = parseModrinthSlugOrUrl(projectIdOrSlug)
        val body = HttpClients.fetchString("$BASE/project/$cleanId/version")
        HttpClients.json.decodeFromString<List<ModrinthVersion>>(body)
    }

    fun parseModrinthSlugOrUrl(input: String): String {
        val trimmed = input.trim().removeSuffix("/")
        val regex = Regex("""modrinth\.com/(?:mod|plugin|modpack|datapack|project)/([A-Za-z0-9_-]+)""")
        return regex.find(trimmed)?.groupValues?.getOrNull(1) ?: trimmed
    }
}
