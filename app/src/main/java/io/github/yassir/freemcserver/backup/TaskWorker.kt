package io.github.yassir.freemcserver.backup

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.yassir.freemcserver.app.BlockHostApp
import io.github.yassir.freemcserver.data.db.ScheduledTaskEntity
import io.github.yassir.freemcserver.data.model.ServerState
import io.github.yassir.freemcserver.data.model.TaskType
import kotlinx.coroutines.delay
import java.util.concurrent.TimeUnit

class ScheduledTaskWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as? BlockHostApp)?.container ?: return Result.failure()
        val taskId = inputData.getString(KEY_TASK_ID) ?: return Result.failure()
        val serverId = inputData.getString(KEY_SERVER_ID) ?: return Result.failure()
        val typeName = inputData.getString(KEY_TASK_TYPE) ?: return Result.failure()
        val payload = inputData.getString(KEY_PAYLOAD).orEmpty()

        val server = container.repo.getServer(serverId) ?: return Result.success()
        val type = runCatching { TaskType.valueOf(typeName) }.getOrNull() ?: return Result.failure()
        val isRunning = container.processManager.stateFor(serverId) == ServerState.RUNNING

        return runCatching {
            when (type) {
                TaskType.BACKUP -> {
                    if (isRunning) {
                        container.processManager.sendCommand(serverId, "save-all")
                        delay(2000)
                    }
                    container.backupManager.createBackup(server, auto = true)
                }
                TaskType.BROADCAST -> {
                    if (isRunning && payload.isNotBlank()) {
                        container.processManager.sendCommand(serverId, "say $payload")
                    }
                }
                TaskType.COMMAND -> {
                    if (isRunning && payload.isNotBlank()) {
                        container.processManager.sendCommand(serverId, payload)
                    }
                }
                TaskType.RESTART -> {
                    if (isRunning) {
                        container.processManager.sendCommand(
                            serverId,
                            "say [BlockHost] Server restarting in 60 seconds!"
                        )
                        delay(30_000)
                        container.processManager.sendCommand(
                            serverId,
                            "say [BlockHost] Server restarting in 30 seconds!"
                        )
                        delay(20_000)
                        container.processManager.sendCommand(
                            serverId,
                            "say [BlockHost] Server restarting in 10 seconds!"
                        )
                        delay(10_000)
                        container.processManager.restartServer(server)
                    }
                }
            }
            Result.success()
        }.getOrElse {
            Result.retry()
        }
    }

    companion object {
        const val KEY_TASK_ID = "task_id"
        const val KEY_SERVER_ID = "server_id"
        const val KEY_TASK_TYPE = "task_type"
        const val KEY_PAYLOAD = "payload"
    }
}

object TaskScheduler {
    fun scheduleOrCancel(context: Context, task: ScheduledTaskEntity) {
        val wm = WorkManager.getInstance(context)
        val uniqueName = "blockhost_task_${task.id}"
        if (!task.enabled) {
            wm.cancelUniqueWork(uniqueName)
            return
        }

        val hours = parseHours(task.cronLike).coerceAtLeast(1L)
        val data = Data.Builder()
            .putString(ScheduledTaskWorker.KEY_TASK_ID, task.id)
            .putString(ScheduledTaskWorker.KEY_SERVER_ID, task.serverId)
            .putString(ScheduledTaskWorker.KEY_TASK_TYPE, task.type.name)
            .putString(ScheduledTaskWorker.KEY_PAYLOAD, task.payload)
            .build()

        val req = PeriodicWorkRequestBuilder<ScheduledTaskWorker>(hours, TimeUnit.HOURS)
            .setInputData(data)
            .build()

        wm.enqueueUniquePeriodicWork(uniqueName, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    fun cancel(context: Context, taskId: String) {
        WorkManager.getInstance(context).cancelUniqueWork("blockhost_task_$taskId")
    }

    private fun parseHours(cronLike: String): Long {
        if (cronLike.startsWith("every:")) {
            return cronLike.removePrefix("every:").removeSuffix("h").toLongOrNull() ?: 6L
        }
        return 24L
    }
}
