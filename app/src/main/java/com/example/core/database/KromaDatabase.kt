package com.example.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        WallpaperEntity::class,
        LocalMediaEntity::class,
        CollectionEntity::class,
        CollectionItemCrossRef::class,
        FavoriteEntity::class,
        HistoryEntity::class,
        DownloadEntity::class,
        PlaylistEntity::class,
        RotationScheduleEntity::class,
        ScreenWallpaperStateEntity::class,
        BlockedUserEntity::class,
        ReportEntity::class,
        EditRecipeEntity::class,
    ],
    version = 6,
    exportSchema = true,
)
abstract class KromaDatabase : RoomDatabase() {
    abstract fun wallpaperDao(): WallpaperDao
    abstract fun localMediaDao(): LocalMediaDao
    abstract fun collectionDao(): CollectionDao
    abstract fun favoriteDao(): FavoriteDao
    abstract fun historyDao(): HistoryDao
    abstract fun downloadDao(): DownloadDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun screenWallpaperStateDao(): ScreenWallpaperStateDao
    abstract fun moderationDao(): ModerationDao
    abstract fun editRecipeDao(): EditRecipeDao

    companion object {
        @Volatile
        private var INSTANCE: KromaDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE rotation_schedule ADD COLUMN distinctHomeAndLock INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE rotation_schedule ADD COLUMN lastHomeAppliedId TEXT")
                db.execSQL("ALTER TABLE rotation_schedule ADD COLUMN lastLockAppliedId TEXT")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE rotation_schedule ADD COLUMN configuredAt INTEGER")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS screen_wallpaper_state (
                        screen TEXT NOT NULL PRIMARY KEY,
                        currentWallpaperId TEXT,
                        lastSetAt INTEGER
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO screen_wallpaper_state (screen, currentWallpaperId, lastSetAt)
                    SELECT 'HOME', COALESCE(lastHomeAppliedId, lastAppliedId), lastAppliedAt
                    FROM rotation_schedule
                    WHERE id = 1 AND (COALESCE(lastHomeAppliedId, lastAppliedId) IS NOT NULL OR lastAppliedAt IS NOT NULL)
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO screen_wallpaper_state (screen, currentWallpaperId, lastSetAt)
                    SELECT 'LOCK', COALESCE(lastLockAppliedId, lastAppliedId), lastAppliedAt
                    FROM rotation_schedule
                    WHERE id = 2 AND (COALESCE(lastLockAppliedId, lastAppliedId) IS NOT NULL OR lastAppliedAt IS NOT NULL)
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO screen_wallpaper_state (screen, currentWallpaperId, lastSetAt)
                    SELECT 'LOCK', COALESCE(lastLockAppliedId, CASE WHEN target = 'BOTH' THEN lastAppliedId ELSE NULL END), lastAppliedAt
                    FROM rotation_schedule
                    WHERE id = 1 AND COALESCE(lastLockAppliedId, CASE WHEN target = 'BOTH' THEN lastAppliedId ELSE NULL END) IS NOT NULL
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO screen_wallpaper_state (screen, currentWallpaperId, lastSetAt)
                    SELECT 'HOME', mediaId, timestamp FROM history
                    WHERE type = 'APPLIED' AND (target = 'HOME' OR target = 'BOTH')
                    ORDER BY timestamp DESC LIMIT 1
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO screen_wallpaper_state (screen, currentWallpaperId, lastSetAt)
                    SELECT 'LOCK', mediaId, timestamp FROM history
                    WHERE type = 'APPLIED' AND (target = 'LOCK' OR target = 'BOTH')
                    ORDER BY timestamp DESC LIMIT 1
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS index_wallpapers_retrievedAt ON wallpapers (retrievedAt)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_wallpapers_localFilePath ON wallpapers (localFilePath)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_local_media_origin ON local_media (origin)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_local_media_importedAt ON local_media (importedAt)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_collections_sortOrder_updatedAt ON collections (sortOrder, updatedAt)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_favorites_savedAt ON favorites (savedAt)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_downloads_mediaId ON downloads (mediaId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_downloads_startedAt ON downloads (startedAt)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_playlists_createdAt ON playlists (createdAt)")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS edit_recipes (
                        mediaId TEXT NOT NULL PRIMARY KEY,
                        paramsJson TEXT NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_edit_recipes_updatedAt ON edit_recipes (updatedAt)")
            }
        }

        fun getInstance(context: Context): KromaDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    KromaDatabase::class.java,
                    "kroma_local.db",
                ).addMigrations(
                    MIGRATION_1_2,
                    MIGRATION_2_3,
                    MIGRATION_3_4,
                    MIGRATION_4_5,
                    MIGRATION_5_6,
                ).build().also { INSTANCE = it }
            }
        }
    }
}
