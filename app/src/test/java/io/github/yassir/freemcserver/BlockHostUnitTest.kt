package io.github.yassir.freemcserver

import io.github.yassir.freemcserver.data.db.ServerEntity
import io.github.yassir.freemcserver.data.model.PerformancePreset
import io.github.yassir.freemcserver.data.model.ServerTemplate
import io.github.yassir.freemcserver.data.model.ServerType
import io.github.yassir.freemcserver.runtime.RuntimeSources
import io.github.yassir.freemcserver.server.CrashFixAction
import io.github.yassir.freemcserver.server.JvmPresets
import io.github.yassir.freemcserver.server.LogParser
import io.github.yassir.freemcserver.server.OfflineCrashHelper
import io.github.yassir.freemcserver.server.ServerPropertiesManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class BlockHostUnitTest {

    @Test
    fun `java major selection matches minecraft, forge, and neoforge version rules`() {
        assertEquals(21, RuntimeSources.requiredJavaMajor("1.21.4"))
        assertEquals(21, RuntimeSources.requiredJavaMajor("1.20.6"))
        assertEquals(21, RuntimeSources.requiredJavaMajor("1.20.5"))
        assertEquals(17, RuntimeSources.requiredJavaMajor("1.20.4"))
        assertEquals(17, RuntimeSources.requiredJavaMajor("1.17.1"))
        assertEquals(8, RuntimeSources.requiredJavaMajor("1.16.5"))
        assertEquals(8, RuntimeSources.requiredJavaMajor("1.12.2"))
        assertEquals(17, RuntimeSources.requiredJavaMajor("1.20.1-47.3.0"))
        assertEquals(21, RuntimeSources.requiredJavaMajor("21.4.123"))
    }

    @Test
    fun `log parser detects readiness, real joins and leaves, and blocks chat spoofing`() {
        assertTrue(LogParser.isServerReadyLine("[12:00:00 INFO]: Done (4.321s)! For help, type \"help\""))
        assertEquals("Steve", LogParser.parseJoinedPlayer("[12:01:00 INFO]: Steve joined the game"))
        assertEquals(".BedrockUser", LogParser.parseJoinedPlayer("[12:01:02 INFO] [Server thread/INFO]: .BedrockUser joined the game"))
        assertEquals("Steve", LogParser.parseLeftPlayer("[12:02:00 INFO]: Steve left the game"))
        assertNull(LogParser.parseJoinedPlayer("[12:03:00 INFO]: <Griefer> Steve joined the game"))
        assertNull(LogParser.parseLeftPlayer("[12:03:05 INFO]: <Griefer> Alex left the game"))
        assertEquals(19.95f, LogParser.parseTpsFromOutput("TPS from last 1m, 5m, 15m: *19.95, 20.0, 20.0") ?: 0f, 0.01f)
    }

    @Test
    fun `server properties and performance mode defaults protect mobile host`() {
        val dir = createTempDirectory("bh_test").toFile()
        try {
            val server = ServerEntity(
                id = "s1",
                name = "Test",
                type = ServerType.PAPER,
                mcVersion = "1.21.4",
                build = "1",
                javaMajor = 21,
                ramMb = 2048,
                port = 25565,
                rconPort = 25575,
                rconPassword = "secretpassword1234567890",
                bedrockEnabled = false,
                bedrockPort = 19132,
                autoRestart = true,
                preset = PerformancePreset.BALANCED,
                template = ServerTemplate.SURVIVAL,
                createdAt = 0L,
                lastStartedAt = 0L,
                folderPath = dir.absolutePath
            )
            assertTrue(server.performanceMode)
            assertTrue(server.whitelistEnabled)

            ServerPropertiesManager.ensureDefaultProperties(dir, server)
            ServerPropertiesManager.applyPerformanceConfigs(dir, server)
            val props = ServerPropertiesManager.readProperties(dir)
            assertEquals("true", props["enable-rcon"])
            assertEquals("25575", props["rcon.port"])
            assertEquals("false", props["broadcast-rcon-to-ops"])
            assertEquals("true", props["white-list"])
            assertEquals("8", props["view-distance"])
            assertEquals("6", props["simulation-distance"])
            assertEquals("false", props["sync-chunk-writes"])
            assertTrue(File(dir, "bukkit.yml").exists())
            assertTrue(File(dir, "spigot.yml").exists())
            assertTrue(File(dir, "config/paper-world-defaults.yml").exists())

            val args = JvmPresets.buildLaunchArgs(server, dir, File(dir, "tmp"))
            assertTrue(args.contains("-Xms2048M"))
            assertTrue(args.contains("-Xmx2048M"))
            assertFalse(args.contains("-XX:+AlwaysPreTouch"))
            assertTrue(args.contains("-XX:-UseStringDeduplication"))
            assertTrue(args.contains("nogui"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `offline crash helper diagnoses common minecraft failures accurately`() {
        val oom = OfflineCrashHelper.analyze(listOf("java.lang.OutOfMemoryError: Java heap space"))
        assertTrue(oom.any { it.id == "oom" && it.action is CrashFixAction.RaiseRam })

        val port = OfflineCrashHelper.analyze(listOf("**** FAILED TO BIND TO PORT! Address already in use"))
        assertTrue(port.any { it.id == "port_in_use" && it.action is CrashFixAction.ChangePort })

        val javaErr = OfflineCrashHelper.analyze(
            listOf("java.lang.UnsupportedClassVersionError: net/minecraft/server/Main has been compiled by a more recent version of the Java Runtime (class file version 65.0)")
        )
        assertTrue(javaErr.any { it.id == "java_version" && it.action == CrashFixAction.SwitchJava(21) })

        val watchdog = OfflineCrashHelper.analyze(listOf("[Server Watchdog/ERROR]: A single server tick took 60.02 seconds"))
        assertTrue(watchdog.any { it.id == "watchdog" && it.action is CrashFixAction.EnablePerformanceMode })
    }

    @Test
    fun `runtime fallback urls point to valid release assets for java 8, 17, and 21`() {
        listOf(8, 17, 21).forEach { major ->
            val urls = RuntimeSources.FALLBACK_URLS[major].orEmpty()
            assertTrue("Missing fallback URLs for Java $major", urls.isNotEmpty())
            assertTrue(urls.all { !it.contains("/releases/latest/download/") })
            assertTrue(urls.all { it.contains("arm64") && it.endsWith(".tar.xz") })
        }
    }
}
