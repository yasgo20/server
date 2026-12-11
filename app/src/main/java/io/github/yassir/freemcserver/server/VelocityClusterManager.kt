package io.github.yassir.freemcserver.server

import io.github.yassir.freemcserver.data.db.ServerEntity
import io.github.yassir.freemcserver.util.NetworkUtils
import java.io.File

data class VelocityBackend(
    val name: String,
    val address: String // e.g. 192.168.1.42:25565
)

object VelocityClusterManager {

    /**
     * Writes `velocity.toml` and `forwarding.secret` for a Velocity proxy server with modern
     * forwarding enabled and returns the shared forwarding secret so backend Paper servers can use it.
     */
    fun configureCluster(
        velocityServer: ServerEntity,
        backends: List<VelocityBackend>,
        existingSecret: String? = null
    ): String {
        val dir = File(velocityServer.folderPath).apply { mkdirs() }
        val secret = existingSecret?.ifBlank { null } ?: NetworkUtils.generateRandomSecret(24)
        File(dir, "forwarding.secret").writeText(secret)

        val safeBackends = if (backends.isEmpty()) {
            listOf(VelocityBackend("lobby", "127.0.0.1:25566"))
        } else {
            backends
        }

        val sb = StringBuilder()
        sb.appendLine("config-version = \"2.7\"")
        sb.appendLine("bind = \"0.0.0.0:${velocityServer.port}\"")
        sb.appendLine("motd = \"${velocityServer.name} (Velocity Cluster)\"")
        sb.appendLine("show-max-players = 100")
        sb.appendLine("online-mode = true")
        sb.appendLine("player-info-forwarding-mode = \"modern\"")
        sb.appendLine("forwarding-secret-file = \"forwarding.secret\"")
        sb.appendLine()
        sb.appendLine("[servers]")
        safeBackends.forEach { b ->
            sb.appendLine("${b.name} = \"${b.address}\"")
        }
        sb.appendLine("try = [\"${safeBackends.first().name}\"]")
        sb.appendLine()
        sb.appendLine("[forced-hosts]")
        sb.appendLine()
        File(dir, "velocity.toml").writeText(sb.toString())
        return secret
    }

    /**
     * Updates a local Paper server's `config/paper-global.yml` to accept Velocity modern forwarding
     * with the given [secret] and sets `online-mode=false` in `server.properties`.
     */
    fun applySecretToLocalPaperBackend(paperServer: ServerEntity, secret: String) {
        val dir = File(paperServer.folderPath)
        val props = ServerPropertiesManager.readProperties(dir)
        props["online-mode"] = "false"
        ServerPropertiesManager.writeProperties(dir, props)

        val configDir = File(dir, "config").apply { mkdirs() }
        val paperGlobal = File(configDir, "paper-global.yml")
        val content = """
            proxies:
              velocity:
                enabled: true
                online-mode: true
                secret: "$secret"
        """.trimIndent() + "\n"
        paperGlobal.writeText(content)
    }
}
