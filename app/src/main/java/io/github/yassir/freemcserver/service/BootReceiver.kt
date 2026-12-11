package io.github.yassir.freemcserver.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.yassir.freemcserver.app.BlockHostApp
import io.github.yassir.freemcserver.backup.TaskScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        val app = context.applicationContext as? BlockHostApp ?: return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                app.container.repo.getEnabledTasks().forEach { task ->
                    TaskScheduler.scheduleOrCancel(context, task)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
