package com.example.platform.scheduling

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.KromaApplication
import com.example.core.database.HistoryEntity
import com.example.core.database.KromaDatabase
import com.example.core.datastore.SettingsRepository
import com.example.data.local.toDomain
import com.example.data.local.toEntity
import com.example.data.local.toWallpaper
import com.example.domain.model.AppSettings
import com.example.domain.model.HistoryType
import com.example.domain.model.MediaType
import com.example.domain.model.RotationPlaylist
import com.example.domain.model.RotationSchedule
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperQuery
import com.example.domain.model.WallpaperTarget
import com.example.domain.policy.RotationLogic
import com.example.platform.wallpaper.ApplyWallpaperResult
import com.example.platform.wallpaper.WallpaperApplyManager
import com.example.platform.widget.KromaWallpaperWidgetProvider
import kotlinx.coroutines.flow.first
import java.io.File
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.TimeUnit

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
)

/**
 * Pure orchestration layer for automatic AMOLED wallpaper rotation.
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

        if (!ignoreScheduleWindow &&
            !RotationLogic.isWithinScheduleWindow(
                hourOfDay = currentHour,
                startHour = schedule.scheduleWindowStartHour,
                endHour = schedule.scheduleWindowEndHour,
            )
        ) {
            val nextRun = RotationLogic.calculateNextRunAt(
                nowMs = now,
                interval = schedule.interval,
                windowStartHour = schedule.scheduleWindowStartHour,
                windowEndHour = schedule.scheduleWindowEndHour,
                timeZone = deps.timeZone,
            )
            if (persistSchedule) {
                deps.saveSchedule(schedule.copy(nextApproximateRunAt = nextRun))
            }
            return RotationExecutionOutcome.Skipped("Outside active rotation window.")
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

        if (effectiveIds.isEmpty() && settings.rotationAutoFetchAmoled) {
            val wifiOnly = schedule.wifiOnlyDownloads || settings.wifiOnlyDownloads
            if (deps.isNetworkAllowed(wifiOnly)) {
                fetchAttempted = true
                val exclude = (savedPlaylist?.excludedIds.orEmpty() + schedule.recentAppliedIds).toSet()
                val fetched = runCatching { deps.fetchAndDownloadAmoled(exclude) }.getOrNull()
                if (fetched?.localFilePath != null && deps.fileExists(fetched.localFilePath)) {
                    availableLocal += fetched
                    effectiveIds = listOf(fetched.id)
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

        val effectivePlaylist = RotationPlaylist(
            id = savedPlaylist?.id ?: schedule.playlistId,
            title = savedPlaylist?.title ?: "AMOLED Rotation",
            isShuffle = savedPlaylist?.isShuffle ?: true,
            itemIds = effectiveIds,
            excludedIds = savedPlaylist?.excludedIds ?: emptySet(),
            createdAt = savedPlaylist?.createdAt ?: now,
        )

        if (schedule.target == WallpaperTarget.BOTH && schedule.distinctHomeAndLock) {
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

            if (homeWp.id != lockWp.id) {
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
                    if (persistSchedule || persistRotationProgress) {
                        val nextApprox = if ((persistSchedule || shouldResetTimer) && schedule.enabled && !schedule.paused) {
                            nextRun
                        } else {
                            schedule.nextApproximateRunAt
                        }
                        val updatedSchedule = schedule.copy(
                            lastAppliedId = homeWp.id,
                            lastHomeAppliedId = homeWp.id,
                            lastLockAppliedId = schedule.lastLockAppliedId,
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
                if (persistSchedule || persistRotationProgress) {
                    val nextApprox = if ((persistSchedule || shouldResetTimer) && schedule.enabled && !schedule.paused) {
                        nextRun
                    } else {
                        schedule.nextApproximateRunAt
                    }
                    val updatedSchedule = schedule.copy(
                        lastAppliedId = homeWp.id,
                        lastHomeAppliedId = homeWp.id,
                        lastLockAppliedId = lockWp.id,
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
        }

        val otherScreenId = if (schedule.target != WallpaperTarget.BOTH) {
            runCatching { deps.avoidOtherScreenId() }.getOrNull()
        } else {
            null
        }
        val singlePoolIds = if (otherScreenId != null && effectiveIds.size >= 2) {
            effectiveIds.filter { it != otherScreenId }.ifEmpty { effectiveIds }
        } else {
            effectiveIds
        }
        val singlePoolPlaylist = effectivePlaylist.copy(itemIds = singlePoolIds)

        val nextId = RotationLogic.pickNextItemId(singlePoolPlaylist, schedule)
            ?: return RotationExecutionOutcome.Skipped("Unable to choose next wallpaper.")

        val chosen = availableLocal.firstOrNull { it.id == nextId }
            ?: return RotationExecutionOutcome.Skipped("Chosen wallpaper is missing locally.")
        val filePath = chosen.localFilePath
            ?: return RotationExecutionOutcome.Skipped("Chosen wallpaper has no local file path.")
        val file = File(filePath)

        val applyResult = deps.applyWallpaper(file, schedule.target)
        return when (applyResult) {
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
                if (persistSchedule || persistRotationProgress) {
                    val nextApprox = if ((persistSchedule || shouldResetTimer) && schedule.enabled && !schedule.paused) {
                        nextRun
                    } else {
                        schedule.nextApproximateRunAt
                    }
                    val updatedSchedule = schedule.copy(
                        lastAppliedId = chosen.id,
                        lastHomeAppliedId = if (applyResult.appliedTarget == WallpaperTarget.HOME || applyResult.appliedTarget == WallpaperTarget.BOTH) chosen.id else schedule.lastHomeAppliedId,
                        lastLockAppliedId = if (applyResult.appliedTarget == WallpaperTarget.LOCK || applyResult.appliedTarget == WallpaperTarget.BOTH) chosen.id else schedule.lastLockAppliedId,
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
                deps.updateScreenState(applyResult.appliedTarget, chosen.id, now)
                deps.recordAppliedHistory(chosen.id, applyResult.appliedTarget, now)
                deps.notifyApplied(settings, chosen.title)
                deps.refreshWidget(chosen.title, filePath)

                // Best-effort prefetch to keep at least 2 AMOLED images cached offline when auto-fetch is enabled.
                if (settings.rotationAutoFetchAmoled && amoledOnly && availableLocal.count { RotationLogic.isAmoledCandidate(it) } < 2) {
                    val wifiOnly = schedule.wifiOnlyDownloads || settings.wifiOnlyDownloads
                    if (deps.isNetworkAllowed(wifiOnly)) {
                        runCatching {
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
}

/**
 * Inexact WorkManager-based automatic AMOLED wallpaper changer.
 * Deliberately avoids SCHEDULE_EXACT_ALARM to honor Play Policy and battery life.
 */
class WallpaperRotationWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val slotId = inputData.getInt(RotationScheduler.KEY_SLOT_ID, RotationScheduler.SLOT_HOME)
        val executor = createExecutor(applicationContext, slotId = slotId)
        val ignoreWindow = inputData.getBoolean(KEY_IGNORE_WINDOW, false)
        return when (executor.execute(ignoreScheduleWindow = ignoreWindow)) {
            is RotationExecutionOutcome.Applied,
            is RotationExecutionOutcome.Skipped,
            -> Result.success()
            is RotationExecutionOutcome.RetryLater -> {
                if (runAttemptCount < MAX_RETRY_ATTEMPTS) Result.retry() else Result.success()
            }
        }
    }

    companion object {
        const val KEY_IGNORE_WINDOW = "ignore_schedule_window"
        const val MAX_RETRY_ATTEMPTS = 3

        fun createExecutor(
            appContext: Context,
            useDefaultScheduleIfMissing: Boolean = false,
            slotId: Int = RotationScheduler.SLOT_HOME,
        ): RotationExecutor {
            val db = KromaDatabase.getInstance(appContext)
            val playlistDao = db.playlistDao()
            val wallpaperDao = db.wallpaperDao()
            val localDao = db.localMediaDao()
            val historyDao = db.historyDao()
            val screenStateDao = db.screenWallpaperStateDao()
            val settingsRepo = SettingsRepository(appContext)
            val applyManager = WallpaperApplyManager(appContext)
            val appContainer = (appContext as? KromaApplication)?.container
            val otherSlotId = if (slotId == RotationScheduler.SLOT_LOCK) RotationScheduler.SLOT_HOME else RotationScheduler.SLOT_LOCK
            val defaultTarget = if (slotId == RotationScheduler.SLOT_LOCK) WallpaperTarget.LOCK else WallpaperTarget.HOME
            val otherScreenTarget = if (slotId == RotationScheduler.SLOT_LOCK) WallpaperTarget.HOME else WallpaperTarget.LOCK

            return RotationExecutor(
                RotationDependencies(
                    loadSchedule = {
                        val existing = playlistDao.getScheduleById(slotId)?.toDomain()
                        if (existing != null) {
                            existing
                        } else if (useDefaultScheduleIfMissing) {
                            val settings = runCatching { settingsRepo.settingsFlow.first() }.getOrDefault(AppSettings())
                            RotationSchedule(
                                playlistId = "default_amoled",
                                enabled = false,
                                paused = false,
                                target = defaultTarget,
                                interval = com.example.domain.model.RotationInterval.DAILY,
                                wifiOnlyDownloads = settings.wifiOnlyDownloads,
                                batterySavingOnly = true,
                                chargingOnly = false,
                                avoidRecentCount = 3,
                                recentAppliedIds = emptyList(),
                                lastAppliedId = null,
                                lastAppliedAt = null,
                                nextApproximateRunAt = null,
                                slotId = slotId,
                            )
                        } else {
                            null
                        }
                    },
                    saveSchedule = { playlistDao.upsertSchedule(it.copy(slotId = slotId).toEntity(slotId)) },
                    avoidOtherScreenId = {
                        screenStateDao.getByScreen(otherScreenTarget.name)?.currentWallpaperId
                            ?: playlistDao.getScheduleById(otherSlotId)?.lastAppliedId
                    },
                    loadSettings = { runCatching { settingsRepo.settingsFlow.first() }.getOrDefault(AppSettings()) },
                    loadPlaylist = { id -> playlistDao.getById(id)?.toDomain() },
                    loadLocalImages = {
                        val downloaded = wallpaperDao.getDownloaded().map { it.toDomain() }
                        val imported = localDao.getAll().map { it.toDomain().toWallpaper() }
                        (downloaded + imported).distinctBy { it.id }
                    },
                    isNetworkAllowed = { wifiOnly -> isNetworkAllowed(appContext, wifiOnly) },
                    fetchAndDownloadAmoled = { excludeIds ->
                        val container = appContainer ?: return@RotationDependencies null
                        val page = container.discoveryRepository.search(
                            WallpaperQuery(
                                text = "dark obsidian night sky minimalist amoled",
                                categoryId = "dark_amoled",
                                mediaType = MediaType.IMAGE,
                                page = 1,
                                pageSize = 20,
                            ),
                        )
                        val candidate = page.items
                            .filter { it.id !in excludeIds && it.license.isDownloadAllowed && RotationLogic.isAmoledCandidate(it) }
                            .randomOrNull()
                            ?: return@RotationDependencies null

                        val taggedCandidate = candidate.copy(
                            categoryIds = (candidate.categoryIds + "dark_amoled").distinct(),
                        )
                        val download = container.downloadManager.downloadWallpaper(taggedCandidate)
                        val savedFile = download.getOrNull() ?: return@RotationDependencies null
                        taggedCandidate.copy(localFilePath = savedFile.absolutePath)
                    },
                    applyWallpaper = { file, target -> applyManager.applyStaticWallpaper(file, target) },
                    recordAppliedHistory = { mediaId, target, timestamp ->
                        historyDao.removePrevious(mediaId, HistoryType.APPLIED.name)
                        historyDao.insert(
                            HistoryEntity(
                                mediaId = mediaId,
                                type = HistoryType.APPLIED.name,
                                target = target.name,
                                timestamp = timestamp,
                            ),
                        )
                    },
                    updateScreenState = { target, wallpaperId, timestamp ->
                        when (target) {
                            WallpaperTarget.HOME -> screenStateDao.upsert(
                                com.example.core.database.ScreenWallpaperStateEntity(WallpaperTarget.HOME.name, wallpaperId, timestamp),
                            )
                            WallpaperTarget.LOCK -> screenStateDao.upsert(
                                com.example.core.database.ScreenWallpaperStateEntity(WallpaperTarget.LOCK.name, wallpaperId, timestamp),
                            )
                            WallpaperTarget.BOTH -> {
                                screenStateDao.upsert(
                                    com.example.core.database.ScreenWallpaperStateEntity(WallpaperTarget.HOME.name, wallpaperId, timestamp),
                                )
                                screenStateDao.upsert(
                                    com.example.core.database.ScreenWallpaperStateEntity(WallpaperTarget.LOCK.name, wallpaperId, timestamp),
                                )
                            }
                        }
                    },
                    onScheduleTimerReset = { updatedSchedule, now ->
                        runCatching {
                            RotationScheduler.scheduleOrUpdate(
                                context = appContext,
                                schedule = updatedSchedule,
                                slotId = slotId,
                                nowMs = now,
                            )
                        }
                    },
                    notifyApplied = { _, _ -> },
                    refreshWidget = { title, filePath ->
                        KromaWallpaperWidgetProvider.requestRefresh(appContext, title, filePath)
                    },
                ),
            )
        }

        fun isNetworkAllowed(context: Context, wifiOnly: Boolean): Boolean {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return false
            return if (wifiOnly) {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            } else {
                true
            }
        }
    }
}

object RotationScheduler {
    const val SLOT_HOME = 1
    const val SLOT_LOCK = 2
    const val KEY_SLOT_ID = "rotation_slot_id"

    const val UNIQUE_WORK_NAME = "kroma_auto_rotation"
    const val UNIQUE_WORK_HOME = "kroma_auto_rotation_home"
    const val UNIQUE_WORK_LOCK = "kroma_auto_rotation_lock"
    const val UNIQUE_ONE_TIME_NAME = "kroma_auto_rotation_now"
    const val TAG_ROTATION = "kroma_wallpaper_rotation"

    private const val SLOT_HOME_PREFIX = "slot_home_"
    private const val SLOT_LOCK_PREFIX = "slot_lock_"

    fun uniqueWorkNameForSlot(slotId: Int): String =
        if (slotId == SLOT_LOCK) UNIQUE_WORK_LOCK else UNIQUE_WORK_HOME

    fun isSlotOwnedPlaylistId(playlistId: String): Boolean =
        playlistId.startsWith(SLOT_HOME_PREFIX) || playlistId.startsWith(SLOT_LOCK_PREFIX)

    fun ownerSlotForPlaylistId(playlistId: String): Int? = when {
        playlistId.startsWith(SLOT_HOME_PREFIX) -> SLOT_HOME
        playlistId.startsWith(SLOT_LOCK_PREFIX) -> SLOT_LOCK
        else -> null
    }

    fun basePlaylistId(playlistId: String): String =
        playlistId.removePrefix(SLOT_HOME_PREFIX).removePrefix(SLOT_LOCK_PREFIX)

    fun slotPlaylistId(baseId: String, slotId: Int): String {
        val cleanBase = basePlaylistId(baseId)
        val prefix = if (slotId == SLOT_LOCK) SLOT_LOCK_PREFIX else SLOT_HOME_PREFIX
        return "$prefix$cleanBase"
    }

    fun collectionIdFromPlaylistId(playlistId: String): String? {
        val base = basePlaylistId(playlistId)
        return if (base.startsWith("col_")) base.removePrefix("col_") else null
    }

    internal fun computeInitialDelayMs(
        schedule: RotationSchedule,
        nowMs: Long = System.currentTimeMillis(),
    ): Long {
        val intervalMs = schedule.interval.minutes.coerceAtLeast(15L) * 60_000L
        return when {
            schedule.nextApproximateRunAt != null -> (schedule.nextApproximateRunAt - nowMs).coerceAtLeast(0L)
            schedule.configuredAt != null -> ((schedule.configuredAt + intervalMs) - nowMs).coerceAtLeast(0L)
            else -> 0L
        }
    }

    internal fun buildPeriodicRequest(
        schedule: RotationSchedule,
        slotId: Int = schedule.slotId,
        nowMs: Long = System.currentTimeMillis(),
    ): PeriodicWorkRequest {
        val constraints = Constraints.Builder()
            .setRequiresBatteryNotLow(schedule.batterySavingOnly)
            .setRequiresCharging(schedule.chargingOnly)
            .setRequiredNetworkType(NetworkType.NOT_REQUIRED) // Rotation works offline using cached/local media
            .build()

        val intervalMinutes = schedule.interval.minutes.coerceAtLeast(15L)
        val initialDelayMs = computeInitialDelayMs(schedule, nowMs)
        val slotTag = if (slotId == SLOT_LOCK) "slot_lock" else "slot_home"
        val builder = PeriodicWorkRequestBuilder<WallpaperRotationWorker>(
            intervalMinutes,
            TimeUnit.MINUTES,
        )
            .setConstraints(constraints)
            .setInputData(androidx.work.workDataOf(KEY_SLOT_ID to slotId))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15L, TimeUnit.MINUTES)
            .addTag(TAG_ROTATION)
            .addTag(slotTag)
            .addTag("interval_${schedule.interval.name.lowercase()}")

        if (initialDelayMs > 0L) {
            builder.setInitialDelay(initialDelayMs, TimeUnit.MILLISECONDS)
        }
        return builder.build()
    }

    fun scheduleOrUpdate(
        context: Context,
        schedule: RotationSchedule,
        slotId: Int = schedule.slotId,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        val wm = WorkManager.getInstance(context)
        // Always retire the legacy combined worker so it never fights with independent Home/Lock timers.
        wm.cancelUniqueWork(UNIQUE_WORK_NAME)
        val workName = uniqueWorkNameForSlot(slotId)
        if (!schedule.enabled || schedule.paused) {
            wm.cancelUniqueWork(workName)
            return
        }
        val request = buildPeriodicRequest(schedule, slotId = slotId, nowMs = nowMs)
        // CANCEL_AND_REENQUEUE resets this slot's initial delay so it counts strictly from its own set time.
        wm.enqueueUniquePeriodicWork(
            workName,
            ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE,
            request,
        )
    }

    fun enqueueImmediateRun(
        context: Context,
        ignoreScheduleWindow: Boolean = true,
        slotId: Int = SLOT_HOME,
    ) {
        val request = OneTimeWorkRequestBuilder<WallpaperRotationWorker>()
            .setInputData(
                androidx.work.workDataOf(
                    WallpaperRotationWorker.KEY_IGNORE_WINDOW to ignoreScheduleWindow,
                    KEY_SLOT_ID to slotId,
                ),
            )
            .addTag(TAG_ROTATION)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            "${UNIQUE_ONE_TIME_NAME}_$slotId",
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    fun cancel(context: Context, slotId: Int? = null) {
        val wm = WorkManager.getInstance(context)
        if (slotId == null) {
            wm.cancelUniqueWork(UNIQUE_WORK_NAME)
            wm.cancelUniqueWork(UNIQUE_WORK_HOME)
            wm.cancelUniqueWork(UNIQUE_WORK_LOCK)
        } else {
            wm.cancelUniqueWork(uniqueWorkNameForSlot(slotId))
        }
    }
}

class ScheduleRestoreReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_TIME_CHANGED ||
            action == Intent.ACTION_TIMEZONE_CHANGED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            val pending = goAsync()
            Thread {
                try {
                    val db = KromaDatabase.getInstance(context.applicationContext)
                    kotlinx.coroutines.runBlocking {
                        db.playlistDao().getAllSchedules().forEach { entity ->
                            val schedule = entity.toDomain()
                            if (schedule.enabled && !schedule.paused) {
                                RotationScheduler.scheduleOrUpdate(
                                    context.applicationContext,
                                    schedule,
                                    slotId = entity.id,
                                )
                            }
                        }
                    }
                } finally {
                    pending.finish()
                }
            }.start()
        }
    }
}
