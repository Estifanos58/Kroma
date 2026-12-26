package com.example.domain.policy

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class FitMode(val label: String) {
    FIT("Fit"),
    FILL("Fill"),
    ADJUST("Adjust"),
}

enum class OriginalBorderMode(val label: String) {
    BLUR("Blur"),
    BLACK("Black"),
    COLOR("Color"),
}

/**
 * Useful aspect presets for framing a wallpaper on phone screens.
 * [ORIGINAL] renders the complete uncropped source image centered inside a screen-sized canvas
 * with [OriginalBorderMode] borders so the launcher never crops or zooms it.
 * [EXACT_PHONE] matches the device's real display dimensions pixel-for-pixel.
 */
enum class CropPreset(val label: String, val ratioWidthToHeight: Float?) {
    ORIGINAL("Original", null),
    EXACT_PHONE("Exact", null),
    RATIO_9_20("9:20", 9f / 20f),
    RATIO_9_16("9:16", 9f / 16f),
    SQUARE_1_1("1:1", 1f),
    ;

    fun targetDimensions(
        screenWidthPx: Int,
        screenHeightPx: Int,
        sourceWidthPx: Int = 0,
        sourceHeightPx: Int = 0,
    ): Pair<Int, Int> {
        val w = screenWidthPx.coerceAtLeast(1)
        val h = screenHeightPx.coerceAtLeast(1)
        if (this == ORIGINAL || this == EXACT_PHONE) {
            return w to h
        }
        val targetRatio = ratioWidthToHeight ?: return w to h
        val isLandscape = w > h
        val effectiveRatio = if (isLandscape && targetRatio < 1f) 1f / targetRatio else targetRatio
        return if (w.toFloat() / h.toFloat() > effectiveRatio) {
            // Screen is wider than preset ratio: fit height
            (h * effectiveRatio).roundToInt().coerceAtLeast(1) to h
        } else {
            // Screen is taller than preset ratio: fit width
            w to (w / effectiveRatio).roundToInt().coerceAtLeast(1)
        }
    }
}

/**
 * Centered destination rectangle for placing a full uncropped source image onto a canvas.
 * Shared identically by the Compose preview and [com.example.platform.wallpaper.WallpaperImageProcessor].
 */
data class FitPlacement(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
)

/**
 * Immutable normalized crop parameters shared identically by the Compose WYSIWYG preview
 * and [com.example.platform.wallpaper.WallpaperApplyManager].
 *
 * Coordinate convention:
 * - [zoom] >= 1.0f multiplies the cover (fill-viewport) scale.
 * - [normPanX] in [-1f, 1f]: -1f shows the leftmost edge, 0f centered, +1f shows the rightmost edge.
 * - [normPanY] in [-1f, 1f]: -1f shows the topmost edge, 0f centered, +1f shows the bottommost edge.
 *
 * Because pan is normalized relative to the available overflow, the resulting source crop rectangle
 * is identical across any preview size that matches the target viewport aspect ratio.
 */
data class WallpaperCropSpec(
    val zoom: Float = 1f,
    val normPanX: Float = 0f,
    val normPanY: Float = 0f,
    val targetWidthPx: Int = 1080,
    val targetHeightPx: Int = 2400,
    val dimAmount: Float = 0f,
    val blurAmount: Float = 0f,
    val preserveOriginal: Boolean = false,
    val borderMode: OriginalBorderMode = OriginalBorderMode.BLUR,
    val borderColorHex: Long = WallpaperCropMath.DEFAULT_BORDER_COLOR_HEX,
) {
    fun clamped(): WallpaperCropSpec = copy(
        zoom = zoom.coerceIn(1f, 4f),
        normPanX = normPanX.coerceIn(-1f, 1f),
        normPanY = normPanY.coerceIn(-1f, 1f),
        targetWidthPx = targetWidthPx.coerceAtLeast(1),
        targetHeightPx = targetHeightPx.coerceAtLeast(1),
        dimAmount = dimAmount.coerceIn(0f, WallpaperCropMath.MAX_DIM_AMOUNT),
        blurAmount = blurAmount.coerceIn(0f, 1f),
        borderColorHex = borderColorHex or 0xFF000000L,
    )

    val isUncroppedOriginal: Boolean
        get() = preserveOriginal && zoom <= 1.005f

    val hasReadabilityEffects: Boolean
        get() = dimAmount > 0.005f || blurAmount > 0.005f
}

/**
 * Pixel-space crop rectangle within the decoded (post-EXIF-rotation) source bitmap.
 */
data class SourceCropRect(
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int,
)

/**
 * Exact viewport display transform used directly by the Compose preview layer so rendered pixels
 * match [computeSourceCropRect] identically.
 */
data class PreviewTransform(
    val displayedWidth: Float,
    val displayedHeight: Float,
    val translationX: Float,
    val translationY: Float,
    val maxOverflowX: Float,
    val maxOverflowY: Float,
    val baseScale: Float,
)

object WallpaperCropMath {

    const val DEFAULT_BORDER_COLOR_HEX = 0xFF101520L
    const val ORIGINAL_BLUR_SCRIM_ALPHA = 0.18f

    const val MIN_HIGH_RES_CAP = 2560
    const val MAX_HIGH_RES_CAP = 4096
    const val MAX_DIM_AMOUNT = 0.75f
    const val MAX_BLUR_RADIUS_DP = 22f

    /**
     * Converts normalized [blurAmount] (0..1) into the Compose blur radius in dp used on preview.
     */
    fun blurRadiusDp(blurAmount: Float): Float =
        blurAmount.coerceIn(0f, 1f) * MAX_BLUR_RADIUS_DP

    /**
     * Converts normalized [blurAmount] (0..1) into a proportional working box-blur radius for
     * bitmap rendering so a given slider value produces consistent softness across screen sizes.
     */
    fun computeBitmapBlurRadius(width: Int, height: Int, blurAmount: Float): Int {
        val clamped = blurAmount.coerceIn(0f, 1f)
        if (clamped <= 0.005f) return 0
        val shortEdge = min(width.coerceAtLeast(1), height.coerceAtLeast(1))
        val targetFraction = clamped * 0.035f
        return (shortEdge * targetFraction).roundToInt().coerceIn(1, 36)
    }

    /**
     * Returns a memory-safe decode/render ceiling scaled to the device's actual screen resolution.
     * Ensures QHD+ / 4K phones are never unnecessarily downsampled to 2560px while preventing OOM.
     */
    fun computeSafeMaxDimension(targetWidthPx: Int, targetHeightPx: Int): Int {
        val longest = max(targetWidthPx.coerceAtLeast(1), targetHeightPx.coerceAtLeast(1))
        return longest.coerceIn(MIN_HIGH_RES_CAP, MAX_HIGH_RES_CAP)
    }

    /**
     * Computes centered destination bounds fitting the complete uncropped source image inside a
     * canvas without clipping or distorting aspect ratio. Shared identically by preview and apply.
     */
    fun computeFitPlacement(
        srcWidth: Float,
        srcHeight: Float,
        canvasWidth: Float,
        canvasHeight: Float,
    ): FitPlacement {
        if (srcWidth <= 0f || srcHeight <= 0f || canvasWidth <= 0f || canvasHeight <= 0f) {
            return FitPlacement(0f, 0f, canvasWidth.coerceAtLeast(0f), canvasHeight.coerceAtLeast(0f))
        }
        val scale = min(canvasWidth / srcWidth, canvasHeight / srcHeight)
        val drawW = srcWidth * scale
        val drawH = srcHeight * scale
        return FitPlacement(
            left = (canvasWidth - drawW) / 2f,
            top = (canvasHeight - drawH) / 2f,
            width = drawW,
            height = drawH,
        )
    }

    fun computePreviewTransform(
        srcWidth: Float,
        srcHeight: Float,
        viewportWidth: Float,
        viewportHeight: Float,
        zoom: Float,
        normPanX: Float,
        normPanY: Float,
        fitInside: Boolean = false,
    ): PreviewTransform {
        if (srcWidth <= 0f || srcHeight <= 0f || viewportWidth <= 0f || viewportHeight <= 0f) {
            return PreviewTransform(
                displayedWidth = viewportWidth.coerceAtLeast(0f),
                displayedHeight = viewportHeight.coerceAtLeast(0f),
                translationX = 0f,
                translationY = 0f,
                maxOverflowX = 0f,
                maxOverflowY = 0f,
                baseScale = 1f,
            )
        }
        val clampedZoom = zoom.coerceIn(1f, 4f)
        val clampedPanX = normPanX.coerceIn(-1f, 1f)
        val clampedPanY = normPanY.coerceIn(-1f, 1f)

        val baseScale = if (fitInside && clampedZoom <= 1.005f) {
            min(viewportWidth / srcWidth, viewportHeight / srcHeight)
        } else {
            max(viewportWidth / srcWidth, viewportHeight / srcHeight)
        }
        val totalScale = baseScale * clampedZoom
        val displayedWidth = srcWidth * totalScale
        val displayedHeight = srcHeight * totalScale
        val maxOverflowX = (displayedWidth - viewportWidth).coerceAtLeast(0f)
        val maxOverflowY = (displayedHeight - viewportHeight).coerceAtLeast(0f)

        // normPanX = -1 shifts image RIGHT (+overflow/2) to expose left edge;
        // normPanX = +1 shifts image LEFT (-overflow/2) to expose right edge.
        val tx = -clampedPanX * (maxOverflowX / 2f)
        val ty = -clampedPanY * (maxOverflowY / 2f)

        return PreviewTransform(
            displayedWidth = displayedWidth,
            displayedHeight = displayedHeight,
            translationX = tx,
            translationY = ty,
            maxOverflowX = maxOverflowX,
            maxOverflowY = maxOverflowY,
            baseScale = baseScale,
        )
    }

    /**
     * Converts a finger drag delta (in preview pixels) into updated normalized pan offsets.
     */
    fun applyPanDelta(
        currentNormPanX: Float,
        currentNormPanY: Float,
        dragDeltaX: Float,
        dragDeltaY: Float,
        transform: PreviewTransform,
    ): Pair<Float, Float> {
        val nextX = if (transform.maxOverflowX > 0.5f) {
            (currentNormPanX - dragDeltaX / (transform.maxOverflowX / 2f)).coerceIn(-1f, 1f)
        } else {
            0f
        }
        val nextY = if (transform.maxOverflowY > 0.5f) {
            (currentNormPanY - dragDeltaY / (transform.maxOverflowY / 2f)).coerceIn(-1f, 1f)
        } else {
            0f
        }
        return nextX to nextY
    }

    /**
     * Computes the exact integer pixel crop rectangle inside the source bitmap matching the
     * preview viewport for [spec].
     */
    fun computeSourceCropRect(
        srcWidth: Int,
        srcHeight: Int,
        spec: WallpaperCropSpec,
    ): SourceCropRect {
        val safe = spec.clamped()
        if (safe.isUncroppedOriginal) {
            return SourceCropRect(
                left = 0,
                top = 0,
                width = srcWidth.coerceAtLeast(1),
                height = srcHeight.coerceAtLeast(1),
            )
        }
        val sW = srcWidth.coerceAtLeast(1).toFloat()
        val sH = srcHeight.coerceAtLeast(1).toFloat()
        val vW = safe.targetWidthPx.toFloat()
        val vH = safe.targetHeightPx.toFloat()

        val baseScale = max(vW / sW, vH / sH)
        val totalScale = baseScale * safe.zoom

        val exactCropW = (vW / totalScale).coerceIn(1f, sW)
        val exactCropH = (vH / totalScale).coerceIn(1f, sH)

        val maxLeft = (sW - exactCropW).coerceAtLeast(0f)
        val maxTop = (sH - exactCropH).coerceAtLeast(0f)

        val exactLeft = ((1f + safe.normPanX) / 2f * maxLeft).coerceIn(0f, maxLeft)
        val exactTop = ((1f + safe.normPanY) / 2f * maxTop).coerceIn(0f, maxTop)

        val intW = exactCropW.roundToInt().coerceIn(1, srcWidth.coerceAtLeast(1))
        val intH = exactCropH.roundToInt().coerceIn(1, srcHeight.coerceAtLeast(1))
        val intLeft = exactLeft.roundToInt().coerceIn(0, (srcWidth - intW).coerceAtLeast(0))
        val intTop = exactTop.roundToInt().coerceIn(0, (srcHeight - intH).coerceAtLeast(0))

        return SourceCropRect(left = intLeft, top = intTop, width = intW, height = intH)
    }

    /**
     * Computes original-aspect output dimensions preserving native resolution without upscaling,
     * downscaling only if the longest edge exceeds [maxDimension].
     */
    fun computeOriginalOutputDimensions(
        srcWidth: Int,
        srcHeight: Int,
        maxDimension: Int = MAX_HIGH_RES_CAP,
    ): Pair<Int, Int> {
        val w = srcWidth.coerceAtLeast(1)
        val h = srcHeight.coerceAtLeast(1)
        val cap = maxDimension.coerceAtLeast(1)
        val longest = max(w, h)
        if (longest <= cap) return w to h
        val scale = cap.toFloat() / longest.toFloat()
        return (w * scale).roundToInt().coerceAtLeast(1) to (h * scale).roundToInt().coerceAtLeast(1)
    }

    /**
     * Computes safe output bitmap dimensions preserving the exact viewport aspect ratio while
     * bounding memory usage to [maxDimension] on the longest edge.
     */
    fun computeOutputDimensions(
        targetWidthPx: Int,
        targetHeightPx: Int,
        maxDimension: Int = computeSafeMaxDimension(targetWidthPx, targetHeightPx),
    ): Pair<Int, Int> {
        val w = targetWidthPx.coerceAtLeast(1)
        val h = targetHeightPx.coerceAtLeast(1)
        val longest = max(w, h)
        if (longest <= maxDimension) return w to h
        val scale = maxDimension.toFloat() / longest.toFloat()
        return (w * scale).roundToInt().coerceAtLeast(1) to (h * scale).roundToInt().coerceAtLeast(1)
    }

    /**
     * Returns true when cropping this source bitmap to the target viewport would upscale by more
     * than 1.5x (useful for warning users about soft/low-resolution sources).
     */
    fun isUpscaledWarning(srcWidth: Int, srcHeight: Int, spec: WallpaperCropSpec): Boolean {
        if (srcWidth <= 0 || srcHeight <= 0 || spec.isUncroppedOriginal) return false
        val rect = computeSourceCropRect(srcWidth, srcHeight, spec)
        val (outW, outH) = computeOutputDimensions(spec.targetWidthPx, spec.targetHeightPx)
        val scaleX = outW.toFloat() / rect.width.coerceAtLeast(1).toFloat()
        val scaleY = outH.toFloat() / rect.height.coerceAtLeast(1).toFloat()
        return max(scaleX, scaleY) > 1.5f
    }

    /**
     * Computes EXIF-normalized dimensions given raw decoded pixel size and EXIF orientation tag.
     */
    fun applyExifDimensions(rawWidth: Int, rawHeight: Int, orientation: Int): Pair<Int, Int> {
        // ExifInterface constants: ROTATE_90=6, ROTATE_270=8, TRANSPOSE=5, TRANSVERSE=7
        return if (orientation == 5 || orientation == 6 || orientation == 7 || orientation == 8) {
            rawHeight to rawWidth
        } else {
            rawWidth to rawHeight
        }
    }

    /**
     * Returns portrait-safe screen dimension ratio check (true if source aspect matches target
     * within [tolerance]).
     */
    fun aspectRatioMatch(srcWidth: Int, srcHeight: Int, targetWidth: Int, targetHeight: Int, tolerance: Float = 0.08f): Boolean {
        if (srcWidth <= 0 || srcHeight <= 0 || targetWidth <= 0 || targetHeight <= 0) return false
        val srcRatio = srcWidth.toFloat() / srcHeight.toFloat()
        val dstRatio = targetWidth.toFloat() / targetHeight.toFloat()
        return kotlin.math.abs(srcRatio - dstRatio) / min(srcRatio, dstRatio).coerceAtLeast(0.01f) <= tolerance
    }
}
