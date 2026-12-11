package io.github.yassir.freemcserver.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.yassir.freemcserver.data.model.AppLanguage
import io.github.yassir.freemcserver.data.model.AppThemeMode
import io.github.yassir.freemcserver.data.model.TunnelMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "blockhost_settings")

data class UserSettings(
    val theme: AppThemeMode = AppThemeMode.SYSTEM,
    val language: AppLanguage = AppLanguage.SYSTEM,
    val eulaAccepted: Boolean = false,
    val onboardingDone: Boolean = false,
    val maxParallelServers: Int = 1,
    val defaultTunnel: TunnelMode = TunnelMode.NONE,
    val thermalGovernorEnabled: Boolean = true,
    val hotTempC: Int = 42,
    val coolTempC: Int = 38,
    val webDashboardEnabled: Boolean = false,
    val webDashboardPort: Int = 8080,
    val webDashboardPasswordHash: String = "",
    val discordWebhookUrl: String = "",
    val safBackupTreeUri: String = "",
    val autoBackupIntervalHours: Int = 0,
    val autoBackupKeepCount: Int = 5,
    val statusPageEnabled: Boolean = false,
    val frpConfig: String = "[common]\nserver_addr = example.com\nserver_port = 7000\n\n[mc]\ntype = tcp\nlocal_ip = 127.0.0.1\nlocal_port = 25565\nremote_port = 25565"
)

class AppPreferences(private val context: Context) {
    private object Keys {
        val THEME = stringPreferencesKey("theme")
        val LANGUAGE = stringPreferencesKey("language")
        val EULA_ACCEPTED = booleanPreferencesKey("eula_accepted")
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        val MAX_PARALLEL = intPreferencesKey("max_parallel_servers")
        val DEFAULT_TUNNEL = stringPreferencesKey("default_tunnel")
        val THERMAL_ENABLED = booleanPreferencesKey("thermal_governor_enabled")
        val HOT_TEMP = intPreferencesKey("hot_temp_c")
        val COOL_TEMP = intPreferencesKey("cool_temp_c")
        val WEB_ENABLED = booleanPreferencesKey("web_dashboard_enabled")
        val WEB_PORT = intPreferencesKey("web_dashboard_port")
        val WEB_PASS_HASH = stringPreferencesKey("web_dashboard_password_hash")
        val DISCORD_WEBHOOK = stringPreferencesKey("discord_webhook_url")
        val SAF_TREE_URI = stringPreferencesKey("saf_backup_tree_uri")
        val AUTO_BACKUP_HOURS = intPreferencesKey("auto_backup_hours")
        val AUTO_BACKUP_KEEP = intPreferencesKey("auto_backup_keep")
        val STATUS_PAGE_ENABLED = booleanPreferencesKey("status_page_enabled")
        val FRP_CONFIG = stringPreferencesKey("frp_config")
    }

    val settingsFlow: Flow<UserSettings> = context.dataStore.data.map { prefs ->
        UserSettings(
            theme = prefs[Keys.THEME]?.let { runCatching { AppThemeMode.valueOf(it) }.getOrNull() }
                ?: AppThemeMode.SYSTEM,
            language = prefs[Keys.LANGUAGE]?.let { runCatching { AppLanguage.valueOf(it) }.getOrNull() }
                ?: AppLanguage.SYSTEM,
            eulaAccepted = prefs[Keys.EULA_ACCEPTED] ?: false,
            onboardingDone = prefs[Keys.ONBOARDING_DONE] ?: false,
            maxParallelServers = prefs[Keys.MAX_PARALLEL] ?: 1,
            defaultTunnel = prefs[Keys.DEFAULT_TUNNEL]?.let { runCatching { TunnelMode.valueOf(it) }.getOrNull() }
                ?: TunnelMode.NONE,
            thermalGovernorEnabled = prefs[Keys.THERMAL_ENABLED] ?: true,
            hotTempC = prefs[Keys.HOT_TEMP] ?: 42,
            coolTempC = prefs[Keys.COOL_TEMP] ?: 38,
            webDashboardEnabled = prefs[Keys.WEB_ENABLED] ?: false,
            webDashboardPort = prefs[Keys.WEB_PORT] ?: 8080,
            webDashboardPasswordHash = prefs[Keys.WEB_PASS_HASH] ?: "",
            discordWebhookUrl = prefs[Keys.DISCORD_WEBHOOK] ?: "",
            safBackupTreeUri = prefs[Keys.SAF_TREE_URI] ?: "",
            autoBackupIntervalHours = prefs[Keys.AUTO_BACKUP_HOURS] ?: 0,
            autoBackupKeepCount = prefs[Keys.AUTO_BACKUP_KEEP] ?: 5,
            statusPageEnabled = prefs[Keys.STATUS_PAGE_ENABLED] ?: false,
            frpConfig = prefs[Keys.FRP_CONFIG] ?: UserSettings().frpConfig
        )
    }

    suspend fun current(): UserSettings = settingsFlow.first()

    suspend fun update(transform: suspend (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.dataStore.edit { transform(it) }
    }

    suspend fun setTheme(mode: AppThemeMode) = update { it[Keys.THEME] = mode.name }
    suspend fun setLanguage(lang: AppLanguage) = update { it[Keys.LANGUAGE] = lang.name }
    suspend fun setEulaAccepted(accepted: Boolean) = update { it[Keys.EULA_ACCEPTED] = accepted }
    suspend fun setOnboardingDone(done: Boolean) = update { it[Keys.ONBOARDING_DONE] = done }
    suspend fun setMaxParallelServers(max: Int) = update { it[Keys.MAX_PARALLEL] = max.coerceIn(1, 4) }
    suspend fun setDefaultTunnel(mode: TunnelMode) = update { it[Keys.DEFAULT_TUNNEL] = mode.name }
    suspend fun setThermalThresholds(enabled: Boolean, hot: Int, cool: Int) = update {
        it[Keys.THERMAL_ENABLED] = enabled
        it[Keys.HOT_TEMP] = hot
        it[Keys.COOL_TEMP] = cool
    }
    suspend fun setWebDashboard(enabled: Boolean, port: Int, passwordHash: String? = null) = update {
        it[Keys.WEB_ENABLED] = enabled
        it[Keys.WEB_PORT] = port
        if (passwordHash != null) it[Keys.WEB_PASS_HASH] = passwordHash
    }
    suspend fun setDiscordWebhookUrl(url: String) = update { it[Keys.DISCORD_WEBHOOK] = url.trim() }
    suspend fun setSafBackupTreeUri(uri: String) = update { it[Keys.SAF_TREE_URI] = uri }
    suspend fun setAutoBackup(hours: Int, keep: Int) = update {
        it[Keys.AUTO_BACKUP_HOURS] = hours
        it[Keys.AUTO_BACKUP_KEEP] = keep
    }
    suspend fun setStatusPageEnabled(enabled: Boolean) = update { it[Keys.STATUS_PAGE_ENABLED] = enabled }
    suspend fun setFrpConfig(config: String) = update { it[Keys.FRP_CONFIG] = config }
}
