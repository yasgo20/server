package io.github.yassir.freemcserver.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import io.github.yassir.freemcserver.app.BlockHostApp
import io.github.yassir.freemcserver.data.model.ServerState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground service (specialUse) that owns running Minecraft server processes,
 * holds PARTIAL_WAKE_LOCK + high-performance WifiLock, and keeps servers alive
 * when the UI is closed or the screen is off.
 */
class ServerService : Service() {

    inner class LocalBinder : Binder() {
        fun getService(): ServerService = this@ServerService
    }

    private val binder = LocalBinder()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onCreate() {
        super.onCreate()
        Notifications.ensureChannels(this)
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as BlockHostApp
        val container = app.container

        when (intent?.action) {
            ACTION_START_SERVER -> {
                val serverId = intent.getStringExtra(EXTRA_SERVER_ID)
                if (!serverId.isNullOrBlank()) {
                    acquireLocks()
                    promoteToForeground(serverId)
                    serviceScope.launch {
                        val server = container.repo.getServer(serverId)
                        if (server != null) {
                            container.processManager.startServer(server)
                        }
                    }
                }
            }
            ACTION_STOP_SERVER -> {
                val serverId = intent.getStringExtra(EXTRA_SERVER_ID)
                if (!serverId.isNullOrBlank()) {
                    container.processManager.stopServer(serverId)
                }
            }
            ACTION_FORCE_KILL -> {
                val serverId = intent.getStringExtra(EXTRA_SERVER_ID)
                if (!serverId.isNullOrBlank()) {
                    container.processManager.forceKillServer(serverId)
                }
            }
            ACTION_STOP_ALL -> {
                container.processManager.stopAll()
            }
        }
        return START_STICKY
    }

    fun updateNotification() {
        val container = (application as BlockHostApp).container
        val runtimes = container.processManager.runtimes.value
        val active = runtimes.values.firstOrNull {
            it.state == ServerState.RUNNING ||
                it.state == ServerState.STARTING ||
                it.state == ServerState.INSTALLING ||
                it.state == ServerState.STOPPING
        }

        if (active == null) {
            releaseLocks()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }

        serviceScope.launch {
            val server = container.repo.getServer(active.serverId)
            val notification = Notifications.buildServiceNotification(
                context = this@ServerService,
                serverId = active.serverId,
                serverName = server?.name ?: "BlockHost Server",
                state = active.state,
                playersOnline = active.onlinePlayers.size
            )
            startForeground(Notifications.FOREGROUND_NOTIFICATION_ID, notification)
        }
    }

    private fun promoteToForeground(serverId: String) {
        val notification = Notifications.buildServiceNotification(
            context = this,
            serverId = serverId,
            serverName = "BlockHost Server",
            state = ServerState.STARTING,
            playersOnline = 0
        )
        startForeground(Notifications.FOREGROUND_NOTIFICATION_ID, notification)
    }

    @Suppress("DEPRECATION")
    private fun acquireLocks() {
        if (wakeLock?.isHeld != true) {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BlockHost:ServerWakeLock").apply {
                setReferenceCounted(false)
                acquire()
            }
        }
        if (wifiLock?.isHeld != true) {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = wm.createWifiLock(mode, "BlockHost:ServerWifiLock").apply {
                setReferenceCounted(false)
                acquire()
            }
        }
    }

    private fun releaseLocks() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        runCatching { if (wifiLock?.isHeld == true) wifiLock?.release() }
    }

    override fun onDestroy() {
        releaseLocks()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START_SERVER = "io.github.yassir.freemcserver.START_SERVER"
        const val ACTION_STOP_SERVER = "io.github.yassir.freemcserver.STOP_SERVER"
        const val ACTION_FORCE_KILL = "io.github.yassir.freemcserver.FORCE_KILL"
        const val ACTION_STOP_ALL = "io.github.yassir.freemcserver.STOP_ALL"
        const val EXTRA_SERVER_ID = "server_id"

        fun startServer(context: Context, serverId: String) {
            val intent = Intent(context, ServerService::class.java).apply {
                action = ACTION_START_SERVER
                putExtra(EXTRA_SERVER_ID, serverId)
            }
            context.startForegroundService(intent)
        }

        fun stopServer(context: Context, serverId: String) {
            val intent = Intent(context, ServerService::class.java).apply {
                action = ACTION_STOP_SERVER
                putExtra(EXTRA_SERVER_ID, serverId)
            }
            context.startService(intent)
        }

        fun forceKill(context: Context, serverId: String) {
            val intent = Intent(context, ServerService::class.java).apply {
                action = ACTION_FORCE_KILL
                putExtra(EXTRA_SERVER_ID, serverId)
            }
            context.startService(intent)
        }
    }
}
