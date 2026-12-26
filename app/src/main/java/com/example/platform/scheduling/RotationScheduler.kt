package com.example.platform.scheduling

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.example.domain.model.RotationSchedule
import java.util.concurrent.TimeUnit

/**
 * WorkManager scheduling and slot-scoped playlist ID helpers for independent Home/Lock rotation.
 */
object RotationScheduler {
    const val SLOT_HOME = 1
    const val SLOT_LOCK = 2
    const val KEY_SLOT_ID = "rotation_slot_id"

    const val UNIQUE_WORK_NAME = "kroma_auto_rotation"
    const val UNIQUE_WORK_HOME = "kroma_auto_rotation_home"
    const val UNIQUE_WORK_LOCK = "kroma_auto_rotation_lock"
    const val UNIQUE_ONE_TIME_NAME = "kroma_auto_rotation_now"
    const val TAG_ROTATION = "kroma_wallpaper_rotation"
    const val MAX_POLL_INTERVAL_MINUTES = 60L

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

    fun pollIntervalMinutes(intervalMinutes: Long): Long =
        intervalMinutes.coerceIn(15L, MAX_POLL_INTERVAL_MINUTES)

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
            .setRequiredNetworkType(NetworkType.NOT_REQUIRED)
            .build()

        // Poll at most hourly; RotationExecutor checks nextApproximateRunAt so longer intervals only change when due.
        val intervalMinutes = pollIntervalMinutes(schedule.interval.minutes)
        val initialDelayMs = computeInitialDelayMs(schedule, nowMs)
        val slotTag = if (slotId == SLOT_LOCK) "slot_lock" else "slot_home"
        val builder = PeriodicWorkRequestBuilder<WallpaperRotationWorker>(
            intervalMinutes,
            TimeUnit.MINUTES,
        )
            .setConstraints(constraints)
            .setInputData(workDataOf(KEY_SLOT_ID to slotId))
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
        wm.cancelUniqueWork(UNIQUE_WORK_NAME)
        val workName = uniqueWorkNameForSlot(slotId)
        if (!schedule.enabled || schedule.paused) {
            wm.cancelUniqueWork(workName)
            return
        }
        val request = buildPeriodicRequest(schedule, slotId = slotId, nowMs = nowMs)
        wm.enqueueUniquePeriodicWork(
            workName,
            ExistingPeriodicWorkPolicy.UPDATE,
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
                workDataOf(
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

    fun schedulePrefetch(context: Context, enabled: Boolean) {
        val wm = WorkManager.getInstance(context)
        if (!enabled) {
            wm.cancelUniqueWork(PrefetchRotationWorker.UNIQUE_PREFETCH_WORK)
            return
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.UNMETERED)
            .setRequiresCharging(true)
            .setRequiresBatteryNotLow(true)
            .build()
        val request = PeriodicWorkRequestBuilder<PrefetchRotationWorker>(12L, TimeUnit.HOURS)
            .setConstraints(constraints)
            .addTag(TAG_ROTATION)
            .addTag("prefetch")
            .build()
        wm.enqueueUniquePeriodicWork(
            PrefetchRotationWorker.UNIQUE_PREFETCH_WORK,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    fun cancel(context: Context, slotId: Int? = null) {
        val wm = WorkManager.getInstance(context)
        if (slotId == null) {
            wm.cancelUniqueWork(UNIQUE_WORK_NAME)
            wm.cancelUniqueWork(UNIQUE_WORK_HOME)
            wm.cancelUniqueWork(UNIQUE_WORK_LOCK)
            wm.cancelUniqueWork(PrefetchRotationWorker.UNIQUE_PREFETCH_WORK)
        } else {
            wm.cancelUniqueWork(uniqueWorkNameForSlot(slotId))
        }
    }
}

