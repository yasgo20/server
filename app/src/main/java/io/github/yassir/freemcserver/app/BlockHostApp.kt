package io.github.yassir.freemcserver.app

import android.app.Application
import io.github.yassir.freemcserver.service.Notifications

class BlockHostApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        Notifications.ensureChannels(this)
        container = AppContainer(this)
    }
}
