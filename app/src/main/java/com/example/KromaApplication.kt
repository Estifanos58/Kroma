package com.example

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.example.app.KromaContainer
import com.example.core.coroutines.runCatchingCancellable
import com.example.data.local.toDomain
import com.example.domain.model.AppSettings
import com.example.platform.scheduling.RotationScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class KromaApplication : Application(), ImageLoaderFactory {

    lateinit var container: KromaContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = KromaContainer(this)
        ensureRotationSchedulesAndPrefetch()
    }

    private fun ensureRotationSchedulesAndPrefetch() {
        appScope.launch {
            runCatchingCancellable {
                container.notificationHelper.ensureChannels()
            }
            runCatchingCancellable {
                val schedules = container.database.playlistDao().getAllSchedules()
                var hasActive = false
                for (entity in schedules) {
                    val schedule = entity.toDomain()
                    if (schedule.enabled && !schedule.paused) {
                        hasActive = true
                        RotationScheduler.scheduleOrUpdate(
                            context = this@KromaApplication,
                            schedule = schedule,
                            slotId = entity.id,
                        )
                    }
                }
                val settings = runCatchingCancellable {
                    container.settingsRepository.settingsFlow.first()
                }.getOrDefault(AppSettings())
                RotationScheduler.schedulePrefetch(
                    context = this@KromaApplication,
                    enabled = hasActive && settings.rotationPrefetchWifiCharging,
                )
            }
        }
    }

    /**
     * Bounded Coil thumbnail memory + disk cache per Master Plan Section 10.1.
     */
    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .okHttpClient { container.mediaHttpClient }
            .allowHardware(true)
            .allowRgb565(true)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(128L * 1024L * 1024L) // 128 MB bounded cache
                    .build()
            }
            .crossfade(false)
            .respectCacheHeaders(false)
            .build()
    }
}
