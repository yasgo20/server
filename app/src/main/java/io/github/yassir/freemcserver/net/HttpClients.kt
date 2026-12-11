package io.github.yassir.freemcserver.net

import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.util.concurrent.TimeUnit

object HttpClients {
    const val USER_AGENT = "yassir/BlockHost/1.0.0 (github.com/yassir/blockhost)"

    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private val userAgentInterceptor = Interceptor { chain ->
        val req = chain.request().newBuilder()
            .header("User-Agent", USER_AGENT)
            .build()
        chain.proceed(req)
    }

    val apiClient: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(userAgentInterceptor)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    val downloadClient: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(userAgentInterceptor)
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    fun fetchString(url: String): String {
        val request = okhttp3.Request.Builder().url(url).get().build()
        apiClient.newCall(request).execute().use { response: Response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("HTTP ${response.code} from $url: ${response.message}")
            }
            return response.body?.string()
                ?: throw IllegalStateException("Empty response body from $url")
        }
    }
}
