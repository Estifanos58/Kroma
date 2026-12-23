package com.example.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

data class CollectionThumbRow(
    val collectionId: String,
    val mediaId: String,
    val addedAt: Long,
    val rawPath: String?,
    val isLocalFile: Boolean,
)

@Dao
interface WallpaperDao {
    @Query("SELECT * FROM wallpapers ORDER BY retrievedAt DESC")
    fun observeAll(): Flow<List<WallpaperEntity>>

    @Query("SELECT w.* FROM wallpapers w INNER JOIN favorites f ON w.id = f.mediaId ORDER BY f.savedAt DESC")
    fun observeFavoriteWallpapers(): Flow<List<WallpaperEntity>>

    @Query(
        "SELECT w.* FROM wallpapers w INNER JOIN (" +
            "SELECT mediaId, MAX(timestamp) AS latestTs FROM history WHERE type = :type GROUP BY mediaId ORDER BY latestTs DESC LIMIT :limit" +
            ") h ON w.id = h.mediaId ORDER BY h.latestTs DESC",
    )
    fun observeHistoryWallpapers(type: String, limit: Int = 50): Flow<List<WallpaperEntity>>

    @Query(
        "SELECT w.* FROM wallpapers w INNER JOIN collection_items ci ON w.id = ci.mediaId " +
            "WHERE ci.collectionId = :collectionId ORDER BY ci.sortOrder ASC, ci.addedAt DESC",
    )
    fun observeCollectionWallpapers(collectionId: String): Flow<List<WallpaperEntity>>

    @Query("SELECT * FROM wallpapers WHERE localFilePath IS NOT NULL AND localFilePath != '' AND mediaType = 'IMAGE' ORDER BY retrievedAt DESC")
    fun observeDownloadedImages(): Flow<List<WallpaperEntity>>

    @Query(
        "SELECT id FROM wallpapers WHERE retrievedAt < :olderThanMs " +
            "AND (localFilePath IS NULL OR localFilePath = '') " +
            "AND id NOT IN (SELECT mediaId FROM favorites) " +
            "AND id NOT IN (SELECT mediaId FROM collection_items) " +
            "AND id NOT IN (SELECT mediaId FROM history) " +
            "AND id NOT IN (SELECT mediaId FROM downloads) " +
            "AND id NOT IN (SELECT id FROM local_media) " +
            "AND id NOT IN (SELECT currentWallpaperId FROM screen_wallpaper_state WHERE currentWallpaperId IS NOT NULL) " +
            "AND id NOT IN (SELECT mediaId FROM edit_recipes)",
    )
    suspend fun findPrunableIds(olderThanMs: Long): List<String>

    @Query("DELETE FROM wallpapers WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>): Int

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

    @Transaction
    suspend fun upsertAllPreservingLocal(items: List<WallpaperEntity>) {
        if (items.isEmpty()) return
        val existingById = items.map { it.id }
            .chunked(500)
            .flatMap { getByIds(it) }
            .associateBy { it.id }
        val merged = items.map { incoming ->
            val existing = existingById[incoming.id] ?: return@map incoming
            val keptLocalPath = existing.localFilePath?.takeIf { it.isNotBlank() }
            val hasDownloadedFile = keptLocalPath != null
            val keepExistingDims = hasDownloadedFile && existing.width > 0 && existing.height > 0
            val resolvedWidth = if (keepExistingDims || (incoming.width <= 0 && existing.width > 0)) {
                existing.width
            } else {
                incoming.width
            }
            val resolvedHeight = if (keepExistingDims || (incoming.height <= 0 && existing.height > 0)) {
                existing.height
            } else {
                incoming.height
            }
            val resolvedAspect = if (keepExistingDims || (incoming.aspectRatio <= 0f && existing.aspectRatio > 0f)) {
                existing.aspectRatio
            } else {
                incoming.aspectRatio
            }
            val resolvedOrientation = if (keepExistingDims || (incoming.orientation == "UNKNOWN" && existing.orientation != "UNKNOWN")) {
                existing.orientation
            } else {
                incoming.orientation
            }
            val resolvedFileSize = if (hasDownloadedFile && existing.fileSizeBytes > 0L) {
                existing.fileSizeBytes
            } else if (incoming.fileSizeBytes <= 0L && existing.fileSizeBytes > 0L) {
                existing.fileSizeBytes
            } else {
                incoming.fileSizeBytes
            }
            val resolvedColor = if (hasDownloadedFile && !existing.dominantColor.isNullOrBlank()) {
                existing.dominantColor
            } else {
                incoming.dominantColor?.takeIf { it.isNotBlank() } ?: existing.dominantColor
            }
            incoming.copy(
                localFilePath = keptLocalPath ?: incoming.localFilePath,
                dominantColor = resolvedColor,
                width = resolvedWidth,
                height = resolvedHeight,
                aspectRatio = resolvedAspect,
                orientation = resolvedOrientation,
                fileSizeBytes = resolvedFileSize,
            )
        }
        upsertAll(merged)
    }

    @Transaction
    suspend fun upsertPreservingLocal(item: WallpaperEntity) {
        upsertAllPreservingLocal(listOf(item))
    }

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

    @Query("SELECT l.* FROM local_media l INNER JOIN favorites f ON l.id = f.mediaId ORDER BY f.savedAt DESC")
    fun observeFavoriteLocalMedia(): Flow<List<LocalMediaEntity>>

    @Query(
        "SELECT l.* FROM local_media l INNER JOIN (" +
            "SELECT mediaId, MAX(timestamp) AS latestTs FROM history WHERE type = :type GROUP BY mediaId ORDER BY latestTs DESC LIMIT :limit" +
            ") h ON l.id = h.mediaId ORDER BY h.latestTs DESC",
    )
    fun observeHistoryLocalMedia(type: String, limit: Int = 50): Flow<List<LocalMediaEntity>>

    @Query(
        "SELECT l.* FROM local_media l INNER JOIN collection_items ci ON l.id = ci.mediaId " +
            "WHERE ci.collectionId = :collectionId ORDER BY ci.sortOrder ASC, ci.addedAt DESC",
    )
    fun observeCollectionLocalMedia(collectionId: String): Flow<List<LocalMediaEntity>>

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

    @Query(
        "SELECT ci.collectionId AS collectionId, ci.mediaId AS mediaId, ci.addedAt AS addedAt, " +
            "COALESCE(NULLIF(w.localFilePath, ''), NULLIF(l.managedFilePath, ''), NULLIF(w.thumbnailUri, ''), l.sourceUri) AS rawPath, " +
            "((w.localFilePath IS NOT NULL AND w.localFilePath != '') OR (l.managedFilePath IS NOT NULL AND l.managedFilePath != '')) AS isLocalFile " +
            "FROM collection_items ci " +
            "LEFT JOIN wallpapers w ON ci.mediaId = w.id " +
            "LEFT JOIN local_media l ON ci.mediaId = l.id " +
            "ORDER BY ci.addedAt DESC",
    )
    fun observeCollectionThumbRows(): Flow<List<CollectionThumbRow>>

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

    @Query("SELECT * FROM playlists")
    suspend fun getAll(): List<PlaylistEntity>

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

