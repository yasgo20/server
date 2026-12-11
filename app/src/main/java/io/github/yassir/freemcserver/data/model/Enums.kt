package io.github.yassir.freemcserver.data.model

enum class ServerType(
    val displayName: String,
    val supportsPlugins: Boolean,
    val supportsMods: Boolean
) {
    PAPER("Paper", supportsPlugins = true, supportsMods = false),
    SPIGOT("Spigot-compatible (Paper)", supportsPlugins = true, supportsMods = false),
    PURPUR("Purpur", supportsPlugins = true, supportsMods = false),
    FOLIA("Folia", supportsPlugins = true, supportsMods = false),
    FABRIC("Fabric", supportsPlugins = false, supportsMods = true),
    QUILT("Quilt", supportsPlugins = false, supportsMods = true),
    NEOFORGE("NeoForge", supportsPlugins = false, supportsMods = true),
    FORGE("Forge", supportsPlugins = false, supportsMods = true),
    VANILLA("Vanilla", supportsPlugins = false, supportsMods = false),
    VELOCITY("Velocity", supportsPlugins = true, supportsMods = false),
    CUSTOM("Custom JAR", supportsPlugins = true, supportsMods = true)
}

enum class ServerState {
    STOPPED,
    INSTALLING,
    STARTING,
    RUNNING,
    STOPPING,
    CRASHED
}

enum class PerformancePreset(
    val label: String,
    val viewDistance: Int,
    val simulationDistance: Int,
    val useAikarFlags: Boolean
) {
    LOW("Low (2 GB / Small)", viewDistance = 6, simulationDistance = 4, useAikarFlags = false),
    BALANCED("Balanced (Recommended)", viewDistance = 8, simulationDistance = 6, useAikarFlags = true),
    MAX("Max (High View)", viewDistance = 10, simulationDistance = 8, useAikarFlags = true)
}

enum class ServerTemplate(
    val label: String,
    val gamemode: String,
    val bentoBoxAddonSlug: String?
) {
    SURVIVAL("Survival", "survival", null),
    CREATIVE("Creative", "creative", null),
    SKYBLOCK("SkyBlock", "survival", "bskyblock"),
    ONEBLOCK("OneBlock", "survival", "aoneblock"),
    ACIDISLAND("AcidIsland", "survival", "acidisland"),
    CAVEBLOCK("CaveBlock", "survival", "caveblock")
}

enum class TunnelMode(val label: String) {
    NONE("LAN Only"),
    PLAYIT("playit.gg"),
    FRP("frp (BYO Config)"),
    TAILSCALE("Tailscale")
}

enum class TaskType(val label: String) {
    BACKUP("Backup"),
    RESTART("Restart (60s countdown)"),
    BROADCAST("Broadcast"),
    COMMAND("Console Command")
}

enum class ContentSource {
    MODRINTH,
    HANGAR,
    MANUAL
}

enum class ContentKind {
    MOD,
    PLUGIN,
    MODPACK,
    DATAPACK
}

enum class AppThemeMode {
    SYSTEM,
    DARK,
    LIGHT
}

enum class AppLanguage(val code: String, val label: String) {
    SYSTEM("", "System Default"),
    EN("en", "English"),
    FR("fr", "Français"),
    AR("ar", "العربية")
}
