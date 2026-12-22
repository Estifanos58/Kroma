package com.example.app

import com.example.domain.model.MediaType
import com.example.domain.model.RotationInterval
import com.example.domain.model.RotationPlaylist
import com.example.domain.model.RotationSchedule
import com.example.domain.model.UserCollection
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperTarget
import com.example.domain.policy.RotationLogic
import com.example.platform.scheduling.RotationScheduler
import java.io.File

data class CollectionRotationPlan(
    val playlist: RotationPlaylist,
    val schedule: RotationSchedule,
    val offlineReadyCount: Int,
    val onlineOnlyCount: Int,
    val shouldDisableAmoledOnly: Boolean,
)

object CollectionRotationPlanner {
    fun playlistIdFor(collectionId: String): String = "col_$collectionId"

    fun playlistIdForSlot(collectionId: String, slotId: Int): String =
        RotationScheduler.slotPlaylistId(playlistIdFor(collectionId), slotId)

    fun buildPlan(
        collection: UserCollection,
        items: List<Wallpaper>,
        existingPlaylist: RotationPlaylist?,
        existingSchedule: RotationSchedule?,
        defaultTarget: WallpaperTarget,
        defaultWifiOnly: Boolean,
        currentAmoledOnly: Boolean,
        distinctHomeAndLock: Boolean? = null,
        nowMs: Long = System.currentTimeMillis(),
        fileExists: (String) -> Boolean = { path -> File(path).exists() },
        slotId: Int? = null,
    ): CollectionRotationPlan {
        val imageItems = items.filter { it.mediaType == MediaType.IMAGE }.distinctBy { it.id }
        val offlineReadyCount = imageItems.count { wp ->
            val p = wp.localFilePath
            !p.isNullOrBlank() && fileExists(p)
        }
        val onlineOnlyCount = imageItems.size - offlineReadyCount
        val hasNonAmoled = imageItems.any { !RotationLogic.isAmoledCandidate(it) }
        val playlistId = if (slotId != null) playlistIdForSlot(collection.id, slotId) else playlistIdFor(collection.id)

        val playlist = RotationPlaylist(
            id = playlistId,
            title = collection.name.ifBlank { "Collection Rotation" },
            isShuffle = existingPlaylist?.isShuffle ?: false,
            itemIds = imageItems.map { it.id },
            excludedIds = existingPlaylist?.excludedIds?.filter { id -> imageItems.any { it.id == id } }?.toSet() ?: emptySet(),
            createdAt = existingPlaylist?.createdAt ?: nowMs,
        )

        val resolvedDistinct = if (slotId != null) {
            false
        } else {
            distinctHomeAndLock ?: existingSchedule?.distinctHomeAndLock ?: false
        }
        val resolvedTarget = if (slotId != null) {
            if (slotId == RotationScheduler.SLOT_LOCK) WallpaperTarget.LOCK else WallpaperTarget.HOME
        } else if (resolvedDistinct) {
            WallpaperTarget.BOTH
        } else {
            existingSchedule?.target ?: defaultTarget
        }

        val nextSchedule = (existingSchedule ?: RotationSchedule(
            playlistId = playlistId,
            enabled = false,
            paused = false,
            target = resolvedTarget,
            interval = RotationInterval.DAILY,
            wifiOnlyDownloads = defaultWifiOnly,
            batterySavingOnly = true,
            chargingOnly = false,
            avoidRecentCount = if (resolvedDistinct) 4 else 3,
            recentAppliedIds = emptyList(),
            lastAppliedId = null,
            lastAppliedAt = null,
            nextApproximateRunAt = null,
        )).copy(
            playlistId = playlistId,
            target = resolvedTarget,
            distinctHomeAndLock = resolvedDistinct,
            avoidRecentCount = if (resolvedDistinct) (existingSchedule?.avoidRecentCount ?: 4).coerceAtLeast(2) else existingSchedule?.avoidRecentCount ?: 3,
            paused = false,
        )

        return CollectionRotationPlan(
            playlist = playlist,
            schedule = nextSchedule,
            offlineReadyCount = offlineReadyCount,
            onlineOnlyCount = onlineOnlyCount,
            shouldDisableAmoledOnly = currentAmoledOnly && hasNonAmoled,
        )
    }
}
