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
        BlockedUserEntity::class,
        ReportEntity::class,
    ],
    version = 3,
    exportSchema = false,
)
abstract class KromaDatabase : RoomDatabase() {
    abstract fun wallpaperDao(): WallpaperDao
    abstract fun localMediaDao(): LocalMediaDao
    abstract fun collectionDao(): CollectionDao
    abstract fun favoriteDao(): FavoriteDao
    abstract fun historyDao(): HistoryDao
    abstract fun downloadDao(): DownloadDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun moderationDao(): ModerationDao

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

        fun getInstance(context: Context): KromaDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    KromaDatabase::class.java,
                    "kroma_local.db",
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3).build().also { INSTANCE = it }
            }
        }
    }
}
