package io.github.yassir.freemcserver.data.repo

import android.content.Context
import io.github.yassir.freemcserver.data.db.BackupDao
import io.github.yassir.freemcserver.data.db.BackupEntity
import io.github.yassir.freemcserver.data.db.InstalledContentDao
import io.github.yassir.freemcserver.data.db.InstalledContentEntity
import io.github.yassir.freemcserver.data.db.PlayerSessionDao
import io.github.yassir.freemcserver.data.db.PlayerSessionEntity
import io.github.yassir.freemcserver.data.db.ScheduledTaskDao
import io.github.yassir.freemcserver.data.db.ScheduledTaskEntity
import io.github.yassir.freemcserver.data.db.ServerDao
import io.github.yassir.freemcserver.data.db.ServerEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File

class ServerRepository(
    private val context: Context,
    private val serverDao: ServerDao,
    private val backupDao: BackupDao,
    private val taskDao: ScheduledTaskDao,
    private val contentDao: InstalledContentDao,
    private val playerSessionDao: PlayerSessionDao
) {
    val serversRoot: File get() = File(context.filesDir, "servers").apply { mkdirs() }
    val backupsRoot: File get() = File(context.filesDir, "backups").apply { mkdirs() }
    val runtimesRoot: File get() = File(context.filesDir, "runtimes").apply { mkdirs() }

    fun observeServers(): Flow<List<ServerEntity>> = serverDao.observeAll()
    fun observeServer(id: String): Flow<ServerEntity?> = serverDao.observeById(id)
    suspend fun getServer(id: String): ServerEntity? = serverDao.getById(id)
    suspend fun getAllServers(): List<ServerEntity> = serverDao.getAll()

    suspend fun saveServer(server: ServerEntity) = serverDao.insert(server)
    suspend fun updateServer(server: ServerEntity) = serverDao.update(server)

    suspend fun deleteServer(server: ServerEntity) = withContext(Dispatchers.IO) {
        backupDao.deleteAllForServer(server.id)
        taskDao.deleteAllForServer(server.id)
        contentDao.deleteAllForServer(server.id)
        playerSessionDao.deleteAllForServer(server.id)
        serverDao.deleteById(server.id)
        File(server.folderPath).deleteRecursively()
        File(backupsRoot, server.id).deleteRecursively()
    }

    fun serverDir(serverId: String): File = File(serversRoot, serverId).apply { mkdirs() }
    fun backupDir(serverId: String): File = File(backupsRoot, serverId).apply { mkdirs() }

    fun observeBackups(serverId: String): Flow<List<BackupEntity>> = backupDao.observeForServer(serverId)
    suspend fun getBackups(serverId: String): List<BackupEntity> = backupDao.getForServer(serverId)
    suspend fun saveBackup(backup: BackupEntity) = backupDao.insert(backup)
    suspend fun deleteBackup(backup: BackupEntity) = withContext(Dispatchers.IO) {
        if (!backup.fileUriOrPath.startsWith("content://")) {
            File(backup.fileUriOrPath).delete()
        }
        backupDao.deleteById(backup.id)
    }

    fun observeTasks(serverId: String): Flow<List<ScheduledTaskEntity>> = taskDao.observeForServer(serverId)
    suspend fun getEnabledTasks(): List<ScheduledTaskEntity> = taskDao.getEnabledTasks()
    suspend fun saveTask(task: ScheduledTaskEntity) = taskDao.insert(task)
    suspend fun deleteTask(taskId: String) = taskDao.deleteById(taskId)

    fun observeInstalledContent(serverId: String): Flow<List<InstalledContentEntity>> =
        contentDao.observeForServer(serverId)
    suspend fun getInstalledContent(serverId: String): List<InstalledContentEntity> =
        contentDao.getForServer(serverId)
    suspend fun saveInstalledContent(content: InstalledContentEntity) = contentDao.insert(content)
    suspend fun setInstalledContentEnabled(id: String, enabled: Boolean, fileName: String) =
        contentDao.setEnabled(id, enabled, fileName)
    suspend fun updateInstalledContentVersion(id: String, versionId: String, fileName: String) =
        contentDao.updateVersion(id, versionId, fileName)
    suspend fun deleteInstalledContent(id: String) = contentDao.deleteById(id)

    fun observePlayerSessions(serverId: String): Flow<List<PlayerSessionEntity>> =
        playerSessionDao.observeForServer(serverId)
    suspend fun getPlayerSessions(serverId: String): List<PlayerSessionEntity> =
        playerSessionDao.getForServer(serverId)
    suspend fun recordPlayerJoin(session: PlayerSessionEntity) =
        playerSessionDao.insert(session)
    suspend fun recordPlayerLeave(serverId: String, playerName: String, leftAt: Long = System.currentTimeMillis()) =
        playerSessionDao.closeOpenSession(serverId, playerName, leftAt)
    suspend fun closeAllPlayerSessions(serverId: String, leftAt: Long = System.currentTimeMillis()) =
        playerSessionDao.closeAllOpenSessions(serverId, leftAt)

    suspend fun nextFreePorts(): Pair<Int, Int> {
        val servers = serverDao.getAll()
        val usedPorts = servers.map { it.port }.toSet()
        val usedRcon = servers.map { it.rconPort }.toSet()
        var mcPort = 25565
        while (mcPort in usedPorts) mcPort++
        var rconPort = 25575
        while (rconPort in usedRcon || rconPort == mcPort) rconPort++
        return mcPort to rconPort
    }
}
