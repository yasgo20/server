package io.github.yassir.freemcserver.content

import io.github.yassir.freemcserver.net.HttpClients
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.net.URLEncoder

@Serializable
data class HangarProjectsResponse(
    val result: List<HangarProject> = emptyList()
)

@Serializable
data class HangarProject(
    val name: String = "",
    val namespace: HangarNamespace = HangarNamespace(),
    val description: String = "",
    val stats: HangarStats = HangarStats()
)

@Serializable
data class HangarNamespace(
    val owner: String = "",
    val slug: String = ""
)

@Serializable
data class HangarStats(
    val downloads: Long = 0L
)

@Serializable
data class HangarVersionsResponse(
    val result: List<HangarVersion> = emptyList()
)

@Serializable
data class HangarVersion(
    val name: String = "",
    val downloads: Map<String, HangarPlatformDownload> = emptyMap()
)

@Serializable
data class HangarPlatformDownload(
    val downloadUrl: String? = null,
    val externalUrl: String? = null,
    val fileInfo: HangarFileInfo? = null
)

@Serializable
data class HangarFileInfo(
    val name: String = "",
    val sha256Hash: String = ""
)

object HangarApi {
    private const val BASE = "https://hangar.papermc.io/api/v1"

    suspend fun searchPaperPlugins(query: String): List<HangarProject> = withContext(Dispatchers.IO) {
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        val url = "$BASE/projects?q=$q&limit=25&platform=PAPER"
        val body = HttpClients.fetchString(url)
        HttpClients.json.decodeFromString<HangarProjectsResponse>(body).result
    }

    suspend fun getLatestPaperVersion(slug: String): HangarVersion? = withContext(Dispatchers.IO) {
        val url = "$BASE/projects/$slug/versions?platform=PAPER&limit=5"
        val body = HttpClients.fetchString(url)
        val list = HttpClients.json.decodeFromString<HangarVersionsResponse>(body).result
        list.firstOrNull { it.downloads["PAPER"]?.downloadUrl != null || it.downloads["PAPER"]?.externalUrl != null }
    }
}
