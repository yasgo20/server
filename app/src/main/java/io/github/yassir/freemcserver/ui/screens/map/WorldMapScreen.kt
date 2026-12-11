package io.github.yassir.freemcserver.ui.screens.map

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import io.github.yassir.freemcserver.app.AppContainer
import io.github.yassir.freemcserver.data.model.ServerState
import io.github.yassir.freemcserver.service.ServerService
import io.github.yassir.freemcserver.ui.components.ErrorBannerWithCopy
import io.github.yassir.freemcserver.ui.components.shareText
import io.github.yassir.freemcserver.util.NetworkUtils
import kotlinx.coroutines.launch

@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorldMapScreen(
    serverId: String,
    container: AppContainer,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val server by container.repo.observeServer(serverId).collectAsStateWithLifecycle(initialValue = null)
    val installed by container.repo.observeInstalledContent(serverId).collectAsStateWithLifecycle(initialValue = emptyList())
    val runtimes by container.processManager.runtimes.collectAsStateWithLifecycle()

    val currentServer = server
    val isRunning = runtimes[serverId]?.state == ServerState.RUNNING
    val blueMapInstalled = installed.any {
        it.enabled && (it.projectId.equals("bluemap", true) || it.fileName.contains("bluemap", true))
    }
    val lanIp = remember { NetworkUtils.getLocalIpv4Address() }
    val shareUrl = "http://$lanIp:8100"

    var installing by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.world_map_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    if (blueMapInstalled && isRunning) {
                        IconButton(onClick = { webViewRef?.reload() }) {
                            Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.refresh))
                        }
                    }
                    IconButton(onClick = { shareText(context, shareUrl) }) {
                        Icon(Icons.Default.Share, contentDescription = stringResource(R.string.share))
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            errorMsg?.let {
                ErrorBannerWithCopy(it, modifier = Modifier.padding(12.dp)) { errorMsg = null }
            }
            statusText?.let {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(it, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp), style = MaterialTheme.typography.bodySmall)
            }

            if (currentServer == null) {
                Text(stringResource(R.string.server_not_found), modifier = Modifier.padding(16.dp))
                return@Scaffold
            }

            if (blueMapInstalled && isRunning) {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("LAN share URL: $shareUrl", style = MaterialTheme.typography.bodySmall)
                    }
                }

                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            settings.domStorageEnabled = true
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): Boolean {
                                    val host = request?.url?.host ?: return true
                                    return host != "127.0.0.1" && host != "localhost"
                                }
                            }
                            loadUrl("http://127.0.0.1:8100")
                            webViewRef = this
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Column(
                    modifier = Modifier.fillMaxSize().padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                        )
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                stringResource(R.string.world_map_bluemap_setup),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "BlueMap renders an interactive 3D map of your server world at http://127.0.0.1:8100 (and $shareUrl on LAN).",
                                style = MaterialTheme.typography.bodySmall
                            )
                            if (!blueMapInstalled) {
                                Button(
                                    enabled = !installing,
                                    onClick = {
                                        scope.launch {
                                            installing = true
                                            errorMsg = null
                                            statusText = "Installing BlueMap..."
                                            runCatching {
                                                container.contentInstaller.installBlueMap(currentServer) { statusText = it }
                                            }.onFailure { errorMsg = it.message }
                                            statusText = null
                                            installing = false
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Default.Download, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Install BlueMap")
                                }
                            } else if (!isRunning) {
                                Text(
                                    "BlueMap is installed! Start the server to view the live 3D map.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Button(
                                    onClick = { ServerService.startServer(context, currentServer.id) },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(R.string.action_start))
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            OutlinedButton(
                                onClick = { shareText(context, shareUrl) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Share, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Share Map URL ($shareUrl)")
                            }
                        }
                    }
                }
            }
        }
    }
}
