package io.github.yassir.freemcserver.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ServerDao {
    @Query("SELECT * FROM servers ORDER BY lastStartedAt DESC, createdAt DESC")
    fun observeAll(): Flow<List<ServerEntity>>

    @Query("SELECT * FROM servers WHERE id = :id")
    fun observeById(id: String): Flow<ServerEntity?>

    @Query("SELECT * FROM servers WHERE id = :id")
    suspend fun getById(id: String): ServerEntity?

    @Query("SELECT * FROM servers")
    suspend fun getAll(): List<ServerEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(server: ServerEntity)

    @Update
    suspend fun update(server: ServerEntity)

    @Query("DELETE FROM servers WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface BackupDao {
    @Query("SELECT * FROM backups WHERE serverId = :serverId ORDER BY createdAt DESC")
    fun observeForServer(serverId: String): Flow<List<BackupEntity>>

    @Query("SELECT * FROM backups WHERE serverId = :serverId ORDER BY createdAt DESC")
    suspend fun getForServer(serverId: String): List<BackupEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(backup: BackupEntity)

    @Query("DELETE FROM backups WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM backups WHERE serverId = :serverId")
    suspend fun deleteAllForServer(serverId: String)
}

@Dao
interface ScheduledTaskDao {
    @Query("SELECT * FROM scheduled_tasks WHERE serverId = :serverId ORDER BY type ASC")
    fun observeForServer(serverId: String): Flow<List<ScheduledTaskEntity>>

    @Query("SELECT * FROM scheduled_tasks WHERE enabled = 1")
    suspend fun getEnabledTasks(): List<ScheduledTaskEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(task: ScheduledTaskEntity)

    @Update
    suspend fun update(task: ScheduledTaskEntity)

    @Query("DELETE FROM scheduled_tasks WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM scheduled_tasks WHERE serverId = :serverId")
    suspend fun deleteAllForServer(serverId: String)
}

@Dao
interface InstalledContentDao {
    @Query("SELECT * FROM installed_content WHERE serverId = :serverId ORDER BY displayName ASC")
    fun observeForServer(serverId: String): Flow<List<InstalledContentEntity>>

    @Query("SELECT * FROM installed_content WHERE serverId = :serverId")
    suspend fun getForServer(serverId: String): List<InstalledContentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(content: InstalledContentEntity)

    @Query("UPDATE installed_content SET enabled = :enabled, fileName = :fileName WHERE id = :id")
    suspend fun setEnabled(id: String, enabled: Boolean, fileName: String)

    @Query("UPDATE installed_content SET versionId = :versionId, fileName = :fileName WHERE id = :id")
    suspend fun updateVersion(id: String, versionId: String, fileName: String)

    @Query("DELETE FROM installed_content WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM installed_content WHERE serverId = :serverId")
    suspend fun deleteAllForServer(serverId: String)
}

@Dao
interface PlayerSessionDao {
    @Query("SELECT * FROM player_sessions WHERE serverId = :serverId ORDER BY joinedAt DESC")
    fun observeForServer(serverId: String): Flow<List<PlayerSessionEntity>>

    @Query("SELECT * FROM player_sessions WHERE serverId = :serverId ORDER BY joinedAt DESC")
    suspend fun getForServer(serverId: String): List<PlayerSessionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(session: PlayerSessionEntity)

    @Query("UPDATE player_sessions SET leftAt = :leftAt WHERE serverId = :serverId AND playerName = :playerName AND leftAt IS NULL")
    suspend fun closeOpenSession(serverId: String, playerName: String, leftAt: Long)

    @Query("UPDATE player_sessions SET leftAt = :leftAt WHERE serverId = :serverId AND leftAt IS NULL")
    suspend fun closeAllOpenSessions(serverId: String, leftAt: Long)

    @Query("DELETE FROM player_sessions WHERE serverId = :serverId")
    suspend fun deleteAllForServer(serverId: String)
}
