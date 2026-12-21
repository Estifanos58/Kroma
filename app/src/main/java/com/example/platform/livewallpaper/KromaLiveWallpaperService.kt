package com.example.platform.livewallpaper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.example.core.datastore.SettingsRepository
import com.example.domain.model.LiveWallpaperConfig
import com.example.domain.model.LiveWallpaperMode
import com.example.platform.media.MediaInspectorAndImporter
import com.example.platform.wallpaper.WallpaperApplyManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/**
 * Android WallpaperService supporting:
 * 1) Muted, looping local video wallpapers powered by Media3 ExoPlayer.
 * 2) Lightweight sensor/scroll-driven parallax depth wallpapers for still images.
 *
 * Strictly releases player/sensor/bitmap resources when hidden or destroyed, and provides
 * reliable video poster extraction + stylized obsidian fallback if video decoding fails.
 */
class KromaLiveWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = KromaEngine()

    inner class KromaEngine : Engine(), SensorEventListener {
        private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private val settingsRepo by lazy { SettingsRepository(applicationContext) }
        private val sensorManager by lazy {
            applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        }

        private var exoPlayer: ExoPlayer? = null
        private var config: LiveWallpaperConfig = LiveWallpaperConfig()
        private var loadJob: Job? = null
        private var posterJob: Job? = null
        private var posterBitmap: Bitmap? = null
        private var visibleState: Boolean = false
        private var scrollOffsetX: Float = 0.5f
        private var tiltX: Float = 0f
        private var tiltY: Float = 0f
        private var surfaceReady: Boolean = false

        override fun onSurfaceCreated(holder: SurfaceHolder) {
            super.onSurfaceCreated(holder)
            surfaceReady = true
            reloadConfigAndStart()
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            if (config.mode == LiveWallpaperMode.PARALLAX_IMAGE || exoPlayer == null) {
                drawStaticOrParallaxFrame()
            }
        }

        override fun onVisibilityChanged(visible: Boolean) {
            visibleState = visible
            if (visible) {
                reloadConfigAndStart()
            } else {
                pauseAndReleaseResources()
            }
        }

        override fun onOffsetsChanged(
            xOffset: Float,
            yOffset: Float,
            xOffsetStep: Float,
            yOffsetStep: Float,
            xPixelOffset: Int,
            yPixelOffset: Int,
        ) {
            scrollOffsetX = xOffset.coerceIn(0f, 1f)
            if (visibleState && config.mode == LiveWallpaperMode.PARALLAX_IMAGE) {
                drawStaticOrParallaxFrame()
            }
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            surfaceReady = false
            pauseAndReleaseResources()
            super.onSurfaceDestroyed(holder)
        }

        override fun onDestroy() {
            pauseAndReleaseResources()
            loadJob?.cancel()
            posterJob?.cancel()
            posterBitmap?.recycle()
            posterBitmap = null
            engineScope.cancel()
            super.onDestroy()
        }

        private fun reloadConfigAndStart() {
            loadJob?.cancel()
            loadJob = engineScope.launch {
                config = runCatching { settingsRepo.liveConfigFlow.first() }.getOrDefault(LiveWallpaperConfig())
                if (!visibleState || !surfaceReady) return@launch

                if (config.mode == LiveWallpaperMode.VIDEO && config.mediaPath.isNotBlank()) {
                    val file = File(config.mediaPath)
                    if (file.exists()) {
                        startVideoPlayback(file)
                    } else {
                        loadPosterOrGenerateAsync()
                    }
                } else {
                    releasePlayer()
                    loadPosterBitmap()
                    registerParallaxSensorIfAllowed()
                    drawStaticOrParallaxFrame()
                }
            }
        }

        private fun startVideoPlayback(file: File) {
            unregisterSensor()
            releasePlayer()

            val player = ExoPlayer.Builder(applicationContext).build().apply {
                // Strictly mute live wallpaper audio by default per Master Plan Section 2.4
                volume = 0f
                repeatMode = Player.REPEAT_MODE_ONE
                setVideoSurfaceHolder(surfaceHolder)

                val mediaItemBuilder = MediaItem.Builder().setUri(Uri.fromFile(file))
                if (config.trimEndMs > config.trimStartMs && config.trimStartMs >= 0L) {
                    mediaItemBuilder.setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(config.trimStartMs)
                            .setEndPositionMs(config.trimEndMs)
                            .build(),
                    )
                }
                setMediaItem(mediaItemBuilder.build())
                addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        // Graceful static poster fallback if codec/device cannot decode
                        releasePlayer()
                        loadPosterOrGenerateAsync()
                    }
                })
                prepare()
                playWhenReady = visibleState
            }
            exoPlayer = player
        }

        private fun loadPosterOrGenerateAsync() {
            posterJob?.cancel()
            posterJob = engineScope.launch {
                val loaded = withContext(Dispatchers.IO) {
                    resolvePosterBitmap()
                }
                posterBitmap?.recycle()
                posterBitmap = loaded
                drawStaticOrParallaxFrame()
            }
        }

        private fun resolvePosterBitmap(): Bitmap? {
            // 1. Check explicit poster image path (never attempt BitmapFactory on video files)
            if (config.posterPath.isNotBlank() && !isVideoFileName(config.posterPath)) {
                val explicitPoster = File(config.posterPath)
                if (explicitPoster.exists()) {
                    WallpaperApplyManager.decodeBoundedBitmapWithExif(explicitPoster, maxDimension = 1920)
                        ?.let { return it }
                }
            }

            // 2. If mediaPath is a still image, decode directly with EXIF normalization
            if (config.mediaPath.isNotBlank() && !isVideoFileName(config.mediaPath)) {
                val imageFile = File(config.mediaPath)
                if (imageFile.exists()) {
                    WallpaperApplyManager.decodeBoundedBitmapWithExif(imageFile, maxDimension = 1920)
                        ?.let { return it }
                }
            }

            // 3. If mediaPath is a video, extract a cached poster frame lazily
            if (config.mediaPath.isNotBlank() && isVideoFileName(config.mediaPath)) {
                val videoFile = File(config.mediaPath)
                if (videoFile.exists()) {
                    val derivedPoster = File(
                        File(applicationContext.filesDir, "posters").apply { mkdirs() },
                        "fallback_${videoFile.nameWithoutExtension}.jpg",
                    )
                    if (!derivedPoster.exists()) {
                        kotlinx.coroutines.runBlocking {
                            MediaInspectorAndImporter.extractVideoPoster(videoFile, derivedPoster, maxDimension = 1280)
                        }
                    }
                    if (derivedPoster.exists()) {
                        WallpaperApplyManager.decodeBoundedBitmapWithExif(derivedPoster, maxDimension = 1920)
                            ?.let { return it }
                    }
                }
            }
            return null
        }

        private fun isVideoFileName(path: String): Boolean {
            val lower = path.lowercase()
            return lower.endsWith(".mp4") || lower.endsWith(".webm") || lower.endsWith(".mkv") || lower.endsWith(".mov")
        }

        private fun loadPosterBitmap() {
            posterBitmap?.recycle()
            posterBitmap = resolvePosterBitmap()
        }

        private fun registerParallaxSensorIfAllowed() {
            if (config.batterySaver || config.parallaxIntensity <= 0.01f) {
                unregisterSensor()
                return
            }
            val sensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
            sensorManager?.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)
        }

        private fun unregisterSensor() {
            runCatching { sensorManager?.unregisterListener(this) }
        }

        override fun onSensorChanged(event: SensorEvent?) {
            if (!visibleState || event == null) return
            val rawX = (event.values[0] / 9.8f).coerceIn(-1f, 1f)
            val rawY = (event.values[1] / 9.8f).coerceIn(-1f, 1f)
            tiltX = tiltX * 0.85f + rawX * 0.15f
            tiltY = tiltY * 0.85f + rawY * 0.15f
            drawStaticOrParallaxFrame()
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

        private fun drawStaticOrParallaxFrame() {
            val holder = surfaceHolder
            var canvas: Canvas? = null
            try {
                canvas = holder.lockCanvas() ?: return
                val w = canvas.width.toFloat()
                val h = canvas.height.toFloat()
                val bmp = posterBitmap
                if (bmp == null || bmp.isRecycled) {
                    drawGracefulObsidianFallback(canvas, w, h)
                    return
                }

                canvas.drawColor(Color.BLACK)
                val intensity = config.parallaxIntensity.coerceIn(0f, 1f)
                val scalePad = 1f + intensity * 0.12f
                val srcAspect = bmp.width.toFloat() / bmp.height.toFloat()
                val dstAspect = w / h

                val drawW: Float
                val drawH: Float
                if (srcAspect > dstAspect) {
                    drawH = h * scalePad
                    drawW = drawH * srcAspect
                } else {
                    drawW = w * scalePad
                    drawH = drawW / srcAspect
                }

                val extraX = (drawW - w) / 2f
                val extraY = (drawH - h) / 2f
                val shiftX = ((scrollOffsetX - 0.5f) * -extraX) + (tiltX * extraX * 0.65f)
                val shiftY = (tiltY * extraY * 0.65f)
                val left = ((w - drawW) / 2f + shiftX).roundToInt()
                val top = ((h - drawH) / 2f + shiftY).roundToInt()

                val dst = Rect(left, top, (left + drawW).roundToInt(), (top + drawH).roundToInt())
                val paint = Paint(Paint.FILTER_BITMAP_FLAG)
                canvas.drawBitmap(bmp, null, dst, paint)
            } catch (_: Exception) {
                // Safe guard against surface race during teardown
            } finally {
                if (canvas != null) {
                    runCatching { holder.unlockCanvasAndPost(canvas) }
                }
            }
        }

        private fun drawGracefulObsidianFallback(canvas: Canvas, w: Float, h: Float) {
            val grad = Paint().apply {
                shader = LinearGradient(
                    0f, 0f, w, h,
                    intArrayOf(Color.rgb(5, 7, 12), Color.rgb(16, 28, 34), Color.rgb(10, 8, 22)),
                    floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRect(0f, 0f, w, h, grad)
        }

        private fun pauseAndReleaseResources() {
            unregisterSensor()
            releasePlayer()
        }

        private fun releasePlayer() {
            exoPlayer?.let { p ->
                runCatching {
                    p.stop()
                    p.clearVideoSurface()
                    p.release()
                }
            }
            exoPlayer = null
        }
    }
}
