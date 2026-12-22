package com.example.core.database

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "wallpapers",
    indices = [Index("retrievedAt"), Index("localFilePath")],
)
data class WallpaperEntity(
    @PrimaryKey val id: String,
    val providerId: String,
    val providerItemId: String,
    val mediaType: String,
    val title: String,
    val description: String,
    val creator: String,
    val tagsCsv: String,
    val categoryIdsCsv: String,
    val previewUri: String,
    val thumbnailUri: String,
    val downloadUri: String?,
    val sourcePageUri: String,
    val licenseId: String,
    val licenseName: String,
    val licenseUri: String,
    val rightsStatement: String,
    val attributionText: String,
    val isDownloadAllowed: Boolean,
    val isEditableAllowed: Boolean,
    val isRedistributionAllowed: Boolean,
    val isAttributionRequired: Boolean,
    val isShareAlike: Boolean,
    val isNoDerivatives: Boolean,
    val width: Int,
    val height: Int,
    val aspectRatio: Float,
    val durationMs: Long,
    val mimeType: String,
    val fileSizeBytes: Long,
    val frameRate: Float,
    val orientation: String,
    val dominantColor: String?,
    val localFilePath: String?,
    val isProviderPopular: Boolean,
    val retrievedAt: Long,
    val rightsVerifiedAt: Long,
    val availabilityState: String,
)

@Entity(
    tableName = "local_media",
    indices = [Index("origin"), Index("importedAt")],
)
data class LocalMediaEntity(
    @PrimaryKey val id: String,
    val sourceUri: String,
    val managedFilePath: String?,
    val mediaType: String,
    val title: String,
    val mimeType: String,
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val sizeBytes: Long,
    val importedAt: Long,
    val lastModifiedAt: Long,
    val isManagedCopy: Boolean,
    val isFavorite: Boolean,
    val origin: String,
    val attributionText: String,
    val sourcePageUri: String,
    val availabilityState: String,
)

@Entity(
    tableName = "collections",
    indices = [Index(value = ["sortOrder", "updatedAt"])],
)
data class CollectionEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String,
    val createdAt: Long,
    val updatedAt: Long,
    val sortOrder: Int,
    val isSystemCollection: Boolean,
)

@Entity(
    tableName = "collection_items",
    primaryKeys = ["collectionId", "mediaId"],
    foreignKeys = [
        ForeignKey(
            entity = CollectionEntity::class,
            parentColumns = ["id"],
            childColumns = ["collectionId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("mediaId")],
)
data class CollectionItemCrossRef(
    val collectionId: String,
    val mediaId: String,
    val addedAt: Long,
    val sortOrder: Int,
)

@Entity(
    tableName = "favorites",
    indices = [Index("savedAt")],
)
data class FavoriteEntity(
    @PrimaryKey val mediaId: String,
    val sourceType: String,
    val savedAt: Long,
)

@Entity(tableName = "history", indices = [Index("mediaId"), Index("type")])
data class HistoryEntity(
    @PrimaryKey(autoGenerate = true) val rowId: Long = 0L,
    val mediaId: String,
    val type: String, // VIEWED or APPLIED
    val target: String = "",
    val timestamp: Long,
)

@Entity(
    tableName = "downloads",
    indices = [Index("mediaId"), Index("startedAt")],
)
data class DownloadEntity(
    @PrimaryKey val id: String,
    val mediaId: String,
    val title: String,
    val thumbnailUri: String,
    val destinationPath: String,
    val state: String,
    val progress: Int,
    val totalBytes: Long,
    val downloadedBytes: Long,
    val startedAt: Long,
    val completedAt: Long?,
    val errorCode: String?,
)

@Entity(
    tableName = "playlists",
    indices = [Index("createdAt")],
)
data class PlaylistEntity(
    @PrimaryKey val id: String,
    val title: String,
    val isShuffle: Boolean,
    val itemIdsCsv: String,
    val excludedIdsCsv: String,
    val createdAt: Long,
)

@Entity(tableName = "rotation_schedule")
data class RotationScheduleEntity(
    @PrimaryKey val id: Int = 1,
    val playlistId: String,
    val enabled: Boolean,
    val paused: Boolean,
    val target: String,
    val intervalName: String,
    val wifiOnlyDownloads: Boolean,
    val batterySavingOnly: Boolean,
    val chargingOnly: Boolean,
    val avoidRecentCount: Int,
    val recentAppliedIdsCsv: String,
    val lastAppliedId: String?,
    val lastAppliedAt: Long?,
    val nextApproximateRunAt: Long?,
    val scheduleWindowStartHour: Int,
    val scheduleWindowEndHour: Int,
    val distinctHomeAndLock: Boolean = false,
    val lastHomeAppliedId: String? = null,
    val lastLockAppliedId: String? = null,
    val configuredAt: Long? = null,
)

@Entity(tableName = "screen_wallpaper_state")
data class ScreenWallpaperStateEntity(
    @PrimaryKey val screen: String,
    val currentWallpaperId: String? = null,
    val lastSetAt: Long? = null,
)

@Entity(tableName = "blocked_users")
data class BlockedUserEntity(
    @PrimaryKey val userId: String,
    val displayName: String,
    val blockedAt: Long,
)

@Entity(tableName = "reports")
data class ReportEntity(
    @PrimaryKey val id: String,
    val targetId: String,
    val targetType: String,
    val reason: String,
    val details: String,
    val status: String,
    val createdAt: Long,
)

@Entity(
    tableName = "edit_recipes",
    indices = [Index("updatedAt")],
)
data class EditRecipeEntity(
    @PrimaryKey val mediaId: String,
    val paramsJson: String,
    val updatedAt: Long,
)

