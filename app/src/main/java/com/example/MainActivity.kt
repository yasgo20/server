package com.example

import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.yassir.freemcserver.app.BlockHostApp
import io.github.yassir.freemcserver.data.model.AppLanguage
import io.github.yassir.freemcserver.data.prefs.UserSettings
import io.github.yassir.freemcserver.service.Notifications
import io.github.yassir.freemcserver.ui.navigation.BlockHostNavHost
import io.github.yassir.freemcserver.ui.theme.BlockHostTheme
import java.util.Locale

class MainActivity : ComponentActivity() {

    private var openServerId by mutableStateOf<String?>(null)
    private var openCrashHelper by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        openServerId = intent?.getStringExtra(Notifications.EXTRA_OPEN_SERVER_ID)
        openCrashHelper = intent?.getBooleanExtra(Notifications.EXTRA_OPEN_CRASH_HELPER, false) ?: false

        val container = (application as BlockHostApp).container
        setContent {
            val settings by container.prefs.settingsFlow.collectAsStateWithLifecycle(initialValue = UserSettings())
            val layoutDir = if (settings.language == AppLanguage.AR) LayoutDirection.Rtl else LayoutDirection.Ltr
            if (settings.language.code.isNotEmpty()) {
                val locale = Locale(settings.language.code)
                Locale.setDefault(locale)
                val cfg = Configuration(resources.configuration)
                cfg.setLocale(locale)
                @Suppress("DEPRECATION")
                resources.updateConfiguration(cfg, resources.displayMetrics)
            }

            CompositionLocalProvider(LocalLayoutDirection provides layoutDir) {
                BlockHostTheme(themeMode = settings.theme) {
                    BlockHostNavHost(
                        container = container,
                        initialOpenServerId = openServerId,
                        initialOpenCrashHelper = openCrashHelper
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openServerId = intent.getStringExtra(Notifications.EXTRA_OPEN_SERVER_ID)
        openCrashHelper = intent.getBooleanExtra(Notifications.EXTRA_OPEN_CRASH_HELPER, false)
    }
}
