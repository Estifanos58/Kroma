package com.example.platform.livewallpaper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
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
import com.example.platform.wallpaper.WallpaperApplyManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.roundToInt

/**
 * Android WallpaperService supporting:
 * 1) Muted, looping local video wallpapers powered by Media3 ExoPlayer.
 * 2) Lightweight sensor/scroll-driven parallax depth wallpapers for still images.
 *
 * Strictly releases player/sensor/bitmap resources when hidden or destroyed.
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
                        drawFallbackPoster()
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
                volume = if (config.muted) 0f else 0f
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
                        loadPosterBitmap()
                        drawFallbackPoster()
                    }
                })
                prepare()
                playWhenReady = visibleState
            }
            exoPlayer = player
        }

        private fun loadPosterBitmap() {
            val targetPath = config.posterPath.ifBlank { config.mediaPath }
            if (targetPath.isBlank()) return
            val file = File(targetPath)
            if (!file.exists()) return
            posterBitmap?.recycle()
            posterBitmap = WallpaperApplyManager.decodeBoundedBitmap(file, maxDimension = 1920)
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
                canvas.drawColor(Color.BLACK)
                val bmp = posterBitmap
                if (bmp == null || bmp.isRecycled) return

                val w = canvas.width.toFloat()
                val h = canvas.height.toFloat()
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

        private fun drawFallbackPoster() {
            drawStaticOrParallaxFrame()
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
