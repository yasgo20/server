package io.github.yassir.freemcserver.server

import java.io.File

sealed class CrashFixAction(val label: String) {
    data class RaiseRam(val extraMb: Int = 512) : CrashFixAction("Raise RAM (+$extraMb MB)")
    data object ChangePort : CrashFixAction("Use Next Free Port")
    data class SwitchJava(val javaMajor: Int) : CrashFixAction("Switch to Java $javaMajor")
    data object AcceptEula : CrashFixAction("Accept EULA")
    data object ResetProperties : CrashFixAction("Reset server.properties")
    data class DisableAddon(val folder: String, val nameHint: String) :
        CrashFixAction("Disable '$nameHint'")
    data object EnablePerformanceMode : CrashFixAction("Enable Performance Mode")
    data object OpenMods : CrashFixAction("Open Mods")
    data object OpenBackups : CrashFixAction("Open Backups")
    data object OpenRuntimeSettings : CrashFixAction("Check Java Runtime")
}

data class CrashDiagnosis(
    val id: String,
    val title: String,
    val cause: String,
    val fix: String,
    val action: CrashFixAction? = null
)

object OfflineCrashHelper {

    fun analyze(logs: List<String>, serverDir: File? = null): List<CrashDiagnosis> {
        val tail = logs.takeLast(400).joinToString("\n")
        val crashReportText = readLatestCrashReport(serverDir)
        val text = if (crashReportText.isNotBlank()) "$tail\n$crashReportText" else tail
        val results = mutableListOf<CrashDiagnosis>()

        // 1. EULA not accepted
        if (text.contains("You need to agree to the EULA", ignoreCase = true) ||
            text.contains("Failed to load eula.txt", ignoreCase = true)
        ) {
            results += CrashDiagnosis(
                id = "eula",
                title = "Minecraft EULA Not Accepted",
                cause = "eula.txt is missing or set to eula=false.",
                fix = "Accept the Mojang EULA so eula=true is written before starting.",
                action = CrashFixAction.AcceptEula
            )
        }

        // 2. OutOfMemoryError
        if (text.contains("OutOfMemoryError", ignoreCase = true) ||
            text.contains("Java heap space", ignoreCase = true) ||
            text.contains("GC overhead limit exceeded", ignoreCase = true)
        ) {
            results += CrashDiagnosis(
                id = "oom",
                title = "Out of Memory (RAM Exhausted)",
                cause = "The server ran out of allocated Java heap memory.",
                fix = "Increase the server's RAM allocation by 512 MB or remove heavy mods/plugins.",
                action = CrashFixAction.RaiseRam(512)
            )
        }

        // 3. Port already in use
        if (text.contains("Address already in use", ignoreCase = true) ||
            text.contains("FAILED TO BIND TO PORT", ignoreCase = true)
        ) {
            results += CrashDiagnosis(
                id = "port_in_use",
                title = "Port Already in Use",
                cause = "Another running server or app is already listening on this TCP port.",
                fix = "Stop the other server or switch this server to a different port.",
                action = CrashFixAction.ChangePort
            )
        }

        // 4. UnsupportedClassVersionError / Java version mismatch
        val classVerMatch = Regex("""class file version (\d+)\.0""").find(text)
        if (text.contains("UnsupportedClassVersionError", ignoreCase = true) || classVerMatch != null) {
            val majorClass = classVerMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
            val targetJava = when {
                majorClass != null && majorClass >= 65 -> 21
                majorClass != null && majorClass >= 61 -> 17
                else -> 21
            }
            results += CrashDiagnosis(
                id = "java_version",
                title = "Wrong Java Version",
                cause = "A server JAR, mod, or plugin was compiled for a newer Java runtime (Java $targetJava).",
                fix = "Switch this server's Java version to Java $targetJava and start again.",
                action = CrashFixAction.SwitchJava(targetJava)
            )
        }

        // 5. Missing dependency / required mod
        val missingModMatch = Regex(
            """(?:Requires mod|Mod ID:\s*'|requires\s+any\s+version\s+of\s+|Missing or unsupported mandatory dependencies[^'\n]*'?)([a-z0-9_-]{2,40})""",
            RegexOption.IGNORE_CASE
        ).find(text)
        if (missingModMatch != null ||
            text.contains("MissingLicenseException", true) ||
            text.contains("Incompatible mod set", true) ||
            text.contains("ModResolutionException", true)
        ) {
            val depName = missingModMatch?.groupValues?.getOrNull(1)
            val detail = if (!depName.isNullOrBlank()) "Missing or incompatible mod dependency: '$depName'." else
                "One or more installed mods require another mod or a different version."
            results += CrashDiagnosis(
                id = "missing_dep",
                title = "Missing Mod Dependency",
                cause = detail,
                fix = "Open the Mods tab to install the required dependency (e.g. Fabric API) or check incompatible mods.",
                action = CrashFixAction.OpenMods
            )
        }

        // 6. Mixin crash
        if (text.contains("MixinApplyError", ignoreCase = true) ||
            text.contains("MixinTransformerError", ignoreCase = true) ||
            text.contains("Critical injection failure", ignoreCase = true)
        ) {
            val jarHint = Regex("""from mod ([a-z0-9_.-]+)|([A-Za-z0-9_.-]+\.jar)""", RegexOption.IGNORE_CASE)
                .find(text)?.let { it.groupValues[1].ifBlank { it.groupValues[2] } }
            results += CrashDiagnosis(
                id = "mixin",
                title = "Mod Mixin Conflict",
                cause = if (!jarHint.isNullOrBlank()) {
                    "A bytecode mixin failed to apply (likely '$jarHint')."
                } else {
                    "Two mods are modifying the same Minecraft class or targeting the wrong MC version."
                },
                fix = "Disable the conflicting mod in the Mods tab and check that all mods match your Minecraft version.",
                action = if (!jarHint.isNullOrBlank()) CrashFixAction.DisableAddon("mods", jarHint) else CrashFixAction.OpenMods
            )
        }

        // 7. Corrupted world / region files
        if (text.contains("Failed to load chunk", ignoreCase = true) ||
            text.contains("RegionFile", ignoreCase = true) ||
            text.contains("level.dat", ignoreCase = true) && text.contains("Exception", ignoreCase = true) ||
            text.contains("Corrupted NBT", ignoreCase = true)
        ) {
            results += CrashDiagnosis(
                id = "world_corrupt",
                title = "Corrupted World or Region File",
                cause = "A chunk or region file in the world folder failed to decompress or parse.",
                fix = "Restore a recent backup from the Backups tab before restarting.",
                action = CrashFixAction.OpenBackups
            )
        }

        // 8. Invalid server.properties
        if (text.contains("server.properties", ignoreCase = true) &&
            (text.contains("NumberFormatException", ignoreCase = true) ||
                text.contains("IllegalArgumentException", ignoreCase = true) ||
                text.contains("Failed to store properties", ignoreCase = true))
        ) {
            results += CrashDiagnosis(
                id = "bad_properties",
                title = "Invalid server.properties",
                cause = "A value in server.properties has an invalid format (such as a non-numeric port).",
                fix = "Reset server.properties to clean defaults while keeping your world intact.",
                action = CrashFixAction.ResetProperties
            )
        }

        // 9. Plugin failed to enable
        val pluginErrMatch = Regex(
            """Error occurred while enabling ([A-Za-z0-9_.-]+)|Could not load 'plugins/([^']+\.jar)'""",
            RegexOption.IGNORE_CASE
        ).find(text)
        if (pluginErrMatch != null) {
            val pluginName = pluginErrMatch.groupValues[1].ifBlank { pluginErrMatch.groupValues[2] }
            results += CrashDiagnosis(
                id = "plugin_enable",
                title = "Plugin Failed to Load ($pluginName)",
                cause = "Plugin '$pluginName' threw an error during startup.",
                fix = "Disable or remove '$pluginName', or update it to a version matching your server.",
                action = CrashFixAction.DisableAddon("plugins", pluginName)
            )
        }

        // 10. Watchdog timeout / severe lag
        if (text.contains("A single server tick took", ignoreCase = true) ||
            text.contains("Considering it to be crashed", ignoreCase = true) ||
            text.contains("Watching Server", ignoreCase = true)
        ) {
            results += CrashDiagnosis(
                id = "watchdog",
                title = "Watchdog Timeout (Server Froze)",
                cause = "A single game tick took over 60 seconds, so Minecraft stopped the server.",
                fix = "Turn on Performance Mode to optimize mobile view distance, entity limits, and GC flags.",
                action = CrashFixAction.EnablePerformanceMode
            )
        }

        // 11. Native launcher / Java runtime issue
        if (text.contains("libmclauncher.so is not packaged", ignoreCase = true) ||
            text.contains("not packaged in", ignoreCase = true)
        ) {
            results += CrashDiagnosis(
                id = "missing_ndk_launcher",
                title = "APK Built Without Native Launcher",
                cause = "This APK does not contain libmclauncher.so because it was built without Android NDK + CMake (for example, in a cloud preview without NDK).",
                fix = "Build the APK using the GitHub Actions workflow (.github/workflows/build.yml) or Android Studio with NDK 27 + CMake 3.22.1 installed.",
                action = null
            )
        } else if (text.contains("libmclauncher.so", ignoreCase = true) ||
            text.contains("libjli.so", ignoreCase = true) ||
            text.contains("java.home", ignoreCase = true)
        ) {
            results += CrashDiagnosis(
                id = "runtime",
                title = "Java Runtime Issue",
                cause = "The ARM64 Java runtime or native launcher could not initialize.",
                fix = "Check Settings -> Java Runtimes to re-download or import a valid ARM64 JRE.",
                action = CrashFixAction.OpenRuntimeSettings
            )
        }

        if (results.isEmpty()) {
            val lastErrorLine = logs.lastOrNull {
                it.contains("ERROR", ignoreCase = true) ||
                    it.contains("FATAL", ignoreCase = true) ||
                    it.contains("Exception", ignoreCase = true)
            }?.take(220)
            results += CrashDiagnosis(
                id = "unknown",
                title = "Unexpected Shutdown",
                cause = lastErrorLine ?: "No known crash signature matched the recent console output.",
                fix = "Review the Console tab above for full stack traces, or try raising RAM / disabling recently added mods.",
                action = null
            )
        }

        return results
    }

    private fun readLatestCrashReport(serverDir: File?): String {
        if (serverDir == null) return ""
        val dir = File(serverDir, "crash-reports")
        if (!dir.exists() || !dir.isDirectory) return ""
        val newest = dir.listFiles()
            ?.filter { it.isFile }
            ?.maxByOrNull { it.lastModified() }
            ?: return ""
        return runCatching { newest.readLines().take(80).joinToString("\n") }.getOrDefault("")
    }
}
