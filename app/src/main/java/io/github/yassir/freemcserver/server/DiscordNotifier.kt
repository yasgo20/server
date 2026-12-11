package io.github.yassir.freemcserver.server

import io.github.yassir.freemcserver.net.HttpClients
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.ConcurrentHashMap

/**
 * Sends rate-limited Discord webhook notifications for server lifecycle and player events.
 */
object DiscordNotifier {
    @Serializable
    private data class WebhookPayload(
        val username: String = "BlockHost",
        val content: String
    )

    private val lastSentPerKey = ConcurrentHashMap<String, Long>()
    private const val MIN_INTERVAL_MS = 3_000L

    suspend fun sendEvent(webhookUrl: String, key: String, message: String) {
        val url = webhookUrl.trim()
        if (url.isEmpty() || !url.startsWith("https://")) return

        val now = System.currentTimeMillis()
        val prev = lastSentPerKey[key] ?: 0L
        if (now - prev < MIN_INTERVAL_MS) return
        lastSentPerKey[key] = now

        withContext(Dispatchers.IO) {
            runCatching {
                val jsonBody = HttpClients.json.encodeToString(WebhookPayload(content = message))
                val req = Request.Builder()
                    .url(url)
                    .post(jsonBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()
                HttpClients.apiClient.newCall(req).execute().close()
            }
        }
    }
}
