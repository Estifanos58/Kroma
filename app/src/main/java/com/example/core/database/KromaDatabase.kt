package com.example.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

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
    version = 1,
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

        fun getInstance(context: Context): KromaDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    KromaDatabase::class.java,
                    "kroma_local.db",
                ).build().also { INSTANCE = it }
            }
        }
    }
}
