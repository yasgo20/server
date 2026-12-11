package io.github.yassir.freemcserver.service

import android.content.Context
import android.os.Build
import android.os.PowerManager
import io.github.yassir.freemcserver.data.db.ServerEntity
import io.github.yassir.freemcserver.data.prefs.AppPreferences
import io.github.yassir.freemcserver.server.RconClient
import io.github.yassir.freemcserver.util.ProcStats

/**
 * Monitors battery temperature and Android PowerManager thermal status.
 * If the phone exceeds [hotTempC] or THERMAL_STATUS_SEVERE, lowers view/simulation distance by 2
 * (never below 4/3) via RCON and notifies the user. Restores after staying <= [coolTempC] for 5 minutes.
 */
class ThermalGovernor(
    private val context: Context,
    private val prefs: AppPreferences
) {
    private val throttledServers = mutableMapOf<String, Pair<Int, Int>>() // serverId -> (origView, origSim)
    private var coolSinceMs: Long? = null

    suspend fun evaluate(
        server: ServerEntity,
        rcon: RconClient?
    ): String? {
        val settings = prefs.current()
        if (!settings.thermalGovernorEnabled || rcon == null) return null

        val tempC = ProcStats.readBatteryTempC(context)
        val thermalStatus = ProcStats.readThermalStatus(context)
        val isSevere = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            thermalStatus >= PowerManager.THERMAL_STATUS_SEVERE

        val isHot = tempC >= settings.hotTempC || isSevere
        val isCool = tempC in 1f..settings.coolTempC.toFloat() && !isSevere

        if (isHot && server.id !in throttledServers) {
            coolSinceMs = null
            val origView = server.preset.viewDistance
            val origSim = server.preset.simulationDistance
            val step = if (server.performanceMode) 2 else 2
            val newView = (origView - step).coerceAtLeast(4)
            val newSim = (origSim - step).coerceAtLeast(3)
            throttledServers[server.id] = origView to origSim
            rcon.sendCommand("view-distance $newView")
            rcon.sendCommand("simulation-distance $newSim")
            Notifications.postAlert(
                context = context,
                title = "Thermal Governor Active",
                message = "${server.name}: phone reached ${tempC}°C — lowered view/simulation distance to $newView/$newSim.",
                idOffset = 5,
                serverId = server.id
            )
            return "[ThermalGovernor] Hot (${tempC}°C): lowered view-distance=$newView, simulation-distance=$newSim"
        }

        if (server.id in throttledServers) {
            if (isCool) {
                val now = System.currentTimeMillis()
                val since = coolSinceMs ?: now.also { coolSinceMs = it }
                if (now - since >= 5 * 60 * 1000L) {
                    val (origView, origSim) = throttledServers.remove(server.id) ?: return null
                    coolSinceMs = null
                    rcon.sendCommand("view-distance $origView")
                    rcon.sendCommand("simulation-distance $origSim")
                    Notifications.postAlert(
                        context = context,
                        title = "Thermal Governor Restored",
                        message = "${server.name}: cooled to ${tempC}°C — restored view/simulation distance to $origView/$origSim.",
                        idOffset = 6,
                        serverId = server.id
                    )
                    return "[ThermalGovernor] Cooled (${tempC}°C): restored view-distance=$origView, simulation-distance=$origSim"
                }
            } else {
                coolSinceMs = null
            }
        }
        return null
    }

    fun clearServer(serverId: String) {
        throttledServers.remove(serverId)
    }
}
