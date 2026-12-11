package io.github.yassir.freemcserver.runtime

import android.content.Context
import android.net.Uri
import io.github.yassir.freemcserver.net.DownloadProgress
import io.github.yassir.freemcserver.net.Downloader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.zip.ZipArchiveInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.file.Files

class RuntimeManager(private val context: Context) {

    val runtimesDir: File
        get() = File(context.filesDir, "runtimes").apply { mkdirs() }

    fun runtimeDir(javaMajor: Int): File = File(runtimesDir, "jre-$javaMajor")

    fun installedMajors(): List<Int> {
        return listOf(8, 17, 21).filter { isRuntimeInstalled(it) }
    }

    fun isRuntimeInstalled(javaMajor: Int): Boolean {
        val dir = runtimeDir(javaMajor)
        if (!dir.exists()) return false
        return findLibJli(dir) != null
    }

    fun findLibJli(javaHome: File): File? {
        val candidates = listOf(
            "lib/libjli.so",
            "lib/jli/libjli.so",
            "lib/aarch64/jli/libjli.so",
            "lib/aarch64/libjli.so",
            "jre/lib/aarch64/jli/libjli.so"
        )
        return candidates.map { File(javaHome, it) }.firstOrNull { it.exists() }
    }

    suspend fun ensureRuntime(
        javaMajor: Int,
        onProgress: (String, Float) -> Unit = { _, _ -> }
    ): File = withContext(Dispatchers.IO) {
        val target = runtimeDir(javaMajor)
        if (isRuntimeInstalled(javaMajor)) return@withContext target

        onProgress("Resolving Java $javaMajor runtime URL...", -1f)
        val urls = RuntimeSources.resolveRuntimeUrls(javaMajor)
        var lastError: Throwable? = null
        var succeeded = false

        for ((index, url) in urls.withIndex()) {
            val ext = if (url.endsWith(".zip", ignoreCase = true)) "zip" else "tar.xz"
            val archiveFile = File(context.cacheDir, "jre-$javaMajor.$ext")
            val attemptResult = runCatching {
                val mirrorNote = if (index > 0) " (mirror ${index + 1})" else ""
                onProgress("Downloading Java $javaMajor (ARM64)$mirrorNote...", 0f)
                Downloader.downloadFile(
                    url = url,
                    destination = archiveFile,
                    label = "Java $javaMajor Runtime"
                ) { p: DownloadProgress ->
                    onProgress("Downloading Java $javaMajor (${p.bytesRead / (1024 * 1024)} MB)...", p.fraction)
                }

                onProgress("Extracting Java $javaMajor runtime...", -1f)
                extractArchive(archiveFile, target)
                archiveFile.delete()

                if (!isRuntimeInstalled(javaMajor)) {
                    throw IllegalStateException(
                        "Java $javaMajor extracted, but libjli.so was not found inside ${target.absolutePath}. " +
                            "Use 'Import JRE from file' with an ARM64 Android JRE archive."
                    )
                }
            }
            if (attemptResult.isSuccess) {
                succeeded = true
                break
            } else {
                archiveFile.delete()
                lastError = attemptResult.exceptionOrNull()
            }
        }

        if (!succeeded) {
            throw (lastError ?: IllegalStateException("Failed to download Java $javaMajor runtime."))
        }
        target
    }

    suspend fun importRuntimeFromUri(
        uri: Uri,
        javaMajor: Int,
        fileNameHint: String?,
        onProgress: (String) -> Unit = {}
    ): File = withContext(Dispatchers.IO) {
        val target = runtimeDir(javaMajor)
        val isZip = (fileNameHint ?: uri.toString()).lowercase().endsWith(".zip")
        val tempArchive = File(context.cacheDir, "imported-jre-$javaMajor.${if (isZip) "zip" else "tar.xz"}")
        onProgress("Copying selected runtime archive...")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(tempArchive).use { output ->
                input.copyTo(output)
            }
        } ?: throw IllegalStateException("Unable to open selected JRE file")

        onProgress("Extracting Java $javaMajor runtime...")
        extractArchive(tempArchive, target)
        tempArchive.delete()

        if (!isRuntimeInstalled(javaMajor)) {
            throw IllegalStateException(
                "Imported archive does not contain an ARM64 libjli.so for Java $javaMajor."
            )
        }
        target
    }

    private fun extractArchive(archive: File, destDir: File) {
        if (destDir.exists()) destDir.deleteRecursively()
        destDir.mkdirs()

        val name = archive.name.lowercase()
        FileInputStream(archive).use { fis ->
            val bis = BufferedInputStream(fis)
            if (name.endsWith(".zip")) {
                extractZip(bis, destDir)
            } else {
                XZCompressorInputStream(bis).use { xzis ->
                    extractTar(xzis, destDir)
                }
            }
        }
        flattenSingleRootIfNeeded(destDir)
    }

    private fun isSafeChildPath(canonicalDest: String, outFile: File): Boolean {
        val path = outFile.canonicalPath
        return path == canonicalDest || path.startsWith("$canonicalDest${File.separator}")
    }

    private fun extractTar(stream: InputStream, destDir: File) {
        val canonicalDest = destDir.canonicalPath
        TarArchiveInputStream(stream).use { tais ->
            var entry: TarArchiveEntry? = tais.nextEntry
            while (entry != null) {
                val outFile = File(destDir, entry.name)
                if (!isSafeChildPath(canonicalDest, outFile)) {
                    throw SecurityException("Blocked path traversal entry: ${entry.name}")
                }
                when {
                    entry.isDirectory -> outFile.mkdirs()
                    entry.isSymbolicLink -> {
                        outFile.parentFile?.mkdirs()
                        if (outFile.exists()) outFile.delete()
                        runCatching {
                            Files.createSymbolicLink(
                                outFile.toPath(),
                                java.nio.file.Paths.get(entry.linkName)
                            )
                        }
                    }
                    else -> {
                        outFile.parentFile?.mkdirs()
                        FileOutputStream(outFile).use { out ->
                            tais.copyTo(out)
                        }
                        if ((entry.mode and 0b001_000_000) != 0) {
                            outFile.setExecutable(true, false)
                        }
                    }
                }
                entry = tais.nextEntry
            }
        }
    }

    private fun extractZip(stream: InputStream, destDir: File) {
        val canonicalDest = destDir.canonicalPath
        ZipArchiveInputStream(stream).use { zais ->
            var entry = zais.nextEntry
            while (entry != null) {
                val outFile = File(destDir, entry.name)
                if (!isSafeChildPath(canonicalDest, outFile)) {
                    throw SecurityException("Blocked path traversal entry: ${entry.name}")
                }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { out ->
                        zais.copyTo(out)
                    }
                    if (entry.name.endsWith(".so") || entry.name.contains("/bin/")) {
                        outFile.setExecutable(true, false)
                    }
                }
                entry = zais.nextEntry
            }
        }
    }

    /**
     * Many JRE tarballs wrap contents inside a single top-level folder (e.g. `jre21-arm64/`).
     * Move its children up into [destDir] so `lib/libjli.so` sits directly under `jre-<major>/`.
     */
    private fun flattenSingleRootIfNeeded(destDir: File) {
        if (findLibJli(destDir) != null) return
        val children = destDir.listFiles()?.toList().orEmpty()
        if (children.size == 1 && children[0].isDirectory) {
            val nested = children[0]
            nested.listFiles()?.forEach { child ->
                child.renameTo(File(destDir, child.name))
            }
            nested.delete()
        }
    }
}
