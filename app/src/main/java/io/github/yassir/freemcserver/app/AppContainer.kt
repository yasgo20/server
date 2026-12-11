package io.github.yassir.freemcserver.app

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import io.github.yassir.freemcserver.backup.BackupManager
import io.github.yassir.freemcserver.content.ContentInstaller
import io.github.yassir.freemcserver.content.ModpackManager
import io.github.yassir.freemcserver.data.db.BlockHostDatabase
import io.github.yassir.freemcserver.data.prefs.AppPreferences
import io.github.yassir.freemcserver.data.repo.ServerRepository
import io.github.yassir.freemcserver.runtime.RuntimeManager
import io.github.yassir.freemcserver.server.ServerInstaller
import io.github.yassir.freemcserver.server.UpgradeManager
import io.github.yassir.freemcserver.service.ProcessManager
import io.github.yassir.freemcserver.service.ServerService
import io.github.yassir.freemcserver.service.ThermalGovernor
import io.github.yassir.freemcserver.tunnel.TunnelManager
import io.github.yassir.freemcserver.web.WebDashboardServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Simple manual dependency injection container for BlockHost.
 */
class AppContainer(private val appContext: Context) {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val database: BlockHostDatabase = BlockHostDatabase.create(appContext)
    val prefs: AppPreferences = AppPreferences(appContext)
    val repo: ServerRepository = ServerRepository(
        context = appContext,
        serverDao = database.serverDao(),
        backupDao = database.backupDao(),
        taskDao = database.scheduledTaskDao(),
        contentDao = database.installedContentDao(),
        playerSessionDao = database.playerSessionDao()
    )
    val runtimeManager: RuntimeManager = RuntimeManager(appContext)
    val backupManager: BackupManager = BackupManager(appContext, repo, prefs)
    val contentInstaller: ContentInstaller = ContentInstaller(appContext, repo, backupManager)
    val serverInstaller: ServerInstaller = ServerInstaller(appContext, repo, runtimeManager, contentInstaller)
    val modpackManager: ModpackManager = ModpackManager(appContext, repo, backupManager, serverInstaller)
    val upgradeManager: UpgradeManager = UpgradeManager(repo, backupManager, runtimeManager)
    val tunnelManager: TunnelManager = TunnelManager(appContext, prefs)
    val thermalGovernor: ThermalGovernor = ThermalGovernor(appContext, prefs)

    private var boundService: ServerService? = null

    val processManager: ProcessManager = ProcessManager(
        context = appContext,
        repo = repo,
        prefs = prefs,
        runtimeManager = runtimeManager,
        thermalGovernor = thermalGovernor,
        tunnelManager = tunnelManager,
        onStateChanged = {
            boundService?.updateNotification()
        }
    )

    val webDashboard: WebDashboardServer = WebDashboardServer(
        repo = repo,
        prefs = prefs,
        processManager = processManager,
        onStartServer = { id -> ServerService.startServer(appContext, id) },
        onStopServer = { id -> ServerService.stopServer(appContext, id) }
    )

    private val serviceConn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as? ServerService.LocalBinder
            boundService = binder?.getService()
            boundService?.updateNotification()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            boundService = null
        }
    }

    init {
        appContext.bindService(
            Intent(appContext, ServerService::class.java),
            serviceConn,
            Context.BIND_AUTO_CREATE
        )
        appScope.launch {
            prefs.settingsFlow
                .map { it.webDashboardEnabled to it.webDashboardPort }
                .distinctUntilChanged()
                .collect { (enabled, port) ->
                    if (enabled) webDashboard.start(port) else webDashboard.stop()
                }
        }
    }
}
