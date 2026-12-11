package io.github.yassir.freemcserver.ui.screens.server

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import io.github.yassir.freemcserver.app.AppContainer

private enum class DetailTabKey {
    OVERVIEW,
    CONSOLE,
    PLAYERS,
    FILES,
    MODS,
    CONTENT,
    PROPERTIES,
    BACKUPS,
    SETTINGS
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerDetailScreen(
    serverId: String,
    initialTab: Int = 0,
    initialOpenCrashHelper: Boolean = false,
    container: AppContainer,
    onBack: () -> Unit,
    onOpenWorldMap: (String) -> Unit = {},
    onOpenGlobalSettings: () -> Unit = {}
) {
    val server by container.repo.observeServer(serverId).collectAsStateWithLifecycle(initialValue = null)
    val runtimes by container.processManager.runtimes.collectAsStateWithLifecycle()
    val tunnelStatus by container.tunnelManager.status.collectAsStateWithLifecycle()
    var selectedTab by rememberSaveable { mutableIntStateOf(initialTab.coerceAtLeast(0)) }

    val currentServer = server
    LaunchedEffect(currentServer?.id) {
        currentServer?.let { container.processManager.loadHistoricalLogs(it) }
    }

    val tabItems = buildList {
        add(DetailTabKey.OVERVIEW to stringResource(R.string.tab_overview))
        add(DetailTabKey.CONSOLE to stringResource(R.string.tab_console))
        add(DetailTabKey.PLAYERS to stringResource(R.string.tab_players))
        add(DetailTabKey.FILES to stringResource(R.string.tab_files))
        if (currentServer?.type?.supportsMods == true) {
            add(DetailTabKey.MODS to stringResource(R.string.tab_mods))
        }
        add(DetailTabKey.CONTENT to stringResource(R.string.tab_content))
        add(DetailTabKey.PROPERTIES to stringResource(R.string.tab_properties))
        add(DetailTabKey.BACKUPS to stringResource(R.string.tab_backups))
        add(DetailTabKey.SETTINGS to stringResource(R.string.tab_settings))
    }

    val safeIndex = selectedTab.coerceIn(0, (tabItems.size - 1).coerceAtLeast(0))
    if (safeIndex != selectedTab) {
        LaunchedEffect(tabItems.size) { selectedTab = safeIndex }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(currentServer?.name ?: "Server") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                }
            )
        }
    ) { padding ->
        if (currentServer == null) {
            Text(
                stringResource(R.string.server_not_found),
                modifier = Modifier.padding(padding).padding(24.dp)
            )
            return@Scaffold
        }
        val runtime = runtimes[currentServer.id]

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            ScrollableTabRow(selectedTabIndex = safeIndex, edgePadding = 8.dp) {
                tabItems.forEachIndexed { idx, (_, title) ->
                    Tab(
                        selected = safeIndex == idx,
                        onClick = { selectedTab = idx },
                        text = { Text(title) }
                    )
                }
            }
            when (tabItems[safeIndex].first) {
                DetailTabKey.OVERVIEW -> OverviewTab(
                    server = currentServer,
                    runtime = runtime,
                    tunnelStatus = tunnelStatus,
                    container = container,
                    initialOpenCrashHelper = initialOpenCrashHelper,
                    onOpenWorldMap = { onOpenWorldMap(currentServer.id) },
                    onOpenModsTab = {
                        val modsIdx = tabItems.indexOfFirst { it.first == DetailTabKey.MODS }
                        if (modsIdx >= 0) selectedTab = modsIdx
                    },
                    onOpenBackupsTab = {
                        val bkpIdx = tabItems.indexOfFirst { it.first == DetailTabKey.BACKUPS }
                        if (bkpIdx >= 0) selectedTab = bkpIdx
                    },
                    onOpenGlobalSettings = onOpenGlobalSettings
                )
                DetailTabKey.CONSOLE -> ConsoleTab(currentServer, runtime, container)
                DetailTabKey.PLAYERS -> PlayersTab(currentServer, runtime, container)
                DetailTabKey.FILES -> FilesTab(currentServer)
                DetailTabKey.MODS -> ModsTab(currentServer, container)
                DetailTabKey.CONTENT -> ContentTab(
                    server = currentServer,
                    container = container,
                    onOpenWorldMap = { onOpenWorldMap(currentServer.id) }
                )
                DetailTabKey.PROPERTIES -> PropertiesTab(currentServer)
                DetailTabKey.BACKUPS -> BackupsTab(currentServer, container)
                DetailTabKey.SETTINGS -> ServerSettingsTab(currentServer, container, onDeleted = onBack)
            }
        }
    }
}
