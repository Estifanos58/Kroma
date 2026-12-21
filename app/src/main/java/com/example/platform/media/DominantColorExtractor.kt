package com.example.platform.media

import android.graphics.Bitmap
import android.graphics.Color
import com.example.domain.policy.DominantColorHelper
import com.example.platform.wallpaper.WallpaperApplyManager
import java.io.File

/**
 * Extracts a representative dominant hex color from a local image file using bounded downsampling
 * and saturation-weighted averaging to preserve vivid accents on dark/AMOLED artwork.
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

    fun extractFromBitmap(bitmap: Bitmap): String? {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return null

        val stepX = (w / 24).coerceAtLeast(1)
        val stepY = (h / 24).coerceAtLeast(1)

        var totalWeight = 0.0
        var sumR = 0.0
        var sumG = 0.0
        var sumB = 0.0
        var darkCount = 0
        var totalSamples = 0

        for (y in 0 until h step stepY) {
            for (x in 0 until w step stepX) {
                val pixel = bitmap.getPixel(x, y)
                val alpha = Color.alpha(pixel)
                if (alpha < 128) continue
                totalSamples++
                val r = Color.red(pixel)
                val g = Color.green(pixel)
                val b = Color.blue(pixel)
                val maxC = maxOf(r, g, b)
                val minC = minOf(r, g, b)
                if (maxC <= 38) darkCount++
                val sat = if (maxC == 0) 0.0 else (maxC - minC).toDouble() / maxC.toDouble()
                // Slightly emphasize saturated mid-tones when image isn't predominantly black
                val weight = 0.25 + sat * 1.75
                sumR += r * weight
                sumG += g * weight
                sumB += b * weight
                totalWeight += weight
            }
        }
        if (totalSamples == 0 || totalWeight <= 0.0) return null
        // Preserve true black/AMOLED classification when >=65% of sampled pixels are near-black
        if (darkCount.toDouble() / totalSamples.toDouble() >= 0.65) {
            return "#08090C"
        }
        val avgR = (sumR / totalWeight).toInt()
        val avgG = (sumG / totalWeight).toInt()
        val avgB = (sumB / totalWeight).toInt()
        return DominantColorHelper.rgbToHex(avgR, avgG, avgB)
    }
}
