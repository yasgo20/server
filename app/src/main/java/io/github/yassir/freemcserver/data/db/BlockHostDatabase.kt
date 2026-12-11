package io.github.yassir.freemcserver.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import io.github.yassir.freemcserver.data.model.ContentKind
import io.github.yassir.freemcserver.data.model.ContentSource
import io.github.yassir.freemcserver.data.model.PerformancePreset
import io.github.yassir.freemcserver.data.model.ServerTemplate
import io.github.yassir.freemcserver.data.model.ServerType
import io.github.yassir.freemcserver.data.model.TaskType
import io.github.yassir.freemcserver.data.model.TunnelMode

class BlockHostTypeConverters {
    @TypeConverter fun fromServerType(v: ServerType): String = v.name
    @TypeConverter fun toServerType(v: String): ServerType = ServerType.valueOf(v)

    @TypeConverter fun fromPreset(v: PerformancePreset): String = v.name
    @TypeConverter fun toPreset(v: String): PerformancePreset = PerformancePreset.valueOf(v)

    @TypeConverter fun fromTemplate(v: ServerTemplate): String = v.name
    @TypeConverter fun toTemplate(v: String): ServerTemplate = ServerTemplate.valueOf(v)

    @TypeConverter fun fromTunnelMode(v: TunnelMode): String = v.name
    @TypeConverter fun toTunnelMode(v: String): TunnelMode = TunnelMode.valueOf(v)

    @TypeConverter fun fromTaskType(v: TaskType): String = v.name
    @TypeConverter fun toTaskType(v: String): TaskType = TaskType.valueOf(v)

    @TypeConverter fun fromContentSource(v: ContentSource): String = v.name
    @TypeConverter fun toContentSource(v: String): ContentSource = ContentSource.valueOf(v)

    @TypeConverter fun fromContentKind(v: ContentKind): String = v.name
    @TypeConverter fun toContentKind(v: String): ContentKind = ContentKind.valueOf(v)
}

@Database(
    entities = [
        ServerEntity::class,
        BackupEntity::class,
        ScheduledTaskEntity::class,
        InstalledContentEntity::class,
        PlayerSessionEntity::class
    ],
    version = 2,
    exportSchema = false
)
@TypeConverters(BlockHostTypeConverters::class)
abstract class BlockHostDatabase : RoomDatabase() {
    abstract fun serverDao(): ServerDao
    abstract fun backupDao(): BackupDao
    abstract fun scheduledTaskDao(): ScheduledTaskDao
    abstract fun installedContentDao(): InstalledContentDao
    abstract fun playerSessionDao(): PlayerSessionDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE servers ADD COLUMN performanceMode INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE servers ADD COLUMN whitelistEnabled INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE servers ADD COLUMN modpackProjectId TEXT")
                db.execSQL("ALTER TABLE servers ADD COLUMN modpackVersionId TEXT")
                db.execSQL("ALTER TABLE servers ADD COLUMN modpackName TEXT")
                db.execSQL("ALTER TABLE installed_content ADD COLUMN enabled INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE installed_content ADD COLUMN installedAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS player_sessions (
                        id TEXT NOT NULL PRIMARY KEY,
                        serverId TEXT NOT NULL,
                        playerName TEXT NOT NULL,
                        uuid TEXT,
                        joinedAt INTEGER NOT NULL,
                        leftAt INTEGER
                    )
                    """.trimIndent()
                )
            }
        }

        fun create(context: Context): BlockHostDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                BlockHostDatabase::class.java,
                "blockhost.db"
            ).addMigrations(MIGRATION_1_2)
                .build()
        }
    }
}
