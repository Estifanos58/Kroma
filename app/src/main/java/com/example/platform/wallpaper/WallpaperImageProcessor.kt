package com.example.platform.wallpaper

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import com.example.domain.policy.WallpaperCropMath
import com.example.domain.policy.WallpaperCropSpec
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max

/**
 * Pure bitmap decoding, EXIF orientation normalization, exact/original framing,
 * soft box blur, and strip-buffered dimming LUT processing for wallpapers.
 */
object WallpaperImageProcessor {

    fun renderExactCropBitmap(
        decoded: Bitmap,
        spec: WallpaperCropSpec,
        maxDimension: Int = WallpaperCropMath.computeSafeMaxDimension(spec.targetWidthPx, spec.targetHeightPx),
    ): Result<Bitmap> {
        val safeSpec = spec.clamped()
        if (decoded.isRecycled || decoded.width <= 0 || decoded.height <= 0) {
            return Result.failure(IllegalArgumentException("Source bitmap is invalid or empty."))
        }

        val fitted: Bitmap = if (safeSpec.isUncroppedOriginal) {
            val (outW, outH) = WallpaperCropMath.computeOutputDimensions(
                targetWidthPx = safeSpec.targetWidthPx,
                targetHeightPx = safeSpec.targetHeightPx,
                maxDimension = maxDimension,
            )
            try {
                renderOriginalOnCanvas(
                    decoded = decoded,
                    canvasWidth = outW,
                    canvasHeight = outH,
                    borderMode = safeSpec.borderMode,
                    borderColorHex = safeSpec.borderColorHex,
                )
            } catch (e: Throwable) {
                return Result.failure(IllegalStateException("Original canvas rendering failed: ${e.message}", e))
            }
        } else {
            val cropRect = WallpaperCropMath.computeSourceCropRect(
                srcWidth = decoded.width,
                srcHeight = decoded.height,
                spec = safeSpec,
            )
            val cropped = try {
                Bitmap.createBitmap(decoded, cropRect.left, cropRect.top, cropRect.width, cropRect.height)
            } catch (e: Throwable) {
                return Result.failure(IllegalStateException("Crop failed: ${e.message}", e))
            }
            val (outW, outH) = WallpaperCropMath.computeOutputDimensions(
                targetWidthPx = safeSpec.targetWidthPx,
                targetHeightPx = safeSpec.targetHeightPx,
                maxDimension = maxDimension,
            )
            if (cropped.width != outW || cropped.height != outH) {
                try {
                    val scaled = Bitmap.createScaledBitmap(cropped, outW, outH, true)
                    if (scaled !== cropped && cropped !== decoded) cropped.recycle()
                    scaled
                } catch (e: Throwable) {
                    if (cropped !== decoded) cropped.recycle()
                    return Result.failure(IllegalStateException("Scaling failed: ${e.message}", e))
                }
            } else {
                cropped
            }
        }

        if (!safeSpec.hasReadabilityEffects) {
            return Result.success(fitted)
        }
        return try {
            val styled = applyReadabilityEffects(
                source = fitted,
                dimAmount = safeSpec.dimAmount,
                blurAmount = safeSpec.blurAmount,
            )
            if (styled !== fitted && fitted !== decoded) fitted.recycle()
            Result.success(styled)
        } catch (e: Throwable) {
            if (fitted !== decoded) fitted.recycle()
            Result.failure(IllegalStateException("Readability effect rendering failed: ${e.message}", e))
        }
    }

    private fun renderOriginalOnCanvas(
        decoded: Bitmap,
        canvasWidth: Int,
        canvasHeight: Int,
        borderMode: com.example.domain.policy.OriginalBorderMode,
        borderColorHex: Long,
    ): Bitmap {
        val out = Bitmap.createBitmap(canvasWidth, canvasHeight, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(out)
        val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG or android.graphics.Paint.ANTI_ALIAS_FLAG)

        when (borderMode) {
            com.example.domain.policy.OriginalBorderMode.BLACK -> {
                out.eraseColor(android.graphics.Color.BLACK)
            }
            com.example.domain.policy.OriginalBorderMode.COLOR -> {
                out.eraseColor((borderColorHex or 0xFF000000L).toInt())
            }
            com.example.domain.policy.OriginalBorderMode.BLUR -> {
                // Build a compact cover-cropped background and blur it before scaling onto canvas
                // so RAM stays low and the border blur looks smooth across any phone size.
                val bgLongest = 256f
                val bgScale = bgLongest / max(canvasWidth, canvasHeight).coerceAtLeast(1).toFloat()
                val bgW = (canvasWidth * bgScale).toInt().coerceAtLeast(16)
                val bgH = (canvasHeight * bgScale).toInt().coerceAtLeast(16)
                val coverCrop = WallpaperCropMath.computeSourceCropRect(
                    srcWidth = decoded.width,
                    srcHeight = decoded.height,
                    spec = WallpaperCropSpec(
                        zoom = 1f,
                        targetWidthPx = canvasWidth,
                        targetHeightPx = canvasHeight,
                        preserveOriginal = false,
                    ),
                )
                val bgBase = Bitmap.createBitmap(bgW, bgH, Bitmap.Config.ARGB_8888)
                val bgCanvas = android.graphics.Canvas(bgBase)
                bgCanvas.drawBitmap(
                    decoded,
                    android.graphics.Rect(
                        coverCrop.left,
                        coverCrop.top,
                        coverCrop.left + coverCrop.width,
                        coverCrop.top + coverCrop.height,
                    ),
                    android.graphics.RectF(0f, 0f, bgW.toFloat(), bgH.toFloat()),
                    paint,
                )
                val blurredBg = try {
                    applySoftBlur(bgBase, blurAmount = 0.85f)
                } catch (e: Throwable) {
                    bgBase.recycle()
                    throw e
                }
                if (blurredBg !== bgBase) bgBase.recycle()
                try {
                    canvas.drawBitmap(
                        blurredBg,
                        null,
                        android.graphics.RectF(0f, 0f, canvasWidth.toFloat(), canvasHeight.toFloat()),
                        paint,
                    )
                } finally {
                    blurredBg.recycle()
                }
                val scrimAlpha = (WallpaperCropMath.ORIGINAL_BLUR_SCRIM_ALPHA * 255f).toInt().coerceIn(0, 255)
                canvas.drawColor(android.graphics.Color.argb(scrimAlpha, 0, 0, 0))
            }
        }

        val placement = WallpaperCropMath.computeFitPlacement(
            srcWidth = decoded.width.toFloat(),
            srcHeight = decoded.height.toFloat(),
            canvasWidth = canvasWidth.toFloat(),
            canvasHeight = canvasHeight.toFloat(),
        )
        canvas.drawBitmap(
            decoded,
            null,
            android.graphics.RectF(
                placement.left,
                placement.top,
                placement.left + placement.width,
                placement.top + placement.height,
            ),
            paint,
        )
        return out
    }

    fun applyReadabilityEffects(
        source: Bitmap,
        dimAmount: Float,
        blurAmount: Float,
    ): Bitmap {
        val safeDim = dimAmount.coerceIn(0f, WallpaperCropMath.MAX_DIM_AMOUNT)
        val safeBlur = blurAmount.coerceIn(0f, 1f)
        if (safeDim <= 0.005f && safeBlur <= 0.005f) return source

        val blurred = if (safeBlur > 0.005f) {
            applySoftBlur(source, safeBlur)
        } else {
            source.copy(Bitmap.Config.ARGB_8888, true)
        }

        if (safeDim > 0.005f) {
            val target = if (blurred.isMutable) blurred else blurred.copy(Bitmap.Config.ARGB_8888, true).also {
                if (blurred !== source) blurred.recycle()
            }
            val w = target.width
            val h = target.height
            val keepFactor = (1f - safeDim).coerceIn(0f, 1f)
            val lut = IntArray(256) { (it * keepFactor).toInt().coerceIn(0, 255) }
            val stripHeight = (65_536 / w.coerceAtLeast(1)).coerceIn(1, h.coerceAtLeast(1))
            val buffer = IntArray(w * stripHeight)
            var y = 0
            while (y < h) {
                val rows = (h - y).coerceAtMost(stripHeight)
                val count = w * rows
                target.getPixels(buffer, 0, w, 0, y, w, rows)
                for (i in 0 until count) {
                    val c = buffer[i]
                    val a = c and -0x1000000
                    val r = lut[(c ushr 16) and 0xFF]
                    val g = lut[(c ushr 8) and 0xFF]
                    val b = lut[c and 0xFF]
                    buffer[i] = a or (r shl 16) or (g shl 8) or b
                }
                target.setPixels(buffer, 0, w, 0, y, w, rows)
                y += rows
            }
            return target
        }
        return blurred
    }

    fun applySoftBlur(source: Bitmap, blurAmount: Float): Bitmap {
        val clamped = blurAmount.coerceIn(0f, 1f)
        if (clamped <= 0.005f) return source

        val srcW = source.width.coerceAtLeast(1)
        val srcH = source.height.coerceAtLeast(1)
        val longest = max(srcW, srcH)
        val targetWorkLongest = (longest * (0.42f - clamped * 0.24f)).toInt().coerceIn(96, 512)
        val workScale = (targetWorkLongest.toFloat() / longest.toFloat()).coerceAtMost(1f)
        val w = (srcW * workScale).toInt().coerceAtLeast(2)
        val h = (srcH * workScale).toInt().coerceAtLeast(2)

        val small = if (w != srcW || h != srcH) {
            Bitmap.createScaledBitmap(source, w, h, true)
        } else {
            source.copy(Bitmap.Config.ARGB_8888, true)
        }

        val radius = WallpaperCropMath.computeBitmapBlurRadius(w, h, clamped).coerceIn(1, 18)
        val pixels = IntArray(w * h)
        val scratch = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)

        repeat(3) {
            boxBlurHorizontal(pixels, scratch, w, h, radius)
            boxBlurVertical(scratch, pixels, w, h, radius)
        }

        val mutableSmall = if (small.isMutable) small else small.copy(Bitmap.Config.ARGB_8888, true).also { small.recycle() }
        mutableSmall.setPixels(pixels, 0, w, 0, 0, w, h)

        return if (mutableSmall.width != srcW || mutableSmall.height != srcH) {
            val restored = Bitmap.createScaledBitmap(mutableSmall, srcW, srcH, true)
            mutableSmall.recycle()
            restored
        } else {
            mutableSmall
        }
    }

    private fun boxBlurHorizontal(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int) {
        val window = radius * 2 + 1
        for (y in 0 until h) {
            val rowStart = y * w
            var sumR = 0
            var sumG = 0
            var sumB = 0
            for (i in -radius..radius) {
                val c = src[rowStart + i.coerceIn(0, w - 1)]
                sumR += (c ushr 16) and 0xFF
                sumG += (c ushr 8) and 0xFF
                sumB += c and 0xFF
            }
            for (x in 0 until w) {
                dst[rowStart + x] = (0xFF shl 24) or ((sumR / window) shl 16) or ((sumG / window) shl 8) or (sumB / window)
                val outPx = src[rowStart + (x - radius).coerceIn(0, w - 1)]
                val inPx = src[rowStart + (x + radius + 1).coerceIn(0, w - 1)]
                sumR += ((inPx ushr 16) and 0xFF) - ((outPx ushr 16) and 0xFF)
                sumG += ((inPx ushr 8) and 0xFF) - ((outPx ushr 8) and 0xFF)
                sumB += (inPx and 0xFF) - (outPx and 0xFF)
            }
        }
    }

    private fun boxBlurVertical(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int) {
        val window = radius * 2 + 1
        for (x in 0 until w) {
            var sumR = 0
            var sumG = 0
            var sumB = 0
            for (i in -radius..radius) {
                val c = src[i.coerceIn(0, h - 1) * w + x]
                sumR += (c ushr 16) and 0xFF
                sumG += (c ushr 8) and 0xFF
                sumB += c and 0xFF
            }
            for (y in 0 until h) {
                dst[y * w + x] = (0xFF shl 24) or ((sumR / window) shl 16) or ((sumG / window) shl 8) or (sumB / window)
                val outPx = src[(y - radius).coerceIn(0, h - 1) * w + x]
                val inPx = src[(y + radius + 1).coerceIn(0, h - 1) * w + x]
                sumR += ((inPx ushr 16) and 0xFF) - ((outPx ushr 16) and 0xFF)
                sumG += ((inPx ushr 8) and 0xFF) - ((outPx ushr 8) and 0xFF)
                sumB += (inPx and 0xFF) - (outPx and 0xFF)
            }
        }
    }

    fun originalSiblingFileFor(managedFile: File): File {
        val parent = managedFile.parentFile
        val ext = managedFile.extension.takeIf { it.isNotBlank() }?.let { ".$it" }.orEmpty()
        return File(parent, "${managedFile.nameWithoutExtension}_orig$ext")
    }

    fun deleteManagedFileAndOriginal(path: String?) {
        if (path.isNullOrBlank()) return
        val managed = File(path)
        val orig = originalSiblingFileFor(managed)
        runCatching { managed.delete() }
        runCatching { if (orig.exists()) orig.delete() }
    }

    fun createNormalizedOrientationCopy(
        sourceFile: File,
        destFile: File,
        mimeType: String,
    ): Result<Pair<Int, Int>> = runCatching {
        val orientation = runCatching {
            ExifInterface(sourceFile).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        if (orientation == ExifInterface.ORIENTATION_NORMAL ||
            orientation == ExifInterface.ORIENTATION_UNDEFINED
        ) {
            return@runCatching readImageSizeWithExif(sourceFile)
                ?: error("Unable to read image dimensions.")
        }

        val decoded = decodeBoundedBitmapWithExifResult(sourceFile, maxDimension = WallpaperCropMath.MAX_HIGH_RES_CAP)
            .getOrThrow()
        val format = when {
            mimeType.contains("png") -> Bitmap.CompressFormat.PNG
            mimeType.contains("webp") -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSLESS
            } else {
                @Suppress("DEPRECATION")
                Bitmap.CompressFormat.WEBP
            }
            else -> Bitmap.CompressFormat.JPEG
        }
        val quality = if (format == Bitmap.CompressFormat.JPEG) 98 else 100
        destFile.parentFile?.mkdirs()
        val temp = File(destFile.parentFile, "${destFile.name}.normtmp")
        try {
            FileOutputStream(temp).use { out ->
                if (!decoded.compress(format, quality, out)) {
                    error("Failed to encode EXIF-normalized image.")
                }
            }
            if (format == Bitmap.CompressFormat.JPEG) {
                runCatching {
                    val exif = ExifInterface(temp)
                    exif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
                    exif.saveAttributes()
                }
            }
            if (destFile.exists()) destFile.delete()
            if (!temp.renameTo(destFile)) {
                temp.copyTo(destFile, overwrite = true)
                temp.delete()
            }
            decoded.width to decoded.height
        } catch (e: Throwable) {
            temp.delete()
            throw e
        } finally {
            decoded.recycle()
        }
    }

    fun ensureUprightKeepingOriginal(workingFile: File, mimeType: String): Result<Pair<Int, Int>> = runCatching {
        val orientation = runCatching {
            ExifInterface(workingFile).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        if (orientation == ExifInterface.ORIENTATION_NORMAL ||
            orientation == ExifInterface.ORIENTATION_UNDEFINED
        ) {
            return@runCatching readImageSizeWithExif(workingFile)
                ?: error("Unable to read image dimensions.")
        }

        val origFile = originalSiblingFileFor(workingFile)
        workingFile.copyTo(origFile, overwrite = true)
        val uprightTemp = File(workingFile.parentFile, "${workingFile.name}.upright")
        val normRes = createNormalizedOrientationCopy(origFile, uprightTemp, mimeType)
        if (normRes.isFailure) {
            uprightTemp.delete()
            origFile.delete()
            throw normRes.exceptionOrNull()!!
        }
        if (uprightTemp.exists()) {
            if (workingFile.exists()) workingFile.delete()
            if (!uprightTemp.renameTo(workingFile)) {
                uprightTemp.copyTo(workingFile, overwrite = true)
                uprightTemp.delete()
            }
        }
        normRes.getOrThrow()
    }

    fun normalizeImageOrientationInPlace(file: File, mimeType: String): Result<Pair<Int, Int>> = runCatching {
        val orientation = runCatching {
            ExifInterface(file).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        if (orientation == ExifInterface.ORIENTATION_NORMAL ||
            orientation == ExifInterface.ORIENTATION_UNDEFINED
        ) {
            return@runCatching readImageSizeWithExif(file)
                ?: error("Unable to read image dimensions.")
        }

        val temp = File(file.parentFile, "${file.name}.norm")
        val res = createNormalizedOrientationCopy(file, temp, mimeType)
        if (res.isFailure) {
            temp.delete()
            throw res.exceptionOrNull()!!
        }
        if (temp.exists()) {
            if (file.exists()) file.delete()
            if (!temp.renameTo(file)) {
                temp.copyTo(file, overwrite = true)
                temp.delete()
            }
        }
        res.getOrThrow()
    }

    fun readImageSizeWithExif(file: File): Pair<Int, Int>? {
        if (!file.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val orientation = runCatching {
            ExifInterface(file).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        return WallpaperCropMath.applyExifDimensions(bounds.outWidth, bounds.outHeight, orientation)
    }

    fun decodeBoundedBitmapWithExifResult(file: File, maxDimension: Int = 2560): Result<Bitmap> {
        val raw = decodeBoundedBitmap(file, maxDimension)
            ?: return Result.failure(IllegalStateException("Failed to decode bitmap from ${file.name}."))
        val orientation = runCatching {
            ExifInterface(file).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val matrix = Matrix().apply {
            when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
                ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
                ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> {
                    postRotate(90f)
                    postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_TRANSVERSE -> {
                    postRotate(270f)
                    postScale(-1f, 1f)
                }
                else -> return Result.success(raw)
            }
        }
        return try {
            val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
            if (rotated !== raw) raw.recycle()
            Result.success(rotated)
        } catch (e: Throwable) {
            raw.recycle()
            Result.failure(IllegalStateException("EXIF orientation transform failed: ${e.message}", e))
        }
    }

    fun decodeBoundedBitmapWithExif(file: File, maxDimension: Int = 2560): Bitmap? =
        decodeBoundedBitmapWithExifResult(file, maxDimension).getOrNull()

    fun decodeBoundedBitmap(file: File, maxDimension: Int = 2048): Bitmap? {
        if (!file.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sampleSize = 1
        val longest = max(bounds.outWidth, bounds.outHeight)
        while (longest / sampleSize > maxDimension) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return try {
            BitmapFactory.decodeFile(file.absolutePath, opts)
        } catch (_: OutOfMemoryError) {
            opts.inSampleSize = sampleSize * 2
            runCatching { BitmapFactory.decodeFile(file.absolutePath, opts) }.getOrNull()
        }
    }
}
