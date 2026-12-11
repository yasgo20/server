package io.github.yassir.freemcserver.server

import android.content.Context
import android.net.Uri
import io.github.yassir.freemcserver.content.ContentInstaller
import io.github.yassir.freemcserver.data.db.ServerEntity
import io.github.yassir.freemcserver.data.model.ContentKind
import io.github.yassir.freemcserver.data.model.PerformancePreset
import io.github.yassir.freemcserver.data.model.ServerTemplate
import io.github.yassir.freemcserver.data.model.ServerType
import io.github.yassir.freemcserver.data.model.TunnelMode
import io.github.yassir.freemcserver.data.repo.ServerRepository
import io.github.yassir.freemcserver.net.Downloader
import io.github.yassir.freemcserver.net.ServerSoftwareApi
import io.github.yassir.freemcserver.runtime.RuntimeManager
import io.github.yassir.freemcserver.runtime.RuntimeSources
import io.github.yassir.freemcserver.util.NetworkUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class CreateServerRequest(
    val name: String,
    val type: ServerType,
    val mcVersion: String,
    val template: ServerTemplate,
    val ramMb: Int,
    val bedrockEnabled: Boolean,
    val preset: PerformancePreset = PerformancePreset.BALANCED,
    val performanceMode: Boolean = true,
    val whitelistEnabled: Boolean = true,
    val tunnelMode: TunnelMode = TunnelMode.NONE,
    val customJarUri: Uri? = null,
    val eulaAccepted: Boolean
)

class ServerInstaller(
    private val context: Context,
    private val repo: ServerRepository,
    private val runtimeManager: RuntimeManager,
    private val contentInstaller: ContentInstaller
) {

    suspend fun createAndInstall(
        request: CreateServerRequest,
        onProgress: (String, Float) -> Unit
    ): ServerEntity = withContext(Dispatchers.IO) {
        if (!request.eulaAccepted) {
            throw IllegalStateException("Minecraft EULA must be accepted before installing server software.")
        }

        val id = UUID.randomUUID().toString()
        val serverDir = repo.serverDir(id)
        val (mcPort, rconPort) = repo.nextFreePorts()
        val javaMajor = RuntimeSources.requiredJavaMajor(request.mcVersion)
        val rconPassword = NetworkUtils.generateRandomSecret(24)

        val provisional = ServerEntity(
            id = id,
            name = request.name.trim().ifBlank { "My Server" },
            type = request.type,
            mcVersion = request.mcVersion,
            build = "",
            javaMajor = javaMajor,
            ramMb = request.ramMb,
            port = mcPort,
            rconPort = rconPort,
            rconPassword = rconPassword,
            bedrockEnabled = request.bedrockEnabled,
            bedrockPort = 19132,
            autoRestart = true,
            preset = request.preset,
            template = request.template,
            tunnelMode = request.tunnelMode,
            performanceMode = request.performanceMode,
            whitelistEnabled = request.whitelistEnabled,
            createdAt = System.currentTimeMillis(),
            lastStartedAt = 0L,
            folderPath = serverDir.absolutePath
        )

        var resolvedBuild = ""
        try {
            // 1. Ensure Java runtime
            val javaHome = runtimeManager.ensureRuntime(javaMajor) { msg, pct ->
                onProgress(msg, pct)
            }

            // 2. Write eula.txt ONLY after confirmed user acceptance
            File(serverDir, "eula.txt").writeText(
                "# Accepted inside BlockHost\neula=true\n"
            )

            // 3. Download or copy server jar / run installer
            if (request.type == ServerType.CUSTOM) {
                val uri = request.customJarUri
                    ?: throw IllegalStateException("Please pick a custom server .jar file.")
                onProgress("Copying custom server JAR...", -1f)
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(File(serverDir, "server.jar")).use { out ->
                        input.copyTo(out)
                    }
                } ?: throw IllegalStateException("Unable to read selected custom JAR")
                resolvedBuild = "custom"
            } else {
                onProgress("Resolving ${request.type.displayName} ${request.mcVersion}...", -1f)
                val info = ServerSoftwareApi.resolveDownload(request.type, request.mcVersion)
                resolvedBuild = info.buildLabel
                val targetJarName = when (request.type) {
                    ServerType.NEOFORGE -> "neoforge-installer.jar"
                    ServerType.FORGE -> "forge-installer.jar"
                    ServerType.QUILT -> "quilt-installer.jar"
                    else -> "server.jar"
                }
                val destJar = File(serverDir, targetJarName)
                onProgress("Downloading ${request.type.displayName} ${request.mcVersion}...", 0f)
                Downloader.downloadFile(
                    url = info.downloadUrl,
                    destination = destJar,
                    expectedHash = info.hash,
                    algorithm = info.hashAlgorithm,
                    label = targetJarName
                ) { p ->
                    onProgress("Downloading server JAR (${NetworkUtils.formatBytes(p.bytesRead)})...", p.fraction)
                }

                when (request.type) {
                    ServerType.NEOFORGE -> {
                        onProgress("Running NeoForge --installServer (this may take a few minutes)...", -1f)
                        runJavaInstaller(
                            javaHome = javaHome,
                            serverDir = serverDir,
                            args = listOf(
                                "-Djava.io.tmpdir=${context.cacheDir.absolutePath}",
                                "-jar",
                                destJar.absolutePath,
                                "--installServer"
                            ),
                            label = "NeoForge"
                        )
                    }
                    ServerType.FORGE -> {
                        onProgress("Running Forge --installServer (this may take a few minutes)...", -1f)
                        runJavaInstaller(
                            javaHome = javaHome,
                            serverDir = serverDir,
                            args = listOf(
                                "-Djava.io.tmpdir=${context.cacheDir.absolutePath}",
                                "-jar",
                                destJar.absolutePath,
                                "--installServer"
                            ),
                            label = "Forge"
                        )
                    }
                    ServerType.QUILT -> {
                        onProgress("Installing Quilt server ${request.mcVersion}...", -1f)
                        val loaderVer = info.buildLabel.removePrefix("quilt-")
                        val quiltArgs = mutableListOf(
                            "-Djava.io.tmpdir=${context.cacheDir.absolutePath}",
                            "-jar",
                            destJar.absolutePath,
                            "install",
                            "server",
                            request.mcVersion
                        )
                        if (loaderVer.isNotBlank()) {
                            quiltArgs.add(loaderVer)
                        }
                        quiltArgs.addAll(listOf("--download-server", "--install-dir=${serverDir.absolutePath}"))
                        runJavaInstaller(
                            javaHome = javaHome,
                            serverDir = serverDir,
                            args = quiltArgs,
                            label = "Quilt"
                        )
                    }
                    else -> Unit
                }
            }

            // 4. Write default server.properties + performance configs
            ServerPropertiesManager.ensureDefaultProperties(serverDir, provisional)
            if (provisional.performanceMode) {
                ServerPropertiesManager.applyPerformanceConfigs(serverDir, provisional)
            }

            // 5. Save server entity
            val finalEntity = provisional.copy(build = resolvedBuild)
            repo.saveServer(finalEntity)

            // 6. Install island template addons (BentoBox + matching addon on Paper/Spigot/Purpur)
            val addon = request.template.bentoBoxAddonSlug
            if (addon != null && (request.type == ServerType.PAPER ||
                    request.type == ServerType.SPIGOT ||
                    request.type == ServerType.PURPUR)
            ) {
                runCatching {
                    contentInstaller.installFromModrinth(finalEntity, "bentobox", "BentoBox", ContentKind.PLUGIN) {
                        onProgress(it, -1f)
                    }
                    contentInstaller.installFromModrinth(finalEntity, addon, request.template.label, ContentKind.PLUGIN) {
                        onProgress(it, -1f)
                    }
                }
            }

            // 7. Install Geyser + Floodgate if Bedrock cross-play is enabled
            if (request.bedrockEnabled && request.type != ServerType.VANILLA && request.type != ServerType.CUSTOM) {
                runCatching {
                    contentInstaller.installGeyserAndFloodgate(finalEntity) {
                        onProgress(it, -1f)
                    }
                }
            }

            onProgress("Server ready!", 1f)
            finalEntity
        } catch (t: Throwable) {
            serverDir.deleteRecursively()
            throw t
        }
    }

    private fun runJavaInstaller(
        javaHome: File,
        serverDir: File,
        args: List<String>,
        label: String
    ) {
        val launcher = File(context.applicationInfo.nativeLibraryDir, "libmclauncher.so")
        val javaBin = File(javaHome, "bin/java")
        val executablePath = when {
            launcher.exists() -> launcher.absolutePath
            javaBin.exists() -> {
                javaBin.setExecutable(true, false)
                javaBin.absolutePath
            }
            else -> throw IllegalStateException(
                "libmclauncher.so not found in ${context.applicationInfo.nativeLibraryDir}. " +
                    "Build via GitHub Actions (.github/workflows/build.yml with NDK 27 + CMake 3.22.1) to run the $label installer."
            )
        }
        val pb = ProcessBuilder(listOf(executablePath) + args)
        pb.directory(serverDir)
        pb.redirectErrorStream(true)
        val env = pb.environment()
        env["JAVA_HOME"] = javaHome.absolutePath
        env["HOME"] = serverDir.absolutePath
        env["TMPDIR"] = context.cacheDir.absolutePath
        env["LD_LIBRARY_PATH"] = listOf(
            "${javaHome.absolutePath}/lib",
            "${javaHome.absolutePath}/lib/server",
            "${javaHome.absolutePath}/lib/jli",
            "${javaHome.absolutePath}/lib/aarch64",
            "${javaHome.absolutePath}/lib/aarch64/jli",
            context.applicationInfo.nativeLibraryDir
        ).joinToString(":")

        val proc = try {
            pb.start()
        } catch (ioe: java.io.IOException) {
            if (!launcher.exists()) {
                throw IllegalStateException(
                    "libmclauncher.so is not packaged in this APK (built without NDK/CMake), " +
                        "and Android blocks executing bin/java directly (${ioe.message}). " +
                        "Build using .github/workflows/build.yml to run the $label installer."
                )
            }
            throw ioe
        }
        val output = proc.inputStream.bufferedReader().readText()
        val code = proc.waitFor()
        if (code != 0) {
            throw IllegalStateException("$label installer failed (exit $code):\n${output.takeLast(600)}")
        }
    }
}
