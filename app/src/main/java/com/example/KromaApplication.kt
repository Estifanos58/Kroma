package com.example

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.example.app.KromaContainer
import com.example.core.network.NetworkClientFactory

class KromaApplication : Application(), ImageLoaderFactory {

    lateinit var container: KromaContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = KromaContainer(this)
        container.notificationHelper.ensureChannels()
    }

    /**
     * Bounded Coil thumbnail memory + disk cache per Master Plan Section 10.1.
     */
    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .okHttpClient(container.mediaHttpClient)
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
