package com.example.platform.scheduling

import com.example.core.coroutines.runCatchingCancellable
import com.example.domain.model.AppSettings
import com.example.domain.model.MediaType
import com.example.domain.model.RotationPlaylist
import com.example.domain.model.RotationSchedule
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperTarget
import com.example.domain.policy.RotationLogic
import com.example.platform.wallpaper.ApplyWallpaperResult
import java.io.File
import java.util.Calendar
import java.util.TimeZone

sealed interface RotationExecutionOutcome {
    data class Applied(
        val wallpaperId: String,
        val title: String,
        val filePath: String,
        val appliedTarget: WallpaperTarget,
        val nextRunAt: Long,
        val autoFetched: Boolean,
        val secondaryWallpaperId: String? = null,
        val secondaryTitle: String? = null,
        val partialError: String? = null,
    ) : RotationExecutionOutcome

    data class Skipped(val reason: String) : RotationExecutionOutcome
    data class RetryLater(val reason: String) : RotationExecutionOutcome
}

data class RotationDependencies(
    val loadSchedule: suspend () -> RotationSchedule?,
    val saveSchedule: suspend (RotationSchedule) -> Unit,
    val loadSettings: suspend () -> AppSettings,
    val loadPlaylist: suspend (String) -> RotationPlaylist?,
    val loadLocalImages: suspend () -> List<Wallpaper>,
    val fileExists: (String) -> Boolean = { path -> File(path).exists() },
    val isNetworkAllowed: (wifiOnly: Boolean) -> Boolean,
    val fetchAndDownloadAmoled: suspend (excludeIds: Set<String>) -> Wallpaper?,
    val applyWallpaper: suspend (File, WallpaperTarget) -> ApplyWallpaperResult,
    val recordAppliedHistory: suspend (mediaId: String, target: WallpaperTarget, timestamp: Long) -> Unit,
    val updateScreenState: suspend (target: WallpaperTarget, wallpaperId: String, timestamp: Long) -> Unit = { _, _, _ -> },
    val onScheduleTimerReset: ((RotationSchedule, Long) -> Unit)? = null,
    val notifyApplied: (settings: AppSettings, title: String) -> Unit,
    val refreshWidget: (title: String, filePath: String) -> Unit,
    val nowMs: () -> Long = { System.currentTimeMillis() },
    val timeZone: TimeZone = TimeZone.getDefault(),
    val avoidOtherScreenId: suspend () -> String? = { null },
    val isSystemDarkMode: () -> Boolean = { true },
)

/**
 * Pure orchestration layer for automatic wallpaper rotation.
 * Executed by [WallpaperRotationWorker] and testable directly with fakes.
 */
class RotationExecutor(private val deps: RotationDependencies) {

    suspend fun execute(
        ignoreScheduleWindow: Boolean = false,
        ignoreEnabledState: Boolean = false,
        persistSchedule: Boolean = true,
        persistRotationProgress: Boolean = persistSchedule,
        resetActiveTimerOnManualRun: Boolean = false,
    ): RotationExecutionOutcome {
        val schedule = deps.loadSchedule() ?: return RotationExecutionOutcome.Skipped("No schedule configured.")
        if (!ignoreEnabledState && !schedule.enabled) return RotationExecutionOutcome.Skipped("Rotation is disabled.")
        if (!ignoreEnabledState && schedule.paused) return RotationExecutionOutcome.Skipped("Rotation is paused.")

        val settings = deps.loadSettings()
        val now = deps.nowMs()
        val currentHour = Calendar.getInstance(deps.timeZone).apply { timeInMillis = now }.get(Calendar.HOUR_OF_DAY)

        val nextRunAt = schedule.nextApproximateRunAt
        if (!ignoreScheduleWindow && nextRunAt != null && now < nextRunAt) {
            return RotationExecutionOutcome.Skipped("Not due yet.")
        }

        if (!ignoreScheduleWindow &&
            !RotationLogic.isWithinScheduleWindow(
                hourOfDay = currentHour,
                startHour = schedule.scheduleWindowStartHour,
                endHour = schedule.scheduleWindowEndHour,
            )
        ) {
            return RotationExecutionOutcome.Skipped("Outside active rotation window.")
        }

        if (!ignoreScheduleWindow &&
            !RotationTriggerEvaluator.isTriggerSatisfied(
                mode = settings.rotationTriggerMode,
                hourOfDay = currentHour,
                isSystemDarkMode = deps.isSystemDarkMode(),
            )
        ) {
            return RotationExecutionOutcome.Skipped("Waiting for ${settings.rotationTriggerMode.label.lowercase()} trigger.")
        }

        val savedPlaylist = deps.loadPlaylist(schedule.playlistId)
        val availableLocal = deps.loadLocalImages()
            .filter { it.mediaType == MediaType.IMAGE && !it.localFilePath.isNullOrBlank() && deps.fileExists(it.localFilePath) }
            .distinctBy { it.id }
            .toMutableList()

        val amoledOnly = settings.rotationAmoledOnly
        var effectiveIds = RotationLogic.buildEffectivePool(
            playlist = savedPlaylist,
            availableImages = availableLocal,
            amoledOnly = amoledOnly,
        )

        var autoFetched = false
        var fetchAttempted = false
        var fetchBlockedByNetwork = false

        val needsAmoledExpansion = (effectiveIds.isEmpty() || (amoledOnly && effectiveIds.size < 2)) &&
            settings.rotationAutoFetchAmoled
        if (needsAmoledExpansion) {
            val wifiOnly = schedule.wifiOnlyDownloads || settings.wifiOnlyDownloads
            if (deps.isNetworkAllowed(wifiOnly)) {
                fetchAttempted = true
                val exclude = (
                    savedPlaylist?.excludedIds.orEmpty() +
                        schedule.recentAppliedIds +
                        effectiveIds
                    ).toSet()
                val fetched = runCatchingCancellable { deps.fetchAndDownloadAmoled(exclude) }.getOrNull()
                if (fetched?.localFilePath != null && deps.fileExists(fetched.localFilePath)) {
                    if (availableLocal.none { it.id == fetched.id }) {
                        availableLocal += fetched
                    }
                    effectiveIds = (effectiveIds + fetched.id).distinct()
                    autoFetched = true
                }
            } else {
                fetchBlockedByNetwork = true
            }
        }

        if (effectiveIds.isEmpty()) {
            return when {
                fetchAttempted -> RotationExecutionOutcome.RetryLater("Could not fetch an AMOLED wallpaper; will retry.")
                fetchBlockedByNetwork -> RotationExecutionOutcome.Skipped("No local AMOLED wallpapers and Wi-Fi is unavailable.")
                amoledOnly -> RotationExecutionOutcome.Skipped("No eligible local AMOLED wallpapers available.")
                else -> RotationExecutionOutcome.Skipped("No eligible local wallpapers available.")
            }
        }

        if (amoledOnly && effectiveIds.size == 1 && effectiveIds.first() == schedule.lastAppliedId) {
            val nonAmoledCount = RotationLogic.buildEffectivePool(
                playlist = savedPlaylist,
                availableImages = availableLocal,
                amoledOnly = false,
            ).size
            return when {
                fetchAttempted -> RotationExecutionOutcome.RetryLater(
                    "Only 1 local AMOLED wallpaper available and fetching another failed; will retry.",
                )
                fetchBlockedByNetwork -> RotationExecutionOutcome.Skipped(
                    "Only 1 local AMOLED wallpaper available and Wi-Fi is unavailable to fetch more.",
                )
                nonAmoledCount >= 2 -> RotationExecutionOutcome.Skipped(
                    "Only 1 AMOLED wallpaper available. Add another dark wallpaper or disable AMOLED-only to rotate all $nonAmoledCount images.",
                )
                else -> RotationExecutionOutcome.Skipped(
                    "Only 1 local AMOLED wallpaper available; add or download more dark wallpapers to keep rotating.",
                )
            }
        }

        val effectivePlaylist = RotationPlaylist(
            id = savedPlaylist?.id ?: schedule.playlistId,
            title = savedPlaylist?.title ?: "AMOLED Rotation",
            isShuffle = savedPlaylist?.isShuffle ?: true,
            itemIds = effectiveIds,
            excludedIds = savedPlaylist?.excludedIds ?: emptySet(),
            createdAt = savedPlaylist?.createdAt ?: now,
        )

        if (schedule.target == WallpaperTarget.BOTH && schedule.distinctHomeAndLock) {
            val pairResult = executeDistinctPair(
                schedule = schedule,
                settings = settings,
                effectivePlaylist = effectivePlaylist,
                availableLocal = availableLocal,
                now = now,
                autoFetched = autoFetched,
                persistSchedule = persistSchedule,
                persistRotationProgress = persistRotationProgress,
                resetActiveTimerOnManualRun = resetActiveTimerOnManualRun,
            )
            if (pairResult != null) return pairResult
        }

        return executeSingleTarget(
            schedule = schedule,
            settings = settings,
            savedPlaylist = savedPlaylist,
            effectivePlaylist = effectivePlaylist,
            effectiveIds = effectiveIds,
            availableLocal = availableLocal,
            amoledOnly = amoledOnly,
            now = now,
            autoFetched = autoFetched,
            fetchAttempted = fetchAttempted,
            persistSchedule = persistSchedule,
            persistRotationProgress = persistRotationProgress,
            resetActiveTimerOnManualRun = resetActiveTimerOnManualRun,
        )
    }

    private suspend fun executeDistinctPair(
        schedule: RotationSchedule,
        settings: AppSettings,
        effectivePlaylist: RotationPlaylist,
        availableLocal: List<Wallpaper>,
        now: Long,
        autoFetched: Boolean,
        persistSchedule: Boolean,
        persistRotationProgress: Boolean,
        resetActiveTimerOnManualRun: Boolean,
    ): RotationExecutionOutcome? {
        val pair = RotationLogic.pickNextPair(effectivePlaylist, schedule)
            ?: return RotationExecutionOutcome.Skipped("Unable to choose next wallpapers.")
        val homeWp = availableLocal.firstOrNull { it.id == pair.homeId }
            ?: return RotationExecutionOutcome.Skipped("Chosen Home wallpaper is missing locally.")
        val lockWp = availableLocal.firstOrNull { it.id == pair.lockId }
            ?: return RotationExecutionOutcome.Skipped("Chosen Lock wallpaper is missing locally.")
        val homePath = homeWp.localFilePath
            ?: return RotationExecutionOutcome.Skipped("Chosen Home wallpaper has no local file path.")
        val lockPath = lockWp.localFilePath
            ?: return RotationExecutionOutcome.Skipped("Chosen Lock wallpaper has no local file path.")
        if (homeWp.id == lockWp.id) return null

        val homeResult = deps.applyWallpaper(File(homePath), WallpaperTarget.HOME)
        if (homeResult is ApplyWallpaperResult.Error) {
            return RotationExecutionOutcome.RetryLater("Home screen update failed: ${homeResult.message}")
        }
        val lockResult = deps.applyWallpaper(File(lockPath), WallpaperTarget.LOCK)
        val nextRun = RotationLogic.calculateNextRunAt(
            nowMs = now,
            interval = schedule.interval,
            windowStartHour = schedule.scheduleWindowStartHour,
            windowEndHour = schedule.scheduleWindowEndHour,
            timeZone = deps.timeZone,
        )
        val shouldResetTimer = resetActiveTimerOnManualRun && schedule.enabled && !schedule.paused

        if (lockResult is ApplyWallpaperResult.Error) {
            val avoidCount = schedule.avoidRecentCount.coerceAtLeast(2)
            val recent = (schedule.recentAppliedIds + homeWp.id).takeLast(avoidCount)
            persistScheduleUpdate(
                schedule = schedule,
                persistSchedule = persistSchedule,
                persistRotationProgress = persistRotationProgress,
                shouldResetTimer = shouldResetTimer,
                now = now,
                nextRun = nextRun,
                lastAppliedId = homeWp.id,
                lastHomeAppliedId = homeWp.id,
                lastLockAppliedId = schedule.lastLockAppliedId,
                recent = recent,
            )
            deps.updateScreenState(WallpaperTarget.HOME, homeWp.id, now)
            deps.recordAppliedHistory(homeWp.id, WallpaperTarget.HOME, now)
            deps.notifyApplied(settings, homeWp.title)
            deps.refreshWidget(homeWp.title, homePath)

            return RotationExecutionOutcome.Applied(
                wallpaperId = homeWp.id,
                title = homeWp.title,
                filePath = homePath,
                appliedTarget = WallpaperTarget.HOME,
                nextRunAt = nextRun,
                autoFetched = autoFetched,
                partialError = lockResult.message,
            )
        }

        val avoidCount = schedule.avoidRecentCount.coerceAtLeast(2)
        val recent = (schedule.recentAppliedIds + homeWp.id + lockWp.id).takeLast(avoidCount)
        persistScheduleUpdate(
            schedule = schedule,
            persistSchedule = persistSchedule,
            persistRotationProgress = persistRotationProgress,
            shouldResetTimer = shouldResetTimer,
            now = now,
            nextRun = nextRun,
            lastAppliedId = homeWp.id,
            lastHomeAppliedId = homeWp.id,
            lastLockAppliedId = lockWp.id,
            recent = recent,
        )
        deps.updateScreenState(WallpaperTarget.HOME, homeWp.id, now)
        deps.updateScreenState(WallpaperTarget.LOCK, lockWp.id, now)
        deps.recordAppliedHistory(homeWp.id, WallpaperTarget.HOME, now)
        deps.recordAppliedHistory(lockWp.id, WallpaperTarget.LOCK, now)
        val combinedTitle = "Home: ${homeWp.title} · Lock: ${lockWp.title}"
        deps.notifyApplied(settings, combinedTitle)
        deps.refreshWidget(homeWp.title, homePath)

        return RotationExecutionOutcome.Applied(
            wallpaperId = homeWp.id,
            title = combinedTitle,
            filePath = homePath,
            appliedTarget = WallpaperTarget.BOTH,
            nextRunAt = nextRun,
            autoFetched = autoFetched,
            secondaryWallpaperId = lockWp.id,
            secondaryTitle = lockWp.title,
        )
    }

    private suspend fun executeSingleTarget(
        schedule: RotationSchedule,
        settings: AppSettings,
        savedPlaylist: RotationPlaylist?,
        effectivePlaylist: RotationPlaylist,
        effectiveIds: List<String>,
        availableLocal: List<Wallpaper>,
        amoledOnly: Boolean,
        now: Long,
        autoFetched: Boolean,
        fetchAttempted: Boolean,
        persistSchedule: Boolean,
        persistRotationProgress: Boolean,
        resetActiveTimerOnManualRun: Boolean,
    ): RotationExecutionOutcome {
        val otherScreenId = if (schedule.target != WallpaperTarget.BOTH) {
            runCatchingCancellable { deps.avoidOtherScreenId() }.getOrNull()
        } else {
            null
        }
        val singlePoolIds = if (otherScreenId != null && effectiveIds.size >= 2) {
            effectiveIds.filter { it != otherScreenId }.ifEmpty { effectiveIds }
        } else {
            effectiveIds
        }
        val nextId = RotationLogic.pickNextItemId(effectivePlaylist.copy(itemIds = singlePoolIds), schedule)
            ?: return RotationExecutionOutcome.Skipped("Unable to choose next wallpaper.")

        val chosen = availableLocal.firstOrNull { it.id == nextId }
            ?: return RotationExecutionOutcome.Skipped("Chosen wallpaper is missing locally.")
        val filePath = chosen.localFilePath
            ?: return RotationExecutionOutcome.Skipped("Chosen wallpaper has no local file path.")

        return when (val applyResult = deps.applyWallpaper(File(filePath), schedule.target)) {
            is ApplyWallpaperResult.Success -> {
                val avoidCount = schedule.avoidRecentCount.coerceAtLeast(1)
                val recent = (schedule.recentAppliedIds + chosen.id).takeLast(avoidCount)
                val nextRun = RotationLogic.calculateNextRunAt(
                    nowMs = now,
                    interval = schedule.interval,
                    windowStartHour = schedule.scheduleWindowStartHour,
                    windowEndHour = schedule.scheduleWindowEndHour,
                    timeZone = deps.timeZone,
                )
                val shouldResetTimer = resetActiveTimerOnManualRun && schedule.enabled && !schedule.paused
                persistScheduleUpdate(
                    schedule = schedule,
                    persistSchedule = persistSchedule,
                    persistRotationProgress = persistRotationProgress,
                    shouldResetTimer = shouldResetTimer,
                    now = now,
                    nextRun = nextRun,
                    lastAppliedId = chosen.id,
                    lastHomeAppliedId = if (applyResult.appliedTarget == WallpaperTarget.HOME || applyResult.appliedTarget == WallpaperTarget.BOTH) chosen.id else schedule.lastHomeAppliedId,
                    lastLockAppliedId = if (applyResult.appliedTarget == WallpaperTarget.LOCK || applyResult.appliedTarget == WallpaperTarget.BOTH) chosen.id else schedule.lastLockAppliedId,
                    recent = recent,
                )
                deps.updateScreenState(applyResult.appliedTarget, chosen.id, now)
                deps.recordAppliedHistory(chosen.id, applyResult.appliedTarget, now)
                deps.notifyApplied(settings, chosen.title)
                deps.refreshWidget(chosen.title, filePath)

                if (!fetchAttempted &&
                    settings.rotationAutoFetchAmoled &&
                    amoledOnly &&
                    availableLocal.count { RotationLogic.isAmoledCandidate(it) } < 2
                ) {
                    val wifiOnly = schedule.wifiOnlyDownloads || settings.wifiOnlyDownloads
                    if (deps.isNetworkAllowed(wifiOnly)) {
                        runCatchingCancellable {
                            deps.fetchAndDownloadAmoled(
                                savedPlaylist?.excludedIds.orEmpty() + availableLocal.map { it.id }.toSet(),
                            )
                        }
                    }
                }

                RotationExecutionOutcome.Applied(
                    wallpaperId = chosen.id,
                    title = chosen.title,
                    filePath = filePath,
                    appliedTarget = applyResult.appliedTarget,
                    nextRunAt = nextRun,
                    autoFetched = autoFetched,
                    partialError = applyResult.partialError,
                )
            }
            is ApplyWallpaperResult.Error -> RotationExecutionOutcome.RetryLater(applyResult.message)
        }
    }

    private suspend fun persistScheduleUpdate(
        schedule: RotationSchedule,
        persistSchedule: Boolean,
        persistRotationProgress: Boolean,
        shouldResetTimer: Boolean,
        now: Long,
        nextRun: Long,
        lastAppliedId: String,
        lastHomeAppliedId: String?,
        lastLockAppliedId: String?,
        recent: List<String>,
    ) {
        if (!persistSchedule && !persistRotationProgress) return
        val nextApprox = if ((persistSchedule || shouldResetTimer) && schedule.enabled && !schedule.paused) {
            nextRun
        } else {
            schedule.nextApproximateRunAt
        }
        val updatedSchedule = schedule.copy(
            lastAppliedId = lastAppliedId,
            lastHomeAppliedId = lastHomeAppliedId,
            lastLockAppliedId = lastLockAppliedId,
            lastAppliedAt = now,
            configuredAt = if (shouldResetTimer) now else schedule.configuredAt,
            nextApproximateRunAt = nextApprox,
            recentAppliedIds = recent,
        )
        deps.saveSchedule(updatedSchedule)
        if (shouldResetTimer) {
            deps.onScheduleTimerReset?.invoke(updatedSchedule, now)
        }
    }
}
