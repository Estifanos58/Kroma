package com.example.platform.scheduling

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.KromaApplication
import com.example.core.coroutines.runCatchingCancellable
import com.example.core.database.HistoryEntity
import com.example.core.database.KromaDatabase
import com.example.core.database.ScreenWallpaperStateEntity
import com.example.core.datastore.SettingsRepository
import com.example.data.local.toDomain
import com.example.data.local.toEntity
import com.example.data.local.toWallpaper
import com.example.domain.model.AppSettings
import com.example.domain.model.HistoryType
import com.example.domain.model.MediaType
import com.example.domain.model.RotationInterval
import com.example.domain.model.RotationSchedule
import com.example.domain.model.WallpaperQuery
import com.example.domain.model.WallpaperTarget
import com.example.domain.policy.RotationLogic
import com.example.platform.wallpaper.WallpaperApplyManager
import com.example.platform.widget.KromaGlanceWidget
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/**
 * Inexact WorkManager-based automatic wallpaper changer.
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
                            val settings = runCatchingCancellable { settingsRepo.settingsFlow.first() }.getOrDefault(AppSettings())
                            RotationSchedule(
                                playlistId = "default_amoled",
                                enabled = false,
                                paused = false,
                                target = defaultTarget,
                                interval = RotationInterval.DAILY,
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
                    loadSettings = { runCatchingCancellable { settingsRepo.settingsFlow.first() }.getOrDefault(AppSettings()) },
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
                    applyWallpaper = { file, target ->
                        val settings = runCatchingCancellable { settingsRepo.settingsFlow.first() }.getOrDefault(AppSettings())
                        applyManager.applyStaticWallpaper(
                            file = file,
                            target = target,
                            borderMode = settings.originalBorderMode,
                            borderColorHex = settings.originalBorderColorHex,
                        )
                    },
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
                                ScreenWallpaperStateEntity(WallpaperTarget.HOME.name, wallpaperId, timestamp),
                            )
                            WallpaperTarget.LOCK -> screenStateDao.upsert(
                                ScreenWallpaperStateEntity(WallpaperTarget.LOCK.name, wallpaperId, timestamp),
                            )
                            WallpaperTarget.BOTH -> {
                                screenStateDao.upsert(
                                    ScreenWallpaperStateEntity(WallpaperTarget.HOME.name, wallpaperId, timestamp),
                                )
                                screenStateDao.upsert(
                                    ScreenWallpaperStateEntity(WallpaperTarget.LOCK.name, wallpaperId, timestamp),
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
                        KromaGlanceWidget.requestRefresh(appContext, title, filePath)
                    },
                    isSystemDarkMode = { RotationTriggerEvaluator.isSystemDarkMode(appContext) },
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

class ScheduleRestoreReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_TIME_CHANGED ||
            action == Intent.ACTION_TIMEZONE_CHANGED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            val pending = goAsync()
            val appContext = context.applicationContext
            Thread {
                try {
                    val db = KromaDatabase.getInstance(appContext)
                    runBlocking {
                        var hasActiveSchedule = false
                        db.playlistDao().getAllSchedules().forEach { entity ->
                            val schedule = entity.toDomain()
                            if (schedule.enabled && !schedule.paused) {
                                hasActiveSchedule = true
                                RotationScheduler.scheduleOrUpdate(
                                    appContext,
                                    schedule,
                                    slotId = entity.id,
                                )
                            }
                        }
                        val settings = runCatchingCancellable {
                            SettingsRepository(appContext).settingsFlow.first()
                        }.getOrDefault(AppSettings())
                        RotationScheduler.schedulePrefetch(
                            appContext,
                            enabled = hasActiveSchedule && settings.rotationPrefetchWifiCharging,
                        )
                    }
                } finally {
                    pending.finish()
                }
            }.start()
        }
    }
}
