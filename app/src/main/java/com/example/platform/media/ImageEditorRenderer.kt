package com.example.platform.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.example.core.database.LocalMediaEntity
import com.example.domain.model.AvailabilityState
import com.example.domain.model.EditorFilterPreset
import com.example.domain.model.EditorParams
import com.example.domain.model.MediaType
import com.example.platform.wallpaper.WallpaperApplyManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Pure native Android Canvas / ColorMatrix non-destructive wallpaper editor renderer.
 * Zero paid or heavy third-party image-editing dependencies.
 */
object ImageEditorRenderer {

    fun buildColorMatrix(params: EditorParams): ColorMatrix {
        val result = ColorMatrix()

        // Preset base
        when (params.filterPreset) {
            EditorFilterPreset.AMOLED_CRISP -> {
                result.postConcat(contrastMatrix(1.22f))
                result.postConcat(brightnessMatrix(-18f))
            }
            EditorFilterPreset.NOIR -> {
                val gray = ColorMatrix().apply { setSaturation(0f) }
                result.postConcat(gray)
                result.postConcat(contrastMatrix(1.3f))
            }
            EditorFilterPreset.STUDIO_COOL -> {
                result.postConcat(ColorMatrix(floatArrayOf(
                    0.92f, 0f, 0f, 0f, 0f,
                    0f, 1.0f, 0f, 0f, 0f,
                    0f, 0f, 1.14f, 0f, 8f,
                    0f, 0f, 0f, 1f, 0f,
                )))
            }
            EditorFilterPreset.GOLDEN_HOUR -> {
                result.postConcat(ColorMatrix(floatArrayOf(
                    1.12f, 0f, 0f, 0f, 12f,
                    0f, 1.02f, 0f, 0f, 4f,
                    0f, 0f, 0.86f, 0f, -8f,
                    0f, 0f, 0f, 1f, 0f,
                )))
            }
            EditorFilterPreset.MATTE -> {
                result.postConcat(contrastMatrix(0.86f))
                result.postConcat(brightnessMatrix(14f))
            }
            EditorFilterPreset.CYBER -> {
                result.postConcat(ColorMatrix().apply { setSaturation(1.38f) })
                result.postConcat(ColorMatrix(floatArrayOf(
                    0.95f, 0f, 0.1f, 0f, 0f,
                    0f, 1.08f, 0.05f, 0f, 0f,
                    0.08f, 0f, 1.16f, 0f, 10f,
                    0f, 0f, 0f, 1f, 0f,
                )))
            }
            EditorFilterPreset.NONE -> Unit
        }

        // Saturation
        if (params.saturation != 1f) {
            result.postConcat(ColorMatrix().apply { setSaturation(params.saturation.coerceIn(0f, 2f)) })
        }
        // Contrast
        if (params.contrast != 1f) {
            result.postConcat(contrastMatrix(params.contrast.coerceIn(0.4f, 2f)))
        }
        // Brightness
        if (params.brightness != 0f) {
            result.postConcat(brightnessMatrix(params.brightness * 120f))
        }
        // Warmth
        if (params.warmth != 0f) {
            val w = params.warmth * 26f
            result.postConcat(ColorMatrix(floatArrayOf(
                1f, 0f, 0f, 0f, w,
                0f, 1f, 0f, 0f, w * 0.25f,
                0f, 0f, 1f, 0f, -w,
                0f, 0f, 0f, 1f, 0f,
            )))
        }
        return result
    }

    private fun contrastMatrix(contrast: Float): ColorMatrix {
        val translate = (-0.5f * contrast + 0.5f) * 255f
        return ColorMatrix(floatArrayOf(
            contrast, 0f, 0f, 0f, translate,
            0f, contrast, 0f, 0f, translate,
            0f, 0f, contrast, 0f, translate,
            0f, 0f, 0f, 1f, 0f,
        ))
    }

    private fun brightnessMatrix(delta: Float): ColorMatrix {
        return ColorMatrix(floatArrayOf(
            1f, 0f, 0f, 0f, delta,
            0f, 1f, 0f, 0f, delta,
            0f, 0f, 1f, 0f, delta,
            0f, 0f, 0f, 1f, 0f,
        ))
    }

    fun render(source: Bitmap, params: EditorParams, maxOutputDim: Int = 2048): Bitmap {
        val matrix = Matrix()
        val scaleX = if (params.flipHorizontal) -1f else 1f
        val scaleY = if (params.flipVertical) -1f else 1f
        matrix.postScale(scaleX, scaleY)
        matrix.postRotate(params.rotationDegrees)

        val transformed = Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)

        val zoom = params.cropZoom.coerceIn(1f, 4f)
        val cropW = (transformed.width / zoom).roundToInt().coerceAtLeast(1)
        val cropH = (transformed.height / zoom).roundToInt().coerceAtLeast(1)
        val maxOffX = (transformed.width - cropW).coerceAtLeast(0)
        val maxOffY = (transformed.height - cropH).coerceAtLeast(0)
        val left = (maxOffX / 2f + params.panX * maxOffX / 2f).roundToInt().coerceIn(0, maxOffX)
        val top = (maxOffY / 2f + params.panY * maxOffY / 2f).roundToInt().coerceIn(0, maxOffY)
        val cropped = Bitmap.createBitmap(transformed, left, top, cropW, cropH)
        if (transformed !== source && transformed !== cropped) transformed.recycle()

        val longest = max(cropped.width, cropped.height)
        val targetScale = if (longest > maxOutputDim) maxOutputDim.toFloat() / longest.toFloat() else 1f
        val outW = (cropped.width * targetScale).roundToInt().coerceAtLeast(1)
        val outH = (cropped.height * targetScale).roundToInt().coerceAtLeast(1)

        val output = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(buildColorMatrix(params))
        }

        val workingBitmap = if (params.blurRadius > 0.5f) {
            fastDownsampleBlur(cropped, params.blurRadius)
        } else {
            cropped
        }

        canvas.drawBitmap(
            workingBitmap,
            android.graphics.Rect(0, 0, workingBitmap.width, workingBitmap.height),
            android.graphics.Rect(0, 0, outW, outH),
            paint,
        )

        if (workingBitmap !== cropped) workingBitmap.recycle()
        if (cropped !== source) cropped.recycle()

        // Color overlay
        if (params.overlayColorHex != null && params.overlayAlpha > 0.01f) {
            val baseColor = params.overlayColorHex.toInt()
            val alphaInt = (params.overlayAlpha.coerceIn(0f, 0.85f) * 255).roundToInt()
            val overlayPaint = Paint().apply {
                color = Color.argb(alphaInt, Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor))
            }
            canvas.drawRect(0f, 0f, outW.toFloat(), outH.toFloat(), overlayPaint)
        }

        // Gradient overlay for AMOLED top/bottom legibility
        if (params.gradientOverlay) {
            val gradPaint = Paint().apply {
                shader = LinearGradient(
                    0f, 0f, 0f, outH.toFloat(),
                    intArrayOf(Color.argb(150, 0, 0, 0), Color.TRANSPARENT, Color.argb(190, 0, 0, 0)),
                    floatArrayOf(0f, 0.45f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRect(0f, 0f, outW.toFloat(), outH.toFloat(), gradPaint)
        }

        // Text overlay
        if (params.overlayText.isNotBlank()) {
            val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = params.textColorHex.toInt()
                textSize = params.textSizeSp * (outW / 360f)
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                setShadowLayer(8f, 0f, 3f, Color.argb(180, 0, 0, 0))
            }
            val align = when (params.textAlignment) {
                0 -> Layout.Alignment.ALIGN_NORMAL
                2 -> Layout.Alignment.ALIGN_OPPOSITE
                else -> Layout.Alignment.ALIGN_CENTER
            }
            val maxTextWidth = (outW * 0.86f).roundToInt().coerceAtLeast(10)
            val layout = StaticLayout.Builder
                .obtain(params.overlayText, 0, params.overlayText.length, textPaint, maxTextWidth)
                .setAlignment(align)
                .build()
            val y = ((outH - layout.height) * params.textVerticalBias.coerceIn(0.05f, 0.92f))
            val x = (outW - maxTextWidth) / 2f
            canvas.save()
            canvas.translate(x, y)
            layout.draw(canvas)
            canvas.restore()
        }
        return output
    }

    /**
     * Produces a softly blurred and dimmed Home screen companion bitmap paired with a crisp Lock screen image.
     */
    fun renderPairedHomeBitmap(
        source: Bitmap,
        dimAmount: Float = 0.32f,
        blurRadius: Float = 8f,
    ): Bitmap {
        val safeBlur = blurRadius.coerceIn(0f, 18f)
        val safeDim = dimAmount.coerceIn(0f, 0.75f)
        val blurred = if (safeBlur > 0.5f) {
            fastDownsampleBlur(source, safeBlur)
        } else {
            source.copy(Bitmap.Config.ARGB_8888, true)
        }
        if (safeDim <= 0.005f) return blurred
        val mutable = if (blurred.isMutable) blurred else blurred.copy(Bitmap.Config.ARGB_8888, true).also {
            if (blurred !== source) blurred.recycle()
        }
        val canvas = Canvas(mutable)
        val dimPaint = Paint().apply {
            color = Color.argb((safeDim * 255f).roundToInt().coerceIn(0, 220), 0, 0, 0)
        }
        canvas.drawRect(0f, 0f, mutable.width.toFloat(), mutable.height.toFloat(), dimPaint)
        return mutable
    }

    /**
     * Fast, zero-dependency blur using multi-step bilinear downsampling & upscaling.
     */
    private fun fastDownsampleBlur(src: Bitmap, radius: Float): Bitmap {
        val factor = (1f + radius * 1.15f).coerceIn(2f, 24f)
        val smallW = (src.width / factor).roundToInt().coerceAtLeast(8)
        val smallH = (src.height / factor).roundToInt().coerceAtLeast(8)
        val small = Bitmap.createScaledBitmap(src, smallW, smallH, true)
        val blurred = Bitmap.createScaledBitmap(small, src.width, src.height, true)
        small.recycle()
        return blurred
    }


    suspend fun exportToNewLocalFile(
        context: Context,
        sourceFile: File,
        params: EditorParams,
        title: String,
        originalAttribution: String,
        originalSourcePage: String,
        applyManager: WallpaperApplyManager,
    ): Result<LocalMediaEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val (screenW, screenH) = applyManager.getRealScreenSizePx()
            val windowBound = (max(screenW, screenH) * 1.5f).roundToInt().coerceIn(2048, 3072)
            val src = WallpaperApplyManager.decodeBoundedBitmapWithExifResult(sourceFile, maxDimension = windowBound)
                .getOrThrow()
            val rendered = render(src, params, maxOutputDim = windowBound)
            src.recycle()

            val dir = File(context.filesDir, "exports").apply { mkdirs() }
            val id = "editor:${UUID.randomUUID()}"
            val outFile = File(dir, "${id.replace(':', '_')}.jpg")
            FileOutputStream(outFile).use { out ->
                rendered.compress(Bitmap.CompressFormat.JPEG, 92, out)
            }
            val w = rendered.width
            val h = rendered.height
            rendered.recycle()

            // Strip any GPS metadata on derivative output
            applyManager.stripGpsExif(outFile)

            val now = System.currentTimeMillis()
            LocalMediaEntity(
                id = id,
                sourceUri = outFile.toURI().toString(),
                managedFilePath = outFile.absolutePath,
                mediaType = MediaType.IMAGE.name,
                title = "$title (Edited)",
                mimeType = "image/jpeg",
                width = w,
                height = h,
                durationMs = 0L,
                sizeBytes = outFile.length(),
                importedAt = now,
                lastModifiedAt = now,
                isManagedCopy = true,
                isFavorite = false,
                origin = "editor",
                attributionText = originalAttribution.ifBlank { "Created with Kroma Editor" },
                sourcePageUri = originalSourcePage,
                availabilityState = AvailabilityState.AVAILABLE.name,
            )
        }
    }
}
