package com.example.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.KromaApplication
import com.example.data.local.toDomain
import com.example.data.local.toEntity
import com.example.domain.model.AppSettings
import com.example.domain.model.AppliedHistoryEntry
import com.example.domain.model.RotationPlaylist
import com.example.domain.model.RotationSchedule
import com.example.domain.model.ScreenWallpaperState
import com.example.domain.model.UserCollection
import com.example.domain.model.WallpaperTarget
import com.example.domain.policy.RotationLogic
import com.example.platform.scheduling.RotationExecutionOutcome
import com.example.platform.scheduling.RotationScheduler
import com.example.platform.scheduling.WallpaperRotationWorker
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Screen-scoped ViewModel owning independent Home & Lock screen auto-rotation schedules,
 * playlists, pause/resume controls, and manual rotation execution.
 */
class RotationViewModel(app: Application) : AndroidViewModel(app) {
    private val container = (app as KromaApplication).container

    val playlists: StateFlow<List<RotationPlaylist>> = container.database.playlistDao().observeAll()
        .map { list -> list.map { it.toDomain() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val homeSchedule: StateFlow<RotationSchedule?> = container.database.playlistDao()
        .observeScheduleById(RotationScheduler.SLOT_HOME)
        .map { it?.toDomain() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val lockSchedule: StateFlow<RotationSchedule?> = container.database.playlistDao()
        .observeScheduleById(RotationScheduler.SLOT_LOCK)
        .map { it?.toDomain() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val homeWallpaperState: StateFlow<ScreenWallpaperState> = container.libraryRepository.homeWallpaperState
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ScreenWallpaperState(WallpaperTarget.HOME))

    val lockWallpaperState: StateFlow<ScreenWallpaperState> = container.libraryRepository.lockWallpaperState
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ScreenWallpaperState(WallpaperTarget.LOCK))

    val appliedHistory: StateFlow<List<AppliedHistoryEntry>> = container.database.historyDao()
        .observeRecentApplied(limit = 15)
        .map { rows ->
            rows.map { row ->
                AppliedHistoryEntry(
                    rowId = row.rowId,
                    mediaId = row.mediaId,
                    target = runCatching { WallpaperTarget.valueOf(row.target) }.getOrDefault(WallpaperTarget.HOME),
                    timestamp = row.timestamp,
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())


    fun prepareCollectionForRotation(
        collection: UserCollection,
        settings: AppSettings,
        distinctHomeAndLock: Boolean? = null,
        slotId: Int = RotationScheduler.SLOT_HOME,
    ) {
        viewModelScope.launch {
            val items = container.libraryRepository.observeCollectionMedia(collection.id).first()
            val legacyPlaylistId = CollectionRotationPlanner.playlistIdFor(collection.id)
            val now = System.currentTimeMillis()

            if (distinctHomeAndLock == true) {
                val homePlaylistId = CollectionRotationPlanner.playlistIdForSlot(collection.id, RotationScheduler.SLOT_HOME)
                val lockPlaylistId = CollectionRotationPlanner.playlistIdForSlot(collection.id, RotationScheduler.SLOT_LOCK)
                val existingHomePlaylist = container.database.playlistDao().getById(homePlaylistId)?.toDomain()
                    ?: container.database.playlistDao().getById(legacyPlaylistId)?.toDomain()
                val existingLockPlaylist = container.database.playlistDao().getById(lockPlaylistId)?.toDomain()
                    ?: container.database.playlistDao().getById(legacyPlaylistId)?.toDomain()
                val existingHome = container.database.playlistDao().getScheduleById(RotationScheduler.SLOT_HOME)?.toDomain()
                val existingLock = container.database.playlistDao().getScheduleById(RotationScheduler.SLOT_LOCK)?.toDomain()
                val homePlan = CollectionRotationPlanner.buildPlan(
                    collection = collection,
                    items = items,
                    existingPlaylist = existingHomePlaylist,
                    existingSchedule = existingHome,
                    defaultTarget = WallpaperTarget.HOME,
                    defaultWifiOnly = settings.wifiOnlyDownloads,
                    currentAmoledOnly = settings.rotationAmoledOnly,
                    distinctHomeAndLock = false,
                    nowMs = now,
                    slotId = RotationScheduler.SLOT_HOME,
                )
                val lockPlan = CollectionRotationPlanner.buildPlan(
                    collection = collection,
                    items = items,
                    existingPlaylist = existingLockPlaylist,
                    existingSchedule = existingLock,
                    defaultTarget = WallpaperTarget.LOCK,
                    defaultWifiOnly = settings.wifiOnlyDownloads,
                    currentAmoledOnly = settings.rotationAmoledOnly,
                    distinctHomeAndLock = false,
                    nowMs = now,
                    slotId = RotationScheduler.SLOT_LOCK,
                )
                if (homePlan.shouldDisableAmoledOnly) {
                    container.settingsRepository.setRotationAmoledOnly(false)
                }
                val nextHome = homePlan.schedule.copy(
                    slotId = RotationScheduler.SLOT_HOME,
                    playlistId = homePlan.playlist.id,
                    target = WallpaperTarget.HOME,
                    distinctHomeAndLock = false,
                )
                val nextLock = lockPlan.schedule.copy(
                    slotId = RotationScheduler.SLOT_LOCK,
                    playlistId = lockPlan.playlist.id,
                    target = WallpaperTarget.LOCK,
                    distinctHomeAndLock = false,
                )
                container.database.playlistDao().upsert(homePlan.playlist.toEntity())
                container.database.playlistDao().upsert(lockPlan.playlist.toEntity())
                container.database.playlistDao().upsertSchedule(nextHome.toEntity(RotationScheduler.SLOT_HOME))
                container.database.playlistDao().upsertSchedule(nextLock.toEntity(RotationScheduler.SLOT_LOCK))
                if (nextHome.enabled && !nextHome.paused) {
                    RotationScheduler.scheduleOrUpdate(getApplication(), nextHome, RotationScheduler.SLOT_HOME, nowMs = now)
                }
                if (nextLock.enabled && !nextLock.paused) {
                    RotationScheduler.scheduleOrUpdate(getApplication(), nextLock, RotationScheduler.SLOT_LOCK, nowMs = now)
                }
                val note = buildString {
                    append("Loaded \"${collection.name}\" into separate Home & Lock schedules")
                    if (homePlan.playlist.itemIds.isEmpty()) {
                        append(" (empty album — add images first).")
                    } else {
                        append(" (${homePlan.offlineReadyCount} ready offline")
                        if (homePlan.onlineOnlyCount > 0) append(", ${homePlan.onlineOnlyCount} online-only")
                        append("). Save each screen to start its own timer.")
                    }
                    if (homePlan.shouldDisableAmoledOnly) {
                        append(" Turned off AMOLED-only filter to include all items.")
                    }
                }
                container.messageBus.emit(note)
                return@launch
            }

            val slotPlaylistId = CollectionRotationPlanner.playlistIdForSlot(collection.id, slotId)
            val existingPlaylist = container.database.playlistDao().getById(slotPlaylistId)?.toDomain()
                ?: container.database.playlistDao().getById(legacyPlaylistId)?.toDomain()
            val existingSchedule = container.database.playlistDao().getScheduleById(slotId)?.toDomain()
            val slotDefaultTarget = if (slotId == RotationScheduler.SLOT_LOCK) WallpaperTarget.LOCK else WallpaperTarget.HOME
            val plan = CollectionRotationPlanner.buildPlan(
                collection = collection,
                items = items,
                existingPlaylist = existingPlaylist,
                existingSchedule = existingSchedule,
                defaultTarget = slotDefaultTarget,
                defaultWifiOnly = settings.wifiOnlyDownloads,
                currentAmoledOnly = settings.rotationAmoledOnly,
                distinctHomeAndLock = false,
                nowMs = now,
                slotId = slotId,
            )
            if (plan.shouldDisableAmoledOnly) {
                container.settingsRepository.setRotationAmoledOnly(false)
            }
            val computedSchedule = plan.schedule.copy(
                slotId = slotId,
                playlistId = plan.playlist.id,
                target = slotDefaultTarget,
                distinctHomeAndLock = false,
            )
            container.database.playlistDao().upsert(plan.playlist.toEntity())
            container.database.playlistDao().upsertSchedule(computedSchedule.toEntity(slotId))
            if (computedSchedule.enabled && !computedSchedule.paused) {
                RotationScheduler.scheduleOrUpdate(getApplication(), computedSchedule, slotId = slotId, nowMs = now)
            }
            val screenLabel = if (slotId == RotationScheduler.SLOT_LOCK) "Lock screen" else "Home screen"
            val note = buildString {
                append("Loaded \"${collection.name}\" for $screenLabel")
                if (plan.playlist.itemIds.isEmpty()) {
                    append(" (empty album — add images first).")
                } else {
                    append(" (${plan.offlineReadyCount} ready offline")
                    if (plan.onlineOnlyCount > 0) append(", ${plan.onlineOnlyCount} online-only")
                    append(").")
                }
                if (plan.shouldDisableAmoledOnly) {
                    append(" Turned off AMOLED-only filter to include all items.")
                }
            }
            container.messageBus.emit(note)
        }
    }

    fun deletePlaylistIfExists(playlistId: String) {
        if (playlists.value.any { it.id == playlistId }) {
            deletePlaylist(playlistId)
        }
    }

    fun deletePlaylist(playlistId: String) {
        viewModelScope.launch {
            container.database.playlistDao().deleteById(playlistId)
            val fallback = playlists.value.firstOrNull { it.id != playlistId }
            listOf(RotationScheduler.SLOT_HOME to homeSchedule.value, RotationScheduler.SLOT_LOCK to lockSchedule.value)
                .forEach { (slotId, currentSchedule) ->
                    if (currentSchedule?.playlistId == playlistId) {
                        val updated = if (fallback != null) {
                            currentSchedule.copy(playlistId = fallback.id, slotId = slotId)
                        } else {
                            currentSchedule.copy(enabled = false, paused = false, nextApproximateRunAt = null, slotId = slotId)
                        }
                        container.database.playlistDao().upsertSchedule(updated.toEntity(slotId))
                        RotationScheduler.scheduleOrUpdate(getApplication(), updated, slotId = slotId)
                    }
                }
            container.messageBus.emit("Playlist deleted.")
        }
    }

    fun savePlaylistAndSchedule(
        playlist: RotationPlaylist,
        schedule: RotationSchedule,
        slotId: Int = schedule.slotId,
    ) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val otherSlotId = if (slotId == RotationScheduler.SLOT_LOCK) RotationScheduler.SLOT_HOME else RotationScheduler.SLOT_LOCK
            val previous = container.database.playlistDao().getScheduleById(slotId)?.toDomain()
            val otherSchedule = container.database.playlistDao().getScheduleById(otherSlotId)?.toDomain()
            val ownerSlot = RotationScheduler.ownerSlotForPlaylistId(playlist.id)
            val mustIsolatePlaylist = otherSchedule?.playlistId == playlist.id || ownerSlot == otherSlotId
            val isolatedPlaylist = if (mustIsolatePlaylist) {
                playlist.copy(id = RotationScheduler.slotPlaylistId(playlist.id, slotId))
            } else {
                playlist
            }
            val slotTarget = if (slotId == RotationScheduler.SLOT_LOCK) WallpaperTarget.LOCK else WallpaperTarget.HOME
            val incomingNormalized = schedule.copy(
                slotId = slotId,
                playlistId = isolatedPlaylist.id,
                target = slotTarget,
                distinctHomeAndLock = false,
            )
            val computedSchedule = RotationLogic.resolveScheduleForSave(
                previous = previous,
                incoming = incomingNormalized,
                nowMs = now,
            )
            container.database.playlistDao().upsert(isolatedPlaylist.toEntity())
            container.database.playlistDao().upsertSchedule(computedSchedule.toEntity(slotId))
            RotationScheduler.scheduleOrUpdate(getApplication(), computedSchedule, slotId = slotId, nowMs = now)
            val screenLabel = if (slotId == RotationScheduler.SLOT_LOCK) "Lock screen" else "Home screen"
            val timerPreserved = previous != null &&
                previous.enabled &&
                !previous.paused &&
                computedSchedule.enabled &&
                !computedSchedule.paused &&
                previous.configuredAt == computedSchedule.configuredAt &&
                previous.nextApproximateRunAt == computedSchedule.nextApproximateRunAt
            container.messageBus.emit(
                when {
                    !computedSchedule.enabled -> "$screenLabel auto-rotation disabled."
                    timerPreserved -> "$screenLabel schedule updated (timer preserved)."
                    else -> "$screenLabel auto-rotation scheduled (${computedSchedule.interval.label}, counting from now)."
                },
            )
        }
    }

    fun toggleRotationPause(slotId: Int = RotationScheduler.SLOT_HOME) {
        val current = (if (slotId == RotationScheduler.SLOT_LOCK) lockSchedule.value else homeSchedule.value) ?: return
        val now = System.currentTimeMillis()
        val resuming = current.paused
        val next = RotationLogic.resolveScheduleForSave(
            previous = current,
            incoming = current.copy(slotId = slotId, paused = !resuming),
            nowMs = now,
        )
        val screenLabel = if (slotId == RotationScheduler.SLOT_LOCK) "Lock screen" else "Home screen"
        viewModelScope.launch {
            container.database.playlistDao().upsertSchedule(next.toEntity(slotId))
            RotationScheduler.scheduleOrUpdate(getApplication(), next, slotId = slotId, nowMs = now)
            container.messageBus.emit(if (next.paused) "$screenLabel auto-rotation paused." else "$screenLabel auto-rotation resumed.")
        }
    }

    fun advanceRotationNow(slotId: Int = RotationScheduler.SLOT_HOME, onStorageChanged: () -> Unit = {}) {
        viewModelScope.launch {
            val executor = WallpaperRotationWorker.createExecutor(
                getApplication(),
                useDefaultScheduleIfMissing = true,
                slotId = slotId,
            )
            val screenLabel = if (slotId == RotationScheduler.SLOT_LOCK) "Lock screen" else "Home screen"
            when (
                val outcome = executor.execute(
                    ignoreScheduleWindow = true,
                    ignoreEnabledState = true,
                    persistSchedule = false,
                    persistRotationProgress = true,
                    resetActiveTimerOnManualRun = true,
                )
            ) {
                is RotationExecutionOutcome.Applied -> {
                    onStorageChanged()
                    val msg = if (outcome.partialError != null) {
                        "$screenLabel updated to \"${outcome.title}\", but Lock failed: ${outcome.partialError}"
                    } else {
                        "$screenLabel rotated to \"${outcome.title}\"."
                    }
                    container.messageBus.emit(msg)
                }
                is RotationExecutionOutcome.Skipped -> container.messageBus.emit(outcome.reason)
                is RotationExecutionOutcome.RetryLater -> container.messageBus.emit(outcome.reason)
            }
        }
    }

    fun undoLastRotation(slotId: Int = RotationScheduler.SLOT_HOME) {
        viewModelScope.launch {
            val target = if (slotId == RotationScheduler.SLOT_LOCK) WallpaperTarget.LOCK else WallpaperTarget.HOME
            val screenLabel = if (target == WallpaperTarget.LOCK) "Lock screen" else "Home screen"
            val historyDao = container.database.historyDao()
            val recent = historyDao.getRecentAppliedForTarget(target.name, limit = 5)
            val currentRow = recent.firstOrNull()
            val previousRow = recent.drop(1).firstOrNull()
            if (currentRow == null || previousRow == null) {
                container.messageBus.emit("No previous $screenLabel wallpaper in history to undo.")
                return@launch
            }
            val prevFilePath = container.database.wallpaperDao().getById(previousRow.mediaId)?.localFilePath
                ?: container.database.localMediaDao().getById(previousRow.mediaId)?.managedFilePath
            val prevFile = prevFilePath?.let { java.io.File(it) }?.takeIf { it.exists() }
            if (prevFile == null) {
                container.messageBus.emit("Previous $screenLabel image is no longer stored offline.")
                return@launch
            }
            when (val res = container.wallpaperApplyManager.applyStaticWallpaper(prevFile, target)) {
                is com.example.platform.wallpaper.ApplyWallpaperResult.Success -> {
                    val now = System.currentTimeMillis()
                    historyDao.deleteByRowId(currentRow.rowId)
                    container.database.screenWallpaperStateDao().upsert(
                        com.example.core.database.ScreenWallpaperStateEntity(
                            screen = target.name,
                            currentWallpaperId = previousRow.mediaId,
                            lastSetAt = now,
                        ),
                    )
                    container.database.playlistDao().getScheduleById(slotId)?.let { existing ->
                        val updated = existing.copy(
                            lastAppliedId = previousRow.mediaId,
                            lastHomeAppliedId = if (target == WallpaperTarget.HOME) previousRow.mediaId else existing.lastHomeAppliedId,
                            lastLockAppliedId = if (target == WallpaperTarget.LOCK) previousRow.mediaId else existing.lastLockAppliedId,
                            lastAppliedAt = now,
                        )
                        container.database.playlistDao().upsertSchedule(updated)
                    }
                    val prevTitle = container.database.wallpaperDao().getById(previousRow.mediaId)?.title
                        ?: container.database.localMediaDao().getById(previousRow.mediaId)?.title
                        ?: "previous wallpaper"
                    com.example.platform.widget.KromaWallpaperWidgetProvider.requestRefresh(
                        getApplication(),
                        prevTitle,
                        prevFile.absolutePath,
                    )
                    container.messageBus.emit("Reverted $screenLabel to \"$prevTitle\".")
                }
                is com.example.platform.wallpaper.ApplyWallpaperResult.Error -> {
                    container.messageBus.emit(res.message)
                }
            }
        }
    }
}

