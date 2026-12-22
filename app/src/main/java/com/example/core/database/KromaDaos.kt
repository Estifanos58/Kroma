package com.example.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface WallpaperDao {
    @Query("SELECT * FROM wallpapers ORDER BY retrievedAt DESC")
    fun observeAll(): Flow<List<WallpaperEntity>>

    @Query("SELECT * FROM wallpapers WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): WallpaperEntity?

    @Query("SELECT * FROM wallpapers WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<String>): List<WallpaperEntity>

    @Query("SELECT id FROM wallpapers WHERE id IN (:ids)")
    suspend fun getExistingIds(ids: List<String>): List<String>

    @Query("DELETE FROM wallpapers WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT * FROM wallpapers ORDER BY retrievedAt DESC LIMIT :limit")
    suspend fun getRecent(limit: Int = 40): List<WallpaperEntity>

    @Query("SELECT * FROM wallpapers WHERE localFilePath IS NOT NULL AND localFilePath != '' ORDER BY retrievedAt DESC")
    suspend fun getDownloaded(): List<WallpaperEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<WallpaperEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: WallpaperEntity)

    @Query("UPDATE wallpapers SET localFilePath = :path WHERE id = :id")
    suspend fun updateLocalPath(id: String, path: String?)

    @Query(
        "UPDATE wallpapers SET localFilePath = :path, width = :width, height = :height, " +
            "aspectRatio = :aspectRatio, orientation = :orientation, dominantColor = :dominantColor, " +
            "fileSizeBytes = :fileSizeBytes WHERE id = :id",
    )
    suspend fun updateDownloadedMetadata(
        id: String,
        path: String,
        width: Int,
        height: Int,
        aspectRatio: Float,
        orientation: String,
        dominantColor: String?,
        fileSizeBytes: Long,
    )
}

@Dao
interface LocalMediaDao {
    @Query("SELECT * FROM local_media ORDER BY importedAt DESC")
    fun observeAll(): Flow<List<LocalMediaEntity>>

    @Query("SELECT * FROM local_media WHERE origin = :origin ORDER BY importedAt DESC")
    fun observeByOrigin(origin: String): Flow<List<LocalMediaEntity>>

    @Query("SELECT * FROM local_media WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): LocalMediaEntity?

    @Query("SELECT * FROM local_media ORDER BY importedAt DESC")
    suspend fun getAll(): List<LocalMediaEntity>

    @Query("SELECT id FROM local_media WHERE id IN (:ids)")
    suspend fun getExistingIds(ids: List<String>): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: LocalMediaEntity)

    @Query("DELETE FROM local_media WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("UPDATE local_media SET isFavorite = :fav WHERE id = :id")
    suspend fun setFavorite(id: String, fav: Boolean)
}

@Dao
interface CollectionDao {
    @Query("SELECT * FROM collections ORDER BY sortOrder ASC, updatedAt DESC")
    fun observeCollections(): Flow<List<CollectionEntity>>

    @Query("SELECT * FROM collection_items")
    fun observeAllCrossRefs(): Flow<List<CollectionItemCrossRef>>

    @Query("SELECT * FROM collection_items WHERE collectionId = :collectionId ORDER BY sortOrder ASC, addedAt DESC")
    fun observeItems(collectionId: String): Flow<List<CollectionItemCrossRef>>

    @Query("SELECT * FROM collections ORDER BY sortOrder ASC, updatedAt DESC")
    suspend fun getAllCollections(): List<CollectionEntity>

    @Query("SELECT * FROM collection_items ORDER BY sortOrder ASC, addedAt ASC")
    suspend fun getAllCrossRefs(): List<CollectionItemCrossRef>

    @Query("SELECT * FROM collections WHERE id = :id LIMIT 1")
    suspend fun getCollectionById(id: String): CollectionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCollection(entity: CollectionEntity)

    @Update
    suspend fun updateCollection(entity: CollectionEntity)

    @Query("DELETE FROM collections WHERE id = :id")
    suspend fun deleteCollection(id: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addItem(crossRef: CollectionItemCrossRef)

    @Query("DELETE FROM collection_items WHERE collectionId = :collectionId AND mediaId = :mediaId")
    suspend fun removeItem(collectionId: String, mediaId: String)

    @Query("DELETE FROM collection_items WHERE mediaId = :mediaId")
    suspend fun removeMediaFromAllCollections(mediaId: String)
}

@Dao
interface FavoriteDao {
    @Query("SELECT * FROM favorites ORDER BY savedAt DESC")
    fun observeAll(): Flow<List<FavoriteEntity>>

    @Query("SELECT * FROM favorites ORDER BY savedAt DESC")
    suspend fun getAll(): List<FavoriteEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM favorites WHERE mediaId = :mediaId)")
    fun observeIsFavorite(mediaId: String): Flow<Boolean>

    @Query("SELECT EXISTS(SELECT 1 FROM favorites WHERE mediaId = :mediaId)")
    suspend fun isFavorite(mediaId: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE mediaId = :mediaId")
    suspend fun delete(mediaId: String)
}

@Dao
interface HistoryDao {
    @Query("SELECT * FROM history WHERE type = :type ORDER BY timestamp DESC LIMIT :limit")
    fun observeByType(type: String, limit: Int = 50): Flow<List<HistoryEntity>>

    @Query("SELECT * FROM history WHERE type = :type ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getRecentByType(type: String, limit: Int = 20): List<HistoryEntity>

    @Query("SELECT * FROM history WHERE type = 'APPLIED' AND (target = :target OR target = 'BOTH') ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getRecentAppliedForTarget(target: String, limit: Int = 10): List<HistoryEntity>

    @Query("SELECT * FROM history WHERE type = 'APPLIED' ORDER BY timestamp DESC LIMIT :limit")
    fun observeRecentApplied(limit: Int = 15): Flow<List<HistoryEntity>>

    @Insert
    suspend fun insert(entry: HistoryEntity)

    @Query("DELETE FROM history WHERE mediaId = :mediaId AND type = :type")
    suspend fun removePrevious(mediaId: String, type: String)

    @Query("DELETE FROM history WHERE rowId = :rowId")
    suspend fun deleteByRowId(rowId: Long)

    @Query("DELETE FROM history WHERE mediaId = :mediaId")
    suspend fun deleteByMediaId(mediaId: String)

    @Query("DELETE FROM history")
    suspend fun clearAll()
}

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads ORDER BY startedAt DESC")
    fun observeAll(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE mediaId = :mediaId LIMIT 1")
    suspend fun getByMediaId(mediaId: String): DownloadEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: DownloadEntity)

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM downloads WHERE mediaId = :mediaId")
    suspend fun deleteByMediaId(mediaId: String)
}

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM playlists ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlists WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): PlaylistEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: PlaylistEntity)

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT * FROM rotation_schedule WHERE id = 1 LIMIT 1")
    fun observeSchedule(): Flow<RotationScheduleEntity?>

    @Query("SELECT * FROM rotation_schedule WHERE id = 1 LIMIT 1")
    suspend fun getSchedule(): RotationScheduleEntity?

    @Query("SELECT * FROM rotation_schedule WHERE id = :slotId LIMIT 1")
    fun observeScheduleById(slotId: Int): Flow<RotationScheduleEntity?>

    @Query("SELECT * FROM rotation_schedule WHERE id = :slotId LIMIT 1")
    suspend fun getScheduleById(slotId: Int): RotationScheduleEntity?

    @Query("SELECT * FROM rotation_schedule ORDER BY id ASC")
    suspend fun getAllSchedules(): List<RotationScheduleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSchedule(entity: RotationScheduleEntity)
}

@Dao
interface ScreenWallpaperStateDao {
    @Query("SELECT * FROM screen_wallpaper_state")
    fun observeAll(): Flow<List<ScreenWallpaperStateEntity>>

    @Query("SELECT * FROM screen_wallpaper_state WHERE screen = :screen LIMIT 1")
    fun observeByScreen(screen: String): Flow<ScreenWallpaperStateEntity?>

    @Query("SELECT * FROM screen_wallpaper_state WHERE screen = :screen LIMIT 1")
    suspend fun getByScreen(screen: String): ScreenWallpaperStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ScreenWallpaperStateEntity)
}

@Dao
interface ModerationDao {
    @Query("SELECT * FROM blocked_users ORDER BY blockedAt DESC")
    fun observeBlockedUsers(): Flow<List<BlockedUserEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun blockUser(entity: BlockedUserEntity)

    @Query("DELETE FROM blocked_users WHERE userId = :userId")
    suspend fun unblockUser(userId: String)

    @Query("SELECT * FROM reports ORDER BY createdAt DESC")
    fun observeReports(): Flow<List<ReportEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReport(entity: ReportEntity)
}

@Dao
interface EditRecipeDao {
    @Query("SELECT * FROM edit_recipes WHERE mediaId = :mediaId LIMIT 1")
    suspend fun getByMediaId(mediaId: String): EditRecipeEntity?

    @Query("SELECT * FROM edit_recipes ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<EditRecipeEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: EditRecipeEntity)

    @Query("DELETE FROM edit_recipes WHERE mediaId = :mediaId")
    suspend fun deleteByMediaId(mediaId: String)
}

