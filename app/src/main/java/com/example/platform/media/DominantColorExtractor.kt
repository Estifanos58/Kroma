package com.example.platform.media

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.runtime.Immutable
import com.example.domain.policy.DominantColorHelper
import com.example.platform.wallpaper.WallpaperApplyManager
import java.io.File

/**
 * Material You tonal palette derived purely on-device from a wallpaper bitmap.
 */
@Immutable
data class WallpaperPalette(
    val seedArgb: Int,
    val primaryArgb: Int,
    val secondaryArgb: Int,
    val tertiaryArgb: Int,
    val containerArgb: Int,
    val onContainerArgb: Int,
    val isDark: Boolean,
) {
    val seedHex: String get() = DominantColorHelper.rgbToHex(Color.red(seedArgb), Color.green(seedArgb), Color.blue(seedArgb))
    val primaryHex: String get() = DominantColorHelper.rgbToHex(Color.red(primaryArgb), Color.green(primaryArgb), Color.blue(primaryArgb))
    val secondaryHex: String get() = DominantColorHelper.rgbToHex(Color.red(secondaryArgb), Color.green(secondaryArgb), Color.blue(secondaryArgb))
    val tertiaryHex: String get() = DominantColorHelper.rgbToHex(Color.red(tertiaryArgb), Color.green(tertiaryArgb), Color.blue(tertiaryArgb))
}

/**
 * Extracts a representative dominant hex color and Material You tonal preview palette
 * from a local image file using bounded downsampling and saturation-weighted averaging.
 */
object DominantColorExtractor {

    fun extractFromFile(file: File): String? {
        if (!file.exists()) return null
        val bmp = runCatching {
            WallpaperApplyManager.decodeBoundedBitmapWithExif(file, maxDimension = 64)
        }.getOrNull() ?: return null
        return try {
            extractFromBitmap(bmp)
        } finally {
            bmp.recycle()
        }
    }

    fun extractPaletteFromFile(file: File): WallpaperPalette? {
        if (!file.exists()) return null
        val bmp = runCatching {
            WallpaperApplyManager.decodeBoundedBitmapWithExif(file, maxDimension = 64)
        }.getOrNull() ?: return null
        return try {
            extractPalette(bmp)
        } finally {
            bmp.recycle()
        }
    }

    fun extractFromBitmap(bitmap: Bitmap): String? {
        val stats = sampleBitmapStats(bitmap) ?: return null
        if (stats.darkRatio >= 0.65) {
            return "#08090C"
        }
        return DominantColorHelper.rgbToHex(stats.avgR, stats.avgG, stats.avgB)
    }

    /**
     * Generates a tonal Material You-inspired palette (primary, secondary, tertiary, container)
     * from the sampled bitmap colors without requiring extra runtime libraries.
     */
    fun extractPalette(bitmap: Bitmap): WallpaperPalette? {
        val stats = sampleBitmapStats(bitmap) ?: return null
        val seedArgb = Color.rgb(stats.accentR, stats.accentG, stats.accentB)
        val hsv = FloatArray(3)
        Color.colorToHSV(seedArgb, hsv)

        val baseHue = hsv[0]
        val baseSat = hsv[1].coerceIn(0.28f, 0.72f)
        val isDark = stats.darkRatio >= 0.45

        val primaryArgb = Color.HSVToColor(floatArrayOf(baseHue, (baseSat * 0.90f).coerceIn(0.24f, 0.68f), 0.92f))
        val secondaryArgb = Color.HSVToColor(floatArrayOf((baseHue + 34f) % 360f, (baseSat * 0.55f).coerceIn(0.18f, 0.52f), 0.84f))
        val tertiaryArgb = Color.HSVToColor(floatArrayOf((baseHue + 150f) % 360f, (baseSat * 0.62f).coerceIn(0.22f, 0.58f), 0.88f))
        val containerArgb = if (isDark) {
            Color.HSVToColor(floatArrayOf(baseHue, (baseSat * 0.55f).coerceIn(0.18f, 0.45f), 0.22f))
        } else {
            Color.HSVToColor(floatArrayOf(baseHue, (baseSat * 0.30f).coerceIn(0.12f, 0.32f), 0.90f))
        }
        val onContainerArgb = if (isDark) {
            Color.HSVToColor(floatArrayOf(baseHue, 0.14f, 0.96f))
        } else {
            Color.HSVToColor(floatArrayOf(baseHue, 0.65f, 0.18f))
        }

        return WallpaperPalette(
            seedArgb = seedArgb,
            primaryArgb = primaryArgb,
            secondaryArgb = secondaryArgb,
            tertiaryArgb = tertiaryArgb,
            containerArgb = containerArgb,
            onContainerArgb = onContainerArgb,
            isDark = isDark,
        )
    }

    private data class SampleStats(
        val avgR: Int,
        val avgG: Int,
        val avgB: Int,
        val accentR: Int,
        val accentG: Int,
        val accentB: Int,
        val darkRatio: Double,
    )

    private fun sampleBitmapStats(bitmap: Bitmap): SampleStats? {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return null

        val stepX = (w / 24).coerceAtLeast(1)
        val stepY = (h / 24).coerceAtLeast(1)

        var totalWeight = 0.0
        var sumR = 0.0
        var sumG = 0.0
        var sumB = 0.0
        var accentWeight = 0.0
        var accR = 0.0
        var accG = 0.0
        var accB = 0.0
        var darkCount = 0
        var totalSamples = 0

        for (y in 0 until h step stepY) {
            for (x in 0 until w step stepX) {
                val pixel = bitmap.getPixel(x, y)
                if (Color.alpha(pixel) < 128) continue
                totalSamples++
                val r = Color.red(pixel)
                val g = Color.green(pixel)
                val b = Color.blue(pixel)
                val maxC = maxOf(r, g, b)
                val minC = minOf(r, g, b)
                if (maxC <= 38) darkCount++
                val sat = if (maxC == 0) 0.0 else (maxC - minC).toDouble() / maxC.toDouble()
                val weight = 0.25 + sat * 1.75
                sumR += r * weight
                sumG += g * weight
                sumB += b * weight
                totalWeight += weight

                // Stronger accent preference so AMOLED artwork still derives a vivid Material You seed
                if (maxC > 42) {
                    val aWeight = 0.3 + sat * 3.0
                    accR += r * aWeight
                    accG += g * aWeight
                    accB += b * aWeight
                    accentWeight += aWeight
                }
            }
        }
        if (totalSamples == 0 || totalWeight <= 0.0) return null
        val avgR = (sumR / totalWeight).toInt().coerceIn(0, 255)
        val avgG = (sumG / totalWeight).toInt().coerceIn(0, 255)
        val avgB = (sumB / totalWeight).toInt().coerceIn(0, 255)
        val accentR = if (accentWeight > 0.0) (accR / accentWeight).toInt().coerceIn(0, 255) else 125
        val accentG = if (accentWeight > 0.0) (accG / accentWeight).toInt().coerceIn(0, 255) else 249
        val accentB = if (accentWeight > 0.0) (accB / accentWeight).toInt().coerceIn(0, 255) else 198
        return SampleStats(
            avgR = avgR,
            avgG = avgG,
            avgB = avgB,
            accentR = accentR,
            accentG = accentG,
            accentB = accentB,
            darkRatio = darkCount.toDouble() / totalSamples.toDouble(),
        )
    }
}
