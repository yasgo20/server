package io.github.yassir.freemcserver.runtime

import io.github.yassir.freemcserver.net.HttpClients
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/**
 * Official Android ARM64 OpenJDK runtime sources from AngelAuraMC/angelauramc-openjdk-build
 * (successor to PojavLauncherTeam/android-openjdk-build-multiarch) and legacy PojavLauncherTeam
 * releases for Java 17 & Java 8.
 */
object RuntimeSources {
    const val ANGELAURA_RELEASES_API =
        "https://api.github.com/repos/AngelAuraMC/angelauramc-openjdk-build/releases?per_page=20"
    const val POJAV_RELEASES_API =
        "https://api.github.com/repos/PojavLauncherTeam/android-openjdk-build-multiarch/releases?per_page=20"

    // Verified direct download URLs (checked live on GitHub Releases)
    val FALLBACK_URLS: Map<Int, List<String>> = mapOf(
        21 to listOf(
            "https://github.com/AngelAuraMC/angelauramc-openjdk-build/releases/download/download_jre21/jre21-android-arm64.tar.xz",
            "https://github.com/AngelAuraMC/angelauramc-openjdk-build/releases/download/download/jre21-android-arm64.tar.xz"
        ),
        17 to listOf(
            "https://github.com/AngelAuraMC/angelauramc-openjdk-build/releases/download/download_jre17/jre17-android-arm64.tar.xz",
            "https://github.com/AngelAuraMC/angelauramc-openjdk-build/releases/download/download/jre17-android-arm64.tar.xz",
            "https://github.com/PojavLauncherTeam/android-openjdk-build-multiarch/releases/download/jre17-ca01427/jre17-arm64-20220817-release.tar.xz"
        ),
        8 to listOf(
            "https://github.com/AngelAuraMC/angelauramc-openjdk-build/releases/download/download_jre8/jre8-android-arm64.tar.xz",
            "https://github.com/AngelAuraMC/angelauramc-openjdk-build/releases/download/download/jre8-android-arm64.tar.xz",
            "https://github.com/PojavLauncherTeam/android-openjdk-build-multiarch/releases/download/jre8-40df388/jre8-arm64-20220811-release.tar.xz"
        )
    )

    @Serializable
    private data class GitHubRelease(
        val tag_name: String = "",
        val assets: List<GitHubAsset> = emptyList()
    )

    @Serializable
    private data class GitHubAsset(
        val name: String = "",
        val browser_download_url: String = ""
    )

    /**
     * Selects the required Java major version for a given Minecraft version string:
     * - 1.20.5 and newer -> Java 21
     * - 1.17 to 1.20.4 -> Java 17
     * - 1.16.5 and older -> Java 8
     */
    fun requiredJavaMajor(mcVersion: String): Int {
        val clean = mcVersion.trim().substringBefore('-').substringBefore(' ')
        val parts = clean.split('.').mapNotNull { it.toIntOrNull() }
        if (parts.isEmpty()) return 21
        // NeoForge versions like 21.4.x or 20.6.x map to 1.21.4 / 1.20.6
        if (parts[0] >= 20) {
            return if (parts[0] == 20 && parts.getOrElse(1) { 0 } <= 4) 17 else 21
        }
        val minor = parts.getOrElse(1) { 21 }
        val patch = parts.getOrElse(2) { 0 }
        return when {
            minor > 20 -> 21
            minor == 20 && patch >= 5 -> 21
            minor >= 17 -> 17
            else -> 8
        }
    }

    suspend fun resolveRuntimeUrl(javaMajor: Int): String =
        resolveRuntimeUrls(javaMajor).first()

    suspend fun resolveRuntimeUrls(javaMajor: Int): List<String> = withContext(Dispatchers.IO) {
        val candidates = linkedSetOf<String>()
        val prefix = "jre$javaMajor-"

        fun queryApi(apiUrl: String) {
            runCatching {
                val body = HttpClients.fetchString(apiUrl)
                val releases = HttpClients.json.decodeFromString<List<GitHubRelease>>(body)
                releases.asSequence()
                    .flatMap { it.assets.asSequence() }
                    .filter { asset ->
                        val name = asset.name.lowercase()
                        name.startsWith(prefix) &&
                            !name.contains("ios") &&
                            (name.contains("arm64") || name.contains("aarch64")) &&
                            (name.endsWith(".tar.xz") || name.endsWith(".zip"))
                    }
                    .map { it.browser_download_url }
                    .forEach { candidates.add(it) }
            }
        }

        queryApi(ANGELAURA_RELEASES_API)
        if (javaMajor <= 17) {
            queryApi(POJAV_RELEASES_API)
        }

        FALLBACK_URLS[javaMajor]?.forEach { candidates.add(it) }

        if (candidates.isEmpty()) {
            throw IllegalStateException("No ARM64 runtime source configured for Java $javaMajor")
        }
        candidates.toList()
    }
}
