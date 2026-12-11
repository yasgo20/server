package io.github.yassir.freemcserver.server

import io.github.yassir.freemcserver.data.db.ServerEntity
import io.github.yassir.freemcserver.data.model.ServerType
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class PlayerJsonEntry(
    val uuid: String = "",
    val name: String = "",
    val level: Int = 4,
    val bypassesPlayerLimit: Boolean = false,
    val reason: String? = null
)

object ServerPropertiesManager {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    fun readProperties(serverDir: File): LinkedHashMap<String, String> {
        val file = File(serverDir, "server.properties")
        val map = linkedMapOf<String, String>()
        if (!file.exists()) return map
        file.readLines().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isNotEmpty() && !trimmed.startsWith("#")) {
                val idx = trimmed.indexOf('=')
                if (idx > 0) {
                    val key = trimmed.substring(0, idx).trim()
                    val value = trimmed.substring(idx + 1)
                    map[key] = value
                }
            }
        }
        return map
    }

    fun writeProperties(serverDir: File, props: Map<String, String>) {
        val file = File(serverDir, "server.properties")
        val sb = StringBuilder()
        sb.appendLine("# Minecraft server properties (managed by BlockHost)")
        props.forEach { (k, v) ->
            sb.appendLine("$k=$v")
        }
        file.writeText(sb.toString())
    }

    fun ensureDefaultProperties(serverDir: File, server: ServerEntity) {
        val props = readProperties(serverDir)
        props.putIfAbsent("motd", "${server.name} \\u00A77(Hosted on BlockHost)")
        props["server-port"] = server.port.toString()
        props["enable-rcon"] = "true"
        props["rcon.port"] = server.rconPort.toString()
        props["rcon.password"] = server.rconPassword
        props["broadcast-rcon-to-ops"] = "false"
        props.putIfAbsent("max-players", "20")
        props.putIfAbsent("gamemode", server.template.gamemode)
        props.putIfAbsent("difficulty", "normal")
        props.putIfAbsent("pvp", "true")
        props.putIfAbsent("online-mode", "true")
        props.putIfAbsent("white-list", if (server.whitelistEnabled) "true" else "false")
        props.putIfAbsent("spawn-protection", "16")
        props.putIfAbsent("level-name", "world")
        props.putIfAbsent("level-seed", "")
        props["view-distance"] = server.preset.viewDistance.toString()
        props["simulation-distance"] = server.preset.simulationDistance.toString()
        writeProperties(serverDir, props)
    }

    /**
     * Writes mobile-optimized Paper / Purpur / Spigot / Bukkit & server.properties settings
     * when Performance Mode is enabled. Safe to run repeatedly; preserves user edits outside tuned keys.
     */
    fun applyPerformanceConfigs(serverDir: File, server: ServerEntity) {
        val props = readProperties(serverDir)
        props["view-distance"] = server.preset.viewDistance.toString()
        props["simulation-distance"] = server.preset.simulationDistance.toString()
        props["network-compression-threshold"] = "256"
        props["sync-chunk-writes"] = "false"
        props["entity-broadcast-range-percentage"] = "80"
        props["max-tick-time"] = "60000"
        writeProperties(serverDir, props)

        if (server.type == ServerType.PAPER ||
            server.type == ServerType.SPIGOT ||
            server.type == ServerType.PURPUR ||
            server.type == ServerType.FOLIA
        ) {
            val bukkitFile = File(serverDir, "bukkit.yml")
            if (!bukkitFile.exists()) {
                bukkitFile.writeText(
                    """
                    # BlockHost Performance Mode defaults
                    spawn-limits:
                      monsters: 40
                      animals: 8
                      water-animals: 3
                      water-ambient: 4
                      water-underground-creature: 3
                      axolotls: 3
                      ambient: 1
                    chunk-gc:
                      period-in-ticks: 300
                    ticks-per:
                      animal-spawns: 400
                      monster-spawns: 4
                      water-spawns: 400
                      ambient-spawns: 400
                    """.trimIndent() + "\n"
                )
            }

            val spigotFile = File(serverDir, "spigot.yml")
            if (!spigotFile.exists()) {
                spigotFile.writeText(
                    """
                    # BlockHost Performance Mode defaults
                    world-settings:
                      default:
                        mob-spawn-range: 6
                        entity-activation-range:
                          animals: 16
                          monsters: 24
                          raiders: 48
                          misc: 8
                        merge-radius:
                          item: 4.0
                          exp: 6.0
                        ticks-per:
                          hopper-transfer: 8
                          hopper-check: 4
                        hopper-amount: 1
                    """.trimIndent() + "\n"
                )
            }

            val paperConfigDir = File(serverDir, "config").apply { mkdirs() }
            val paperWorldDefaults = File(paperConfigDir, "paper-world-defaults.yml")
            if (!paperWorldDefaults.exists()) {
                paperWorldDefaults.writeText(
                    """
                    # BlockHost Performance Mode defaults
                    chunks:
                      max-auto-save-chunks-per-tick: 8
                      prevent-moving-into-unloaded-chunks: true
                    entities:
                      spawning:
                        per-player-mob-spawns: true
                        despawn-ranges:
                          monster:
                            soft: 28
                            hard: 96
                      behavior:
                        disable-chest-cat-detection: true
                    collisions:
                      max-entity-collisions: 2
                      fix-entity-position-desync: true
                    misc:
                      redstone-implementation: ALTERNATE_CURRENT
                    """.trimIndent() + "\n"
                )
            }
        }
    }

    fun resetProperties(serverDir: File, server: ServerEntity) {
        val file = File(serverDir, "server.properties")
        if (file.exists()) file.delete()
        ensureDefaultProperties(serverDir, server)
        if (server.performanceMode) applyPerformanceConfigs(serverDir, server)
    }

    fun readPlayerListFile(serverDir: File, fileName: String): List<PlayerJsonEntry> {
        val file = File(serverDir, fileName)
        if (!file.exists()) return emptyList()
        return runCatching {
            json.decodeFromString<List<PlayerJsonEntry>>(file.readText())
        }.getOrDefault(emptyList())
    }

    fun writePlayerListFile(serverDir: File, fileName: String, entries: List<PlayerJsonEntry>) {
        val file = File(serverDir, fileName)
        file.writeText(json.encodeToString(entries))
    }

    fun addOfflinePlayerEntry(serverDir: File, fileName: String, playerName: String) {
        val current = readPlayerListFile(serverDir, fileName).toMutableList()
        if (current.none { it.name.equals(playerName, ignoreCase = true) }) {
            val pseudoUuid = java.util.UUID.nameUUIDFromBytes("OfflinePlayer:$playerName".toByteArray()).toString()
            current.add(PlayerJsonEntry(uuid = pseudoUuid, name = playerName))
            writePlayerListFile(serverDir, fileName, current)
        }
    }

    fun removeOfflinePlayerEntry(serverDir: File, fileName: String, playerName: String) {
        val filtered = readPlayerListFile(serverDir, fileName)
            .filterNot { it.name.equals(playerName, ignoreCase = true) }
        writePlayerListFile(serverDir, fileName, filtered)
    }
}
