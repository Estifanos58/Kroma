package com.example.platform.livewallpaper

import android.animation.ValueAnimator
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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
import android.os.Build
import android.os.PowerManager
import android.service.wallpaper.WallpaperService
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.SurfaceHolder
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.example.core.coroutines.runCatchingCancellable
import com.example.core.database.KromaDatabase
import com.example.core.datastore.SettingsRepository
import com.example.domain.model.LiveWallpaperConfig
import com.example.domain.model.LiveWallpaperMode
import com.example.domain.model.MediaType
import com.example.platform.media.MediaInspectorAndImporter
import com.example.platform.scheduling.RotationScheduler
import com.example.platform.wallpaper.WallpaperApplyManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure helper for live-wallpaper auto-rotation timing and pool selection.
 */
object LiveWallpaperRotationLogic {
    const val MIN_INTERVAL_MINUTES = 15L

    fun isRotationDue(
        enabled: Boolean,
        mode: LiveWallpaperMode,
        intervalMinutes: Long,
        lastRotatedAtMs: Long,
        nowMs: Long,
    ): Boolean {
        if (!enabled || mode != LiveWallpaperMode.PARALLAX_IMAGE) return false
        if (lastRotatedAtMs <= 0L) return true
        val intervalMs = intervalMinutes.coerceAtLeast(MIN_INTERVAL_MINUTES) * 60_000L
        return (nowMs - lastRotatedAtMs) >= intervalMs
    }

    fun remainingDelayMs(
        intervalMinutes: Long,
        lastRotatedAtMs: Long,
        nowMs: Long,
    ): Long {
        val intervalMs = intervalMinutes.coerceAtLeast(MIN_INTERVAL_MINUTES) * 60_000L
        if (lastRotatedAtMs <= 0L) return 0L
        return (intervalMs - (nowMs - lastRotatedAtMs)).coerceAtLeast(1_000L)
    }

    fun selectNextPoolPath(pool: List<String>, currentPath: String): String? {
        val distinct = pool.distinct().filter { it.isNotBlank() }
        if (distinct.isEmpty()) return null
        if (distinct.size == 1) return distinct.first()
        val currentIdx = distinct.indexOf(currentPath)
        return if (currentIdx == -1) distinct.first() else distinct[(currentIdx + 1) % distinct.size]
    }
}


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

        private val powerManager by lazy {
            applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
        }

        private var exoPlayer: ExoPlayer? = null
        private var config: LiveWallpaperConfig = LiveWallpaperConfig()
        private var loadJob: Job? = null
        private var posterJob: Job? = null
        private var rotateJob: Job? = null
        private var autoRotateTimerJob: Job? = null
        private var posterBitmap: Bitmap? = null
        private var previousBitmap: Bitmap? = null
        private var crossfadeAlpha: Float = 1f
        private var crossfadeAnimator: ValueAnimator? = null
        private var visibleState: Boolean = false
        private var scrollOffsetX: Float = 0.5f
        private var motionState: ParallaxMotionState = ParallaxMotionState()
        private var activeSensorType: ParallaxSensorType = ParallaxSensorType.NONE
        private var surfaceReady: Boolean = false
        private var powerSaveReceiverRegistered: Boolean = false

        // Reusable drawing objects to avoid per-frame GC allocations
        private val dstRect = Rect()
        private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val crossfadePaint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val fallbackPaint = Paint()
        private var cachedFallbackWidth: Float = -1f
        private var cachedFallbackHeight: Float = -1f

        private val gestureDetector by lazy {
            GestureDetector(
                applicationContext,
                object : GestureDetector.SimpleOnGestureListener() {
                    override fun onDoubleTap(e: MotionEvent): Boolean {
                        if (config.doubleTapToRotate && config.mode == LiveWallpaperMode.PARALLAX_IMAGE) {
                            cycleToNextWallpaperWithCrossfade()
                            return true
                        }
                        return false
                    }
                },
            )
        }

        // Idle tracking to skip redundant canvas locks/draws when parallax settles
        private var lastDrawnBitmapId: Int = 0
        private var lastDrawnLeft: Int = Int.MIN_VALUE
        private var lastDrawnTop: Int = Int.MIN_VALUE
        private var lastDrawnRight: Int = Int.MIN_VALUE
        private var lastDrawnBottom: Int = Int.MIN_VALUE


        private val powerSaveReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == PowerManager.ACTION_POWER_SAVE_MODE_CHANGED && visibleState) {
                    if (isSystemPowerSaveActive()) {
                        unregisterSensor()
                        motionState = ParallaxMotionState()
                        invalidateLastDraw()
                        drawStaticOrParallaxFrame(force = true)
                    } else if (config.mode == LiveWallpaperMode.PARALLAX_IMAGE) {
                        registerParallaxSensorIfAllowed()
                    }
                }
            }
        }

        private fun isSystemPowerSaveActive(): Boolean = powerManager?.isPowerSaveMode == true

        private fun invalidateLastDraw() {
            lastDrawnLeft = Int.MIN_VALUE
            lastDrawnTop = Int.MIN_VALUE
            lastDrawnRight = Int.MIN_VALUE
            lastDrawnBottom = Int.MIN_VALUE
        }

        private fun registerPowerSaveReceiver() {
            if (powerSaveReceiverRegistered) return
            runCatching {
                ContextCompat.registerReceiver(
                    applicationContext,
                    powerSaveReceiver,
                    IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
                    ContextCompat.RECEIVER_NOT_EXPORTED,
                )
                powerSaveReceiverRegistered = true
            }
        }

        private fun unregisterPowerSaveReceiver() {
            if (!powerSaveReceiverRegistered) return
            runCatching { applicationContext.unregisterReceiver(powerSaveReceiver) }
            powerSaveReceiverRegistered = false
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            setTouchEventsEnabled(true)
        }

        override fun onTouchEvent(event: MotionEvent) {
            gestureDetector.onTouchEvent(event)
            super.onTouchEvent(event)
        }

        override fun onSurfaceCreated(holder: SurfaceHolder) {
            super.onSurfaceCreated(holder)
            surfaceReady = true
            invalidateLastDraw()
            reloadConfigAndStart()
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            invalidateLastDraw()
            if (config.mode == LiveWallpaperMode.PARALLAX_IMAGE || exoPlayer == null) {
                drawStaticOrParallaxFrame(force = true)
            }
        }

        override fun onVisibilityChanged(visible: Boolean) {
            visibleState = visible
            if (visible) {
                registerPowerSaveReceiver()
                invalidateLastDraw()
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
            crossfadeAnimator?.cancel()
            crossfadeAnimator = null
            loadJob?.cancel()
            posterJob?.cancel()
            rotateJob?.cancel()
            autoRotateTimerJob?.cancel()
            previousBitmap = null
            posterBitmap = null
            engineScope.cancel()
            super.onDestroy()
        }

        private fun reloadConfigAndStart() {
            loadJob?.cancel()
            loadJob = engineScope.launch {
                settingsRepo.liveConfigFlow.distinctUntilChanged().collect { latestConfig ->
                    val mediaChanged = latestConfig.mode != config.mode ||
                        latestConfig.mediaPath != config.mediaPath ||
                        latestConfig.posterPath != config.posterPath ||
                        latestConfig.trimStartMs != config.trimStartMs ||
                        latestConfig.trimEndMs != config.trimEndMs
                    val firstLoad = posterBitmap == null && exoPlayer == null
                    config = latestConfig
                    if (!visibleState || !surfaceReady) return@collect

                    if (config.mode == LiveWallpaperMode.VIDEO && config.mediaPath.isNotBlank()) {
                        val file = File(config.mediaPath)
                        if (file.exists()) {
                            if (mediaChanged || firstLoad) {
                                startVideoPlayback(file)
                            }
                        } else {
                            if (mediaChanged || firstLoad) {
                                loadPosterOrGenerateAsync()
                            }
                        }
                    } else {
                        releasePlayer()
                        if (mediaChanged || firstLoad || posterBitmap == null) {
                            loadPosterOrGenerateAsync()
                        }
                        if (!ParallaxMath.isMotionActive(config.parallaxEnabled, config.batterySaver, config.parallaxIntensity)) {
                            motionState = ParallaxMotionState()
                        }
                        registerParallaxSensorIfAllowed()
                        drawStaticOrParallaxFrame()
                        checkAndScheduleLiveAutoRotation()
                    }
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
            val snapshot = config
            posterJob?.cancel()
            posterJob = engineScope.launch {
                val loaded = resolvePosterBitmap(snapshot)
                if (!visibleState || !surfaceReady) return@launch
                posterBitmap = loaded
                invalidateLastDraw()
                drawStaticOrParallaxFrame(force = true)
            }
        }

        private suspend fun resolvePosterBitmap(snapshot: LiveWallpaperConfig): Bitmap? = withContext(Dispatchers.IO) {
            // 1. Check explicit poster image path (never attempt BitmapFactory on video files)
            if (snapshot.posterPath.isNotBlank() && !isVideoFileName(snapshot.posterPath)) {
                val explicitPoster = File(snapshot.posterPath)
                if (explicitPoster.exists()) {
                    WallpaperApplyManager.decodeBoundedBitmapWithExif(explicitPoster, maxDimension = 1920)
                        ?.let { return@withContext it }
                }
            }

            // 2. If mediaPath is a still image, decode directly with EXIF normalization
            if (snapshot.mediaPath.isNotBlank() && !isVideoFileName(snapshot.mediaPath)) {
                val imageFile = File(snapshot.mediaPath)
                if (imageFile.exists()) {
                    WallpaperApplyManager.decodeBoundedBitmapWithExif(imageFile, maxDimension = 1920)
                        ?.let { return@withContext it }
                }
            }

            // 3. If mediaPath is a video, extract a cached poster frame lazily
            if (snapshot.mediaPath.isNotBlank() && isVideoFileName(snapshot.mediaPath)) {
                val videoFile = File(snapshot.mediaPath)
                if (videoFile.exists()) {
                    val derivedPoster = File(
                        File(applicationContext.filesDir, "posters").apply { mkdirs() },
                        "fallback_${videoFile.nameWithoutExtension}.jpg",
                    )
                    if (!derivedPoster.exists()) {
                        MediaInspectorAndImporter.extractVideoPoster(videoFile, derivedPoster, maxDimension = 1280)
                    }
                    if (derivedPoster.exists()) {
                        WallpaperApplyManager.decodeBoundedBitmapWithExif(derivedPoster, maxDimension = 1920)
                            ?.let { return@withContext it }
                    }
                }
            }
            null
        }

        private fun isVideoFileName(path: String): Boolean {
            val lower = path.lowercase()
            return lower.endsWith(".mp4") || lower.endsWith(".webm") || lower.endsWith(".mkv") || lower.endsWith(".mov")
        }

        private fun lockFrameCanvas(holder: SurfaceHolder): Canvas? =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                holder.lockHardwareCanvas()
            } else {
                holder.lockCanvas()
            }

        private fun checkAndScheduleLiveAutoRotation() {
            autoRotateTimerJob?.cancel()
            if (!visibleState || !surfaceReady || !config.autoRotateEnabled || config.mode != LiveWallpaperMode.PARALLAX_IMAGE) {
                return
            }
            val now = System.currentTimeMillis()
            val rotatedNow = if (LiveWallpaperRotationLogic.isRotationDue(
                    enabled = config.autoRotateEnabled,
                    mode = config.mode,
                    intervalMinutes = config.autoRotateIntervalMinutes,
                    lastRotatedAtMs = config.lastAutoRotatedAtMs,
                    nowMs = now,
                )
            ) {
                cycleToNextWallpaperWithCrossfade(updateAutoRotateTimestamp = true)
                true
            } else {
                false
            }
            val baseLastRotated = when {
                rotatedNow -> now
                config.lastAutoRotatedAtMs > 0L -> config.lastAutoRotatedAtMs
                else -> now
            }
            val delayMs = LiveWallpaperRotationLogic.remainingDelayMs(
                intervalMinutes = config.autoRotateIntervalMinutes,
                lastRotatedAtMs = baseLastRotated,
                nowMs = now,
            )
            autoRotateTimerJob = engineScope.launch {
                delay(delayMs.coerceAtLeast(15_000L))
                if (visibleState && surfaceReady && config.autoRotateEnabled && config.mode == LiveWallpaperMode.PARALLAX_IMAGE) {
                    cycleToNextWallpaperWithCrossfade(updateAutoRotateTimestamp = true)
                    val nextDelayMs = LiveWallpaperRotationLogic.remainingDelayMs(
                        intervalMinutes = config.autoRotateIntervalMinutes,
                        lastRotatedAtMs = System.currentTimeMillis(),
                        nowMs = System.currentTimeMillis(),
                    )
                    delay(nextDelayMs.coerceAtLeast(15_000L))
                    if (visibleState && surfaceReady && config.autoRotateEnabled && config.mode == LiveWallpaperMode.PARALLAX_IMAGE) {
                        checkAndScheduleLiveAutoRotation()
                    }
                }
            }
        }

        private fun cycleToNextWallpaperWithCrossfade(updateAutoRotateTimestamp: Boolean = false) {
            if (rotateJob?.isActive == true) return
            rotateJob = engineScope.launch {
                val nextPath = withContext(Dispatchers.IO) {
                    val db = KromaDatabase.getInstance(applicationContext)
                    val downloadedById = db.wallpaperDao().getDownloaded()
                        .mapNotNull { entity -> entity.localFilePath?.takeIf { File(it).exists() }?.let { entity.id to it } }
                        .toMap()
                    val localById = db.localMediaDao().getAll()
                        .filter { it.mediaType == MediaType.IMAGE.name && !it.managedFilePath.isNullOrBlank() }
                        .mapNotNull { entity -> entity.managedFilePath?.takeIf { File(it).exists() }?.let { entity.id to it } }
                        .toMap()
                    val allById = downloadedById + localById

                    // Prefer active Home rotation playlist if it has 2+ valid local images
                    val homeSchedule = db.playlistDao().getScheduleById(RotationScheduler.SLOT_HOME)
                    val playlistPaths = homeSchedule?.playlistId?.let { plId ->
                        db.playlistDao().getById(plId)?.let { pl ->
                            val excluded = pl.excludedIdsCsv.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                            pl.itemIdsCsv.split(',')
                                .map { it.trim() }
                                .filter { it.isNotEmpty() && it !in excluded }
                                .mapNotNull { allById[it] }
                        }
                    }.orEmpty()

                    val pool = if (playlistPaths.distinct().size >= 2) {
                        playlistPaths.distinct()
                    } else {
                        allById.values.distinct()
                    }
                    LiveWallpaperRotationLogic.selectNextPoolPath(pool, config.mediaPath)
                } ?: return@launch

                val now = System.currentTimeMillis()
                if (nextPath == config.mediaPath && posterBitmap != null) {
                    if (updateAutoRotateTimestamp) {
                        config = config.copy(lastAutoRotatedAtMs = now)
                        launch(Dispatchers.IO) {
                            runCatchingCancellable {
                                settingsRepo.updateLiveAutoRotateMedia(nextPath, nextPath, now)
                            }
                        }
                    }
                    return@launch
                }
                val nextBitmap = withContext(Dispatchers.IO) {
                    WallpaperApplyManager.decodeBoundedBitmapWithExif(File(nextPath), maxDimension = 1920)
                } ?: return@launch

                crossfadeAnimator?.cancel()
                previousBitmap = posterBitmap
                posterBitmap = nextBitmap
                config = config.copy(
                    mediaPath = nextPath,
                    posterPath = nextPath,
                    lastAutoRotatedAtMs = if (updateAutoRotateTimestamp) now else config.lastAutoRotatedAtMs,
                )
                launch(Dispatchers.IO) {
                    runCatchingCancellable {
                        if (updateAutoRotateTimestamp) {
                            settingsRepo.updateLiveAutoRotateMedia(nextPath, nextPath, now)
                        } else {
                            settingsRepo.saveLiveWallpaperConfig(config)
                        }
                    }
                }

                crossfadeAlpha = 0f
                invalidateLastDraw()
                crossfadeAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 480L
                    addUpdateListener { anim ->
                        crossfadeAlpha = anim.animatedValue as Float
                        if (visibleState && surfaceReady) {
                            drawStaticOrParallaxFrame(force = true)
                        }
                        if (crossfadeAlpha >= 0.999f) {
                            previousBitmap = null
                        }
                    }
                    start()
                }
            }
        }

        private fun registerParallaxSensorIfAllowed() {
            if (isSystemPowerSaveActive() ||
                !ParallaxMath.isMotionActive(config.parallaxEnabled, config.batterySaver, config.parallaxIntensity)
            ) {
                unregisterSensor()
                activeSensorType = ParallaxSensorType.NONE
                motionState = ParallaxMotionState()
                return
            }
            val sm = sensorManager ?: return
            val gyro = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
            val accel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            val desiredType = ParallaxMath.selectSensorType(hasGyroscope = gyro != null, hasAccelerometer = accel != null)
            if (desiredType == activeSensorType && desiredType != ParallaxSensorType.NONE) {
                return
            }
            unregisterSensor()
            activeSensorType = desiredType
            val sensor = when (desiredType) {
                ParallaxSensorType.GYROSCOPE -> gyro
                ParallaxSensorType.ACCELEROMETER -> accel
                ParallaxSensorType.NONE -> null
            } ?: return
            motionState = ParallaxMotionState()
            sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
        }

        private fun unregisterSensor() {
            runCatching { sensorManager?.unregisterListener(this) }
            activeSensorType = ParallaxSensorType.NONE
        }

        override fun onSensorChanged(event: SensorEvent?) {
            if (!visibleState || event == null || event.values.size < 2) return
            if (isSystemPowerSaveActive() ||
                !ParallaxMath.isMotionActive(config.parallaxEnabled, config.batterySaver, config.parallaxIntensity)
            ) {
                unregisterSensor()
                return
            }
            val prev = motionState
            val next = when (event.sensor.type) {
                Sensor.TYPE_GYROSCOPE -> ParallaxMath.integrateGyroscope(
                    state = prev,
                    angularRateX = event.values[0],
                    angularRateY = event.values[1],
                    timestampNs = event.timestamp,
                    intensity = config.parallaxIntensity,
                )
                Sensor.TYPE_ACCELEROMETER -> ParallaxMath.smoothAccelerometer(
                    state = prev,
                    accelX = event.values[0],
                    accelY = event.values[1],
                    intensity = config.parallaxIntensity,
                )
                else -> prev
            }
            motionState = next
            // Idle when parallax settles so we don't lock the canvas on sub-pixel noise
            if (abs(next.tiltX - prev.tiltX) < 0.0008f && abs(next.tiltY - prev.tiltY) < 0.0008f) {
                return
            }
            drawStaticOrParallaxFrame(force = false)
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

        private fun drawStaticOrParallaxFrame(force: Boolean = false) {
            val holder = surfaceHolder
            var canvas: Canvas? = null
            try {
                val bmp = posterBitmap
                if (bmp == null || bmp.isRecycled) {
                    canvas = lockFrameCanvas(holder) ?: return
                    drawGracefulObsidianFallback(canvas, canvas.width.toFloat(), canvas.height.toFloat())
                    invalidateLastDraw()
                    return
                }

                val frame = holder.surfaceFrame
                val fw = frame.width().toFloat()
                val fh = frame.height().toFloat()
                if (!force && fw > 0f && fh > 0f) {
                    val transform = ParallaxMath.computeTransform(
                        srcWidth = bmp.width,
                        srcHeight = bmp.height,
                        dstWidth = fw,
                        dstHeight = fh,
                        intensity = config.parallaxIntensity,
                        scrollOffsetX = scrollOffsetX,
                        tiltX = motionState.tiltX,
                        tiltY = motionState.tiltY,
                        enabled = config.parallaxEnabled,
                    )
                    val left = ((fw - transform.drawWidth) / 2f + transform.shiftX).roundToInt()
                    val top = ((fh - transform.drawHeight) / 2f + transform.shiftY).roundToInt()
                    val right = (left + transform.drawWidth).roundToInt()
                    val bottom = (top + transform.drawHeight).roundToInt()
                    val bmpId = System.identityHashCode(bmp)
                    if (bmpId == lastDrawnBitmapId &&
                        left == lastDrawnLeft &&
                        top == lastDrawnTop &&
                        right == lastDrawnRight &&
                        bottom == lastDrawnBottom
                    ) {
                        return
                    }
                }

                canvas = lockFrameCanvas(holder) ?: return
                val w = canvas.width.toFloat()
                val h = canvas.height.toFloat()
                canvas.drawColor(Color.BLACK)
                val transform = ParallaxMath.computeTransform(
                    srcWidth = bmp.width,
                    srcHeight = bmp.height,
                    dstWidth = w,
                    dstHeight = h,
                    intensity = config.parallaxIntensity,
                    scrollOffsetX = scrollOffsetX,
                    tiltX = motionState.tiltX,
                    tiltY = motionState.tiltY,
                    enabled = config.parallaxEnabled,
                )
                val left = ((w - transform.drawWidth) / 2f + transform.shiftX).roundToInt()
                val top = ((h - transform.drawHeight) / 2f + transform.shiftY).roundToInt()
                val right = (left + transform.drawWidth).roundToInt()
                val bottom = (top + transform.drawHeight).roundToInt()

                dstRect.set(left, top, right, bottom)
                val prev = previousBitmap
                if (prev != null && !prev.isRecycled && crossfadeAlpha < 0.999f) {
                    crossfadePaint.alpha = ((1f - crossfadeAlpha) * 255f).roundToInt().coerceIn(0, 255)
                    canvas.drawBitmap(prev, null, dstRect, crossfadePaint)
                    bitmapPaint.alpha = (crossfadeAlpha * 255f).roundToInt().coerceIn(0, 255)
                    canvas.drawBitmap(bmp, null, dstRect, bitmapPaint)
                    bitmapPaint.alpha = 255
                } else {
                    bitmapPaint.alpha = 255
                    canvas.drawBitmap(bmp, null, dstRect, bitmapPaint)
                }
                lastDrawnBitmapId = System.identityHashCode(bmp)
                lastDrawnLeft = left
                lastDrawnTop = top
                lastDrawnRight = right
                lastDrawnBottom = bottom
            } catch (_: Exception) {
                // Safe guard against surface race during teardown
            } finally {
                if (canvas != null) {
                    runCatching { holder.unlockCanvasAndPost(canvas) }
                }
            }
        }

        private fun drawGracefulObsidianFallback(canvas: Canvas, w: Float, h: Float) {
            if (w != cachedFallbackWidth || h != cachedFallbackHeight || fallbackPaint.shader == null) {
                cachedFallbackWidth = w
                cachedFallbackHeight = h
                fallbackPaint.shader = LinearGradient(
                    0f, 0f, w, h,
                    intArrayOf(Color.rgb(5, 7, 12), Color.rgb(16, 28, 34), Color.rgb(10, 8, 22)),
                    floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRect(0f, 0f, w, h, fallbackPaint)
        }

        private fun pauseAndReleaseResources() {
            autoRotateTimerJob?.cancel()
            autoRotateTimerJob = null
            unregisterPowerSaveReceiver()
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
