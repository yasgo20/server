package io.github.yassir.freemcserver.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey
import io.github.yassir.freemcserver.data.model.ContentKind
import io.github.yassir.freemcserver.data.model.ContentSource
import io.github.yassir.freemcserver.data.model.PerformancePreset
import io.github.yassir.freemcserver.data.model.ServerTemplate
import io.github.yassir.freemcserver.data.model.ServerType
import io.github.yassir.freemcserver.data.model.TaskType
import io.github.yassir.freemcserver.data.model.TunnelMode

@Entity(tableName = "servers")
data class ServerEntity(
    @PrimaryKey val id: String,
    val name: String,
    val type: ServerType,
    val mcVersion: String,
    val build: String,
    val javaMajor: Int,
    val ramMb: Int,
    val port: Int,
    val rconPort: Int,
    val rconPassword: String,
    val bedrockEnabled: Boolean,
    val bedrockPort: Int,
    val autoRestart: Boolean,
    val preset: PerformancePreset,
    val template: ServerTemplate,
    val tunnelMode: TunnelMode = TunnelMode.NONE,
    val performanceMode: Boolean = true,
    val whitelistEnabled: Boolean = true,
    val modpackProjectId: String? = null,
    val modpackVersionId: String? = null,
    val modpackName: String? = null,
    val createdAt: Long,
    val lastStartedAt: Long,
    val folderPath: String
)

@Entity(tableName = "backups")
data class BackupEntity(
    @PrimaryKey val id: String,
    val serverId: String,
    val fileUriOrPath: String,
    val sizeBytes: Long,
    val createdAt: Long,
    val auto: Boolean
)

@Entity(tableName = "scheduled_tasks")
data class ScheduledTaskEntity(
    @PrimaryKey val id: String,
    val serverId: String,
    val type: TaskType,
    val cronLike: String, // e.g. "every:6h" or "daily:04:00"
    val payload: String,
    val enabled: Boolean
)

@Entity(tableName = "installed_content")
data class InstalledContentEntity(
    @PrimaryKey val id: String,
    val serverId: String,
    val source: ContentSource,
    val projectId: String,
    val versionId: String,
    val fileName: String,
    val displayName: String,
    val kind: ContentKind,
    val enabled: Boolean = true,
    val installedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "player_sessions")
data class PlayerSessionEntity(
    @PrimaryKey val id: String,
    val serverId: String,
    val playerName: String,
    val uuid: String?,
    val joinedAt: Long,
    val leftAt: Long?
)
