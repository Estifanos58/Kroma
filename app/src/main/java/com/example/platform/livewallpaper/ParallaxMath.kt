package com.example.platform.livewallpaper

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

enum class ParallaxSensorType(val displayName: String) {
    GYROSCOPE("Gyroscope"),
    ACCELEROMETER("Accelerometer fallback"),
    NONE("No motion sensor"),
}

data class ParallaxMotionState(
    val tiltX: Float = 0f,
    val tiltY: Float = 0f,
    val lastTimestampNs: Long = 0L,
)

data class ParallaxTransform(
    val scalePad: Float,
    val drawWidth: Float,
    val drawHeight: Float,
    val shiftX: Float,
    val shiftY: Float,
    val extraX: Float,
    val extraY: Float,
)

/**
 * Pure, deterministic gyroscope/tilt math shared between [KromaLiveWallpaperService]
 * and the in-app interactive parallax preview so sensitivity matches 1:1.
 */
object ParallaxMath {
    const val DEFAULT_INTENSITY: Float = 0.35f
    const val MAX_OVERSCAN_RATIO: Float = 0.16f
    const val GYRO_BASE_GAIN: Float = 0.85f
    const val GYRO_SENSITIVITY_BOOST: Float = 2.0f
    const val GYRO_SPRING_DECAY_PER_SEC: Float = 2.4f
    const val GYRO_DEAD_ZONE_RAD_PER_SEC: Float = 0.015f

    val PRESET_INTENSITIES: List<Pair<Float, String>> = listOf(
        0.0f to "Off",
        0.25f to "Subtle",
        0.50f to "Balanced",
        0.80f to "Deep",
        1.0f to "Max",
    )

    fun normalizeIntensity(value: Float): Float =
        if (value.isNaN()) DEFAULT_INTENSITY else value.coerceIn(0f, 1f)

    fun strengthPercent(intensity: Float): Int =
        (normalizeIntensity(intensity) * 100f).roundToInt()

    fun sensitivityLabel(intensity: Float): String {
        val clamped = normalizeIntensity(intensity)
        return when {
            clamped <= 0.01f -> "Off"
            clamped < 0.30f -> "Subtle"
            clamped < 0.60f -> "Balanced"
            clamped < 0.85f -> "Deep"
            else -> "Maximum"
        }
    }

    fun overscanPercent(intensity: Float, enabled: Boolean = true): Int {
        if (!enabled) return 100
        return ((1f + normalizeIntensity(intensity) * MAX_OVERSCAN_RATIO) * 100f).roundToInt()
    }

    fun isMotionActive(enabled: Boolean, batterySaver: Boolean, intensity: Float): Boolean =
        enabled && !batterySaver && normalizeIntensity(intensity) > 0.01f

    fun selectSensorType(hasGyroscope: Boolean, hasAccelerometer: Boolean): ParallaxSensorType = when {
        hasGyroscope -> ParallaxSensorType.GYROSCOPE
        hasAccelerometer -> ParallaxSensorType.ACCELEROMETER
        else -> ParallaxSensorType.NONE
    }

    /**
     * Integrates gyroscope angular velocity (rad/s) into bounded, spring-centered tilt [-1, 1].
     * - Y-axis rotation (turning phone left/right) drives horizontal shift (tiltX).
     * - X-axis rotation (tilting phone forward/back) drives vertical shift (tiltY).
     */
    fun integrateGyroscope(
        state: ParallaxMotionState,
        angularRateX: Float,
        angularRateY: Float,
        timestampNs: Long,
        intensity: Float,
    ): ParallaxMotionState {
        if (state.lastTimestampNs <= 0L || timestampNs <= state.lastTimestampNs) {
            return state.copy(lastTimestampNs = timestampNs)
        }
        val dtSec = ((timestampNs - state.lastTimestampNs) / 1_000_000_000f).coerceIn(0f, 0.1f)
        val norm = normalizeIntensity(intensity)
        if (norm <= 0.01f) {
            return ParallaxMotionState(tiltX = 0f, tiltY = 0f, lastTimestampNs = timestampNs)
        }

        val gain = GYRO_BASE_GAIN * (0.4f + norm * GYRO_SENSITIVITY_BOOST)
        val filteredX = if (abs(angularRateY) < GYRO_DEAD_ZONE_RAD_PER_SEC) 0f else angularRateY
        val filteredY = if (abs(angularRateX) < GYRO_DEAD_ZONE_RAD_PER_SEC) 0f else angularRateX
        val decay = exp((-dtSec * GYRO_SPRING_DECAY_PER_SEC).toDouble()).toFloat()

        val nextX = ((state.tiltX * decay) + (filteredX * dtSec * gain)).coerceIn(-1f, 1f)
        val nextY = ((state.tiltY * decay) + (filteredY * dtSec * gain)).coerceIn(-1f, 1f)
        return ParallaxMotionState(
            tiltX = nextX,
            tiltY = nextY,
            lastTimestampNs = timestampNs,
        )
    }

    /**
     * Low-pass filtered fallback for devices without a hardware gyroscope.
     */
    fun smoothAccelerometer(
        state: ParallaxMotionState,
        accelX: Float,
        accelY: Float,
        intensity: Float,
        smoothing: Float = 0.15f,
    ): ParallaxMotionState {
        val norm = normalizeIntensity(intensity)
        if (norm <= 0.01f) return ParallaxMotionState()
        val gain = 0.5f + norm * 0.85f
        val rawX = ((accelX / 9.8f) * gain).coerceIn(-1f, 1f)
        val rawY = ((accelY / 9.8f) * gain).coerceIn(-1f, 1f)
        val alpha = smoothing.coerceIn(0.01f, 1f)
        return state.copy(
            tiltX = (state.tiltX * (1f - alpha) + rawX * alpha).coerceIn(-1f, 1f),
            tiltY = (state.tiltY * (1f - alpha) + rawY * alpha).coerceIn(-1f, 1f),
        )
    }

    fun decayToCenter(state: ParallaxMotionState, factor: Float = 0.82f): ParallaxMotionState {
        val x = state.tiltX * factor
        val y = state.tiltY * factor
        return ParallaxMotionState(
            tiltX = if (abs(x) < 0.002f) 0f else x,
            tiltY = if (abs(y) < 0.002f) 0f else y,
            lastTimestampNs = state.lastTimestampNs,
        )
    }

    /**
     * Computes guaranteed edge-free cover-scaled dimensions and clamped translation offsets.
     */
    fun computeTransform(
        srcWidth: Int,
        srcHeight: Int,
        dstWidth: Float,
        dstHeight: Float,
        intensity: Float,
        scrollOffsetX: Float = 0.5f,
        tiltX: Float = 0f,
        tiltY: Float = 0f,
        enabled: Boolean = true,
    ): ParallaxTransform {
        val safeDstW = dstWidth.coerceAtLeast(1f)
        val safeDstH = dstHeight.coerceAtLeast(1f)
        val srcAspect = srcWidth.coerceAtLeast(1).toFloat() / srcHeight.coerceAtLeast(1).toFloat()
        val dstAspect = safeDstW / safeDstH

        val norm = if (enabled) normalizeIntensity(intensity) else 0f
        val scalePad = 1f + norm * MAX_OVERSCAN_RATIO

        val drawW: Float
        val drawH: Float
        if (srcAspect > dstAspect) {
            drawH = safeDstH * scalePad
            drawW = drawH * srcAspect
        } else {
            drawW = safeDstW * scalePad
            drawH = drawW / srcAspect
        }

        val extraX = ((drawW - safeDstW) / 2f).coerceAtLeast(0f)
        val extraY = ((drawH - safeDstH) / 2f).coerceAtLeast(0f)

        val clampedScroll = scrollOffsetX.coerceIn(0f, 1f)
        val clampedTiltX = tiltX.coerceIn(-1f, 1f)
        val clampedTiltY = tiltY.coerceIn(-1f, 1f)

        val rawShiftX = if (norm <= 0.01f) 0f else {
            ((clampedScroll - 0.5f) * -extraX * 0.45f) + (clampedTiltX * extraX * 0.90f)
        }
        val rawShiftY = if (norm <= 0.01f) 0f else {
            clampedTiltY * extraY * 0.90f
        }

        return ParallaxTransform(
            scalePad = scalePad,
            drawWidth = drawW,
            drawHeight = drawH,
            shiftX = rawShiftX.coerceIn(-extraX, extraX),
            shiftY = rawShiftY.coerceIn(-extraY, extraY),
            extraX = extraX,
            extraY = extraY,
        )
    }
}
