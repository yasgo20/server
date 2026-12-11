package io.github.yassir.freemcserver.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest

enum class HashAlgorithm(val jcaName: String) {
    SHA512("SHA-512"),
    SHA256("SHA-256"),
    SHA1("SHA-1"),
    MD5("MD5")
}

data class DownloadProgress(
    val bytesRead: Long,
    val totalBytes: Long,
    val label: String = ""
) {
    val fraction: Float
        get() = if (totalBytes > 0L) (bytesRead.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else -1f
}

object Downloader {

    /**
     * Streams [url] into [destination] atomically via a `.part` file, emitting progress updates
     * and verifying [expectedHash] using [algorithm] when provided.
     */
    suspend fun downloadFile(
        url: String,
        destination: File,
        expectedHash: String? = null,
        algorithm: HashAlgorithm = HashAlgorithm.SHA256,
        label: String = destination.name,
        onProgress: (DownloadProgress) -> Unit = {}
    ): File = withContext(Dispatchers.IO) {
        destination.parentFile?.mkdirs()
        val tempFile = File(destination.parentFile, "${destination.name}.part")
        if (tempFile.exists()) tempFile.delete()

        val request = Request.Builder().url(url).get().build()
        HttpClients.downloadClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("Download failed (HTTP ${response.code}) for $url")
            }
            val body = response.body ?: throw IllegalStateException("Empty download body from $url")
            val total = body.contentLength()
            var downloaded = 0L
            val buffer = ByteArray(16 * 1024)

            body.byteStream().use { input ->
                FileOutputStream(tempFile).use { output ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        onProgress(DownloadProgress(downloaded, total, label))
                    }
                    output.flush()
                }
            }
        }

        if (!expectedHash.isNullOrBlank()) {
            val actual = computeHash(tempFile, algorithm)
            if (!actual.equals(expectedHash.trim(), ignoreCase = true)) {
                tempFile.delete()
                throw SecurityException(
                    "${algorithm.jcaName} verification failed for ${destination.name}: expected $expectedHash, got $actual"
                )
            }
        }

        if (destination.exists()) destination.delete()
        if (!tempFile.renameTo(destination)) {
            tempFile.copyTo(destination, overwrite = true)
            tempFile.delete()
        }
        destination
    }

    fun computeHash(file: File, algorithm: HashAlgorithm): String {
        val digest = MessageDigest.getInstance(algorithm.jcaName)
        val buffer = ByteArray(16 * 1024)
        FileInputStream(file).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
