package com.example.platform.scheduling

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.KromaApplication
import com.example.core.coroutines.runCatchingCancellable
import com.example.core.database.KromaDatabase
import com.example.core.datastore.SettingsRepository
import com.example.data.local.toDomain
import com.example.domain.model.AppSettings
import com.example.domain.model.MediaType
import com.example.domain.model.WallpaperQuery
import com.example.domain.policy.RotationLogic
import kotlinx.coroutines.flow.first
import java.io.File

/**
 * Opportunistic background worker constrained to unmetered Wi-Fi and charging power.
 * Pre-fetches upcoming online-only collection wallpapers or fresh AMOLED picks so rotation works offline.
 */
class PrefetchRotationWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as? KromaApplication)?.container ?: return Result.success()
        val settings = runCatchingCancellable { SettingsRepository(applicationContext).settingsFlow.first() }
            .getOrDefault(AppSettings())
        if (!settings.rotationPrefetchWifiCharging) return Result.success()

        val db = KromaDatabase.getInstance(applicationContext)
        val schedules = db.playlistDao().getAllSchedules()
        val referencedIds = schedules.flatMap { schedule ->
            db.playlistDao().getById(schedule.playlistId)
                ?.itemIdsCsv
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                .orEmpty()
        }.distinct()

        // 1. Pre-fetch up to 3 online-only items referenced by active rotation schedules
        var downloadedCount = 0
        for (mediaId in referencedIds) {
            if (downloadedCount >= MAX_PREFETCH_ITEMS) break
            val entity = db.wallpaperDao().getById(mediaId) ?: continue
            val alreadyLocal = entity.localFilePath?.let { File(it).exists() } == true
            if (alreadyLocal || entity.downloadUri.isNullOrBlank()) continue
            val wp = entity.toDomain()
            val dl = runCatchingCancellable { container.downloadManager.downloadWallpaper(wp) }.getOrNull()
            if (dl?.isSuccess == true) downloadedCount++
        }

        // 2. If auto-fetch AMOLED is enabled and few dark images are cached locally, warm one more
        if (downloadedCount == 0 && settings.rotationAutoFetchAmoled) {
            val existing = db.wallpaperDao().getDownloaded().map { it.id }.toSet()
            val page = runCatchingCancellable {
                container.discoveryRepository.search(
                    WallpaperQuery(
                        text = "dark obsidian night sky minimalist amoled",
                        categoryId = "dark_amoled",
                        mediaType = MediaType.IMAGE,
                        page = 1,
                        pageSize = 12,
                    ),
                )
            }.getOrNull()
            val pick = page?.items
                ?.firstOrNull { it.id !in existing && it.license.isDownloadAllowed && RotationLogic.isAmoledCandidate(it) }
            if (pick != null) {
                runCatchingCancellable { container.downloadManager.downloadWallpaper(pick) }
            }
        }

        return Result.success()
    }

    companion object {
        const val UNIQUE_PREFETCH_WORK = "kroma_rotation_prefetch_wifi_charging"
        const val MAX_PREFETCH_ITEMS = 3
    }
}
