package io.github.yassir.freemcserver.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import io.github.yassir.freemcserver.data.model.ServerState

object Notifications {
    const val CHANNEL_STATUS = "blockhost_server_status"
    const val CHANNEL_ALERTS = "blockhost_server_alerts"
    const val FOREGROUND_NOTIFICATION_ID = 1001
    private const val ALERT_NOTIFICATION_ID_BASE = 2000

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val statusChannel = NotificationChannel(
            CHANNEL_STATUS,
            "Running Servers",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Persistent status for active Minecraft servers"
            setShowBadge(false)
        }
        val alertsChannel = NotificationChannel(
            CHANNEL_ALERTS,
            "Server Alerts",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Crash notifications and thermal warnings"
        }
        nm.createNotificationChannel(statusChannel)
        nm.createNotificationChannel(alertsChannel)
    }

    fun buildServiceNotification(
        context: Context,
        serverId: String?,
        serverName: String,
        state: ServerState,
        playersOnline: Int
    ): Notification {
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (serverId != null) putExtra(EXTRA_OPEN_SERVER_ID, serverId)
        }
        val openPending = PendingIntent.getActivity(
            context,
            10,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(context, ServerService::class.java).apply {
            action = ServerService.ACTION_STOP_ALL
        }
        val stopPending = PendingIntent.getService(
            context,
            11,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val statusLine = "${state.name.lowercase().replaceFirstChar { it.uppercase() }} • $playersOnline online"
        return NotificationCompat.Builder(context, CHANNEL_STATUS)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(serverName)
            .setContentText(statusLine)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPending)
            .addAction(0, context.getString(R.string.action_open_console), openPending)
            .addAction(0, context.getString(R.string.action_stop), stopPending)
            .build()
    }

    fun postAlert(
        context: Context,
        title: String,
        message: String,
        idOffset: Int = 1,
        serverId: String? = null
    ) {
        ensureChannels(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (serverId != null) putExtra(EXTRA_OPEN_SERVER_ID, serverId)
        }
        val openPending = PendingIntent.getActivity(
            context,
            20 + idOffset,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setAutoCancel(true)
            .setContentIntent(openPending)

        if (serverId != null) {
            val crashIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_SERVER_ID, serverId)
                putExtra(EXTRA_OPEN_CRASH_HELPER, true)
            }
            val crashPending = PendingIntent.getActivity(
                context,
                40 + idOffset,
                crashIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, context.getString(R.string.action_why_did_it_crash), crashPending)
        }
        nm.notify(ALERT_NOTIFICATION_ID_BASE + idOffset, builder.build())
    }

    const val EXTRA_OPEN_SERVER_ID = "open_server_id"
    const val EXTRA_OPEN_CRASH_HELPER = "open_crash_helper"
}
