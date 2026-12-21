package com.example.platform.wallpaper

import android.app.WallpaperManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import com.example.domain.model.WallpaperTarget
import com.example.domain.policy.WallpaperCropMath
import com.example.domain.policy.WallpaperCropSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max

sealed class ApplyWallpaperResult {
    data class Success(val message: String, val appliedTarget: WallpaperTarget) : ApplyWallpaperResult()
    data class Error(val message: String) : ApplyWallpaperResult()
}

class WallpaperApplyManager(private val context: Context) {

    private val wallpaperManager: WallpaperManager
        get() = WallpaperManager.getInstance(context)

    /**
     * Detects the actual physical display viewport dimensions used for wallpaper framing and
     * exact-fit bitmap rendering. Prefers [WindowManager.getMaximumWindowMetrics] on API 30+,
     * falling back to [android.view.Display.getRealMetrics] and display metrics on older versions.
     */
    fun getRealScreenSizePx(): Pair<Int, Int> {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        if (wm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.maximumWindowMetrics.bounds
            if (bounds.width() > 0 && bounds.height() > 0) {
                return bounds.width() to bounds.height()
            }
        }
        val dm = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm?.defaultDisplay?.getRealMetrics(dm)
        return if (dm.widthPixels > 0 && dm.heightPixels > 0) {
            dm.widthPixels to dm.heightPixels
        } else {
            val resDm = context.resources.displayMetrics
            resDm.widthPixels.coerceAtLeast(1080) to resDm.heightPixels.coerceAtLeast(2400)
        }
    }

    /**
     * Returns wallpaper manager desired dimensions when valid, or falls back to the real display
     * size for exact non-scrolling framing.
     */
    fun getWallpaperDesiredSizePx(preferExactScreen: Boolean = true): Pair<Int, Int> {
        val screen = getRealScreenSizePx()
        if (preferExactScreen) return screen
        val desiredW = wallpaperManager.desiredMinimumWidth
        val desiredH = wallpaperManager.desiredMinimumHeight
        return if (desiredW >= screen.first && desiredH >= screen.second && desiredW <= 8192 && desiredH <= 8192) {
            desiredW to desiredH
        } else {
            screen
        }
    }

    suspend fun applyStaticWallpaper(
        file: File,
        target: WallpaperTarget,
        cropZoom: Float = 1f,
        panX: Float = 0f,
        panY: Float = 0f,
        cropSpec: WallpaperCropSpec? = null,
    ): ApplyWallpaperResult = withContext(Dispatchers.IO) {
        if (!file.exists()) {
            return@withContext ApplyWallpaperResult.Error("Local file not found. Download or import it first.")
        }
        val (screenW, screenH) = getRealScreenSizePx()
        val effectiveSpec = (cropSpec ?: WallpaperCropSpec(
            zoom = cropZoom,
            normPanX = panX,
            normPanY = panY,
            targetWidthPx = screenW,
            targetHeightPx = screenH,
        )).clamped()

        val maxDim = WallpaperCropMath.computeSafeMaxDimension(
            effectiveSpec.targetWidthPx,
            effectiveSpec.targetHeightPx,
        )

        val decodedResult = decodeBoundedBitmapWithExifResult(file, maxDimension = maxDim)
        val decoded = decodedResult.getOrElse { err ->
            return@withContext ApplyWallpaperResult.Error(
                "Unable to decode or normalize image orientation: ${err.message ?: "invalid image"}",
            )
        }

        val renderedResult = renderExactCropBitmap(decoded, effectiveSpec, maxDimension = maxDim)
        val finalBitmap = renderedResult.getOrElse { err ->
            decoded.recycle()
            return@withContext ApplyWallpaperResult.Error(
                "Exact crop rendering failed: ${err.message ?: "insufficient memory or invalid crop bounds"}",
            )
        }

        try {
            if (!wallpaperManager.isWallpaperSupported) {
                return@withContext ApplyWallpaperResult.Error("Wallpaper changes are disabled on this device.")
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && !wallpaperManager.isSetWallpaperAllowed) {
                return@withContext ApplyWallpaperResult.Error("Device policy prevents changing the wallpaper.")
            }

            val exactHint = Rect(0, 0, finalBitmap.width, finalBitmap.height)
            runCatching { wallpaperManager.suggestDesiredDimensions(finalBitmap.width, finalBitmap.height) }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                applyWithFlags(finalBitmap, exactHint, target)
            } else {
                wallpaperManager.setBitmap(finalBitmap)
                ApplyWallpaperResult.Success(
                    "Applied exact fit wallpaper (${finalBitmap.width}×${finalBitmap.height}).",
                    WallpaperTarget.HOME,
                )
            }
        } catch (_: SecurityException) {
            ApplyWallpaperResult.Error("Permission denied by system wallpaper manager.")
        } catch (_: OutOfMemoryError) {
            ApplyWallpaperResult.Error("Image is too large for device memory.")
        } catch (e: Exception) {
            ApplyWallpaperResult.Error(e.message ?: "Failed to apply wallpaper.")
        } finally {
            if (finalBitmap !== decoded) finalBitmap.recycle()
            decoded.recycle()
        }
    }

    private fun applyWithFlags(
        finalBitmap: Bitmap,
        exactHint: Rect,
        target: WallpaperTarget,
    ): ApplyWallpaperResult {
        val sizeTag = "${finalBitmap.width}×${finalBitmap.height}"
        return when (target) {
            WallpaperTarget.HOME -> {
                val res = runCatching {
                    wallpaperManager.setBitmap(finalBitmap, exactHint, true, WallpaperManager.FLAG_SYSTEM)
                }
                if (res.isSuccess) {
                    ApplyWallpaperResult.Success("Applied exact fit to Home screen ($sizeTag).", WallpaperTarget.HOME)
                } else {
                    ApplyWallpaperResult.Error(res.exceptionOrNull()?.message ?: "Failed to apply Home screen wallpaper.")
                }
            }
            WallpaperTarget.LOCK -> {
                val res = runCatching {
                    wallpaperManager.setBitmap(finalBitmap, exactHint, true, WallpaperManager.FLAG_LOCK)
                }
                if (res.isSuccess) {
                    ApplyWallpaperResult.Success("Applied exact fit to Lock screen ($sizeTag).", WallpaperTarget.LOCK)
                } else {
                    // Do NOT silently overwrite the Home screen when the user explicitly chose Lock only.
                    ApplyWallpaperResult.Error(
                        "This device blocked direct Lock screen updates (${res.exceptionOrNull()?.message ?: "unsupported"}). Choose Home or Both to apply instead.",
                    )
                }
            }
            WallpaperTarget.BOTH -> {
                val combined = runCatching {
                    wallpaperManager.setBitmap(
                        finalBitmap,
                        exactHint,
                        true,
                        WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK,
                    )
                }
                if (combined.isSuccess) {
                    return ApplyWallpaperResult.Success(
                        "Applied exact fit to Home & Lock screens ($sizeTag).",
                        WallpaperTarget.BOTH,
                    )
                }
                // Try individually so we report the exact outcome honestly.
                val homeRes = runCatching {
                    wallpaperManager.setBitmap(finalBitmap, exactHint, true, WallpaperManager.FLAG_SYSTEM)
                }
                val lockRes = runCatching {
                    wallpaperManager.setBitmap(finalBitmap, exactHint, true, WallpaperManager.FLAG_LOCK)
                }
                when {
                    homeRes.isSuccess && lockRes.isSuccess -> ApplyWallpaperResult.Success(
                        "Applied exact fit to Home & Lock screens ($sizeTag).",
                        WallpaperTarget.BOTH,
                    )
                    homeRes.isSuccess -> ApplyWallpaperResult.Success(
                        "Applied to Home screen only ($sizeTag). This device blocked direct Lock screen updates.",
                        WallpaperTarget.HOME,
                    )
                    lockRes.isSuccess -> ApplyWallpaperResult.Success(
                        "Applied to Lock screen only ($sizeTag). This device blocked Home screen updates.",
                        WallpaperTarget.LOCK,
                    )
                    else -> ApplyWallpaperResult.Error(
                        combined.exceptionOrNull()?.message
                            ?: homeRes.exceptionOrNull()?.message
                            ?: "Failed to apply wallpaper to Home or Lock screen.",
                    )
                }
            }
        }
    }

    suspend fun exportToGallery(file: File, displayName: String, mimeType: String): Result<Uri> =
        withContext(Dispatchers.IO) {
            runCatching {
                val safeTitle = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(64)
                val isVideo = mimeType.startsWith("video/")
                val collection = if (isVideo) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    } else {
                        MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                    }
                } else {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    } else {
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                    }
                }

                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, safeTitle)
                    put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(
                            MediaStore.MediaColumns.RELATIVE_PATH,
                            if (isVideo) "${Environment.DIRECTORY_MOVIES}/Kroma"
                            else "${Environment.DIRECTORY_PICTURES}/Kroma",
                        )
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    }
                }

                val uri = context.contentResolver.insert(collection, values)
                    ?: error("Could not create gallery entry.")

                // Strip GPS EXIF metadata from derivative image exports without modifying original
                val sourceToWrite = if (!isVideo && (mimeType == "image/jpeg" || mimeType == "image/jpg")) {
                    val temp = File(context.cacheDir, "export_strip_${System.currentTimeMillis()}.jpg")
                    file.copyTo(temp, overwrite = true)
                    stripGpsExif(temp)
                    temp
                } else file

                try {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        sourceToWrite.inputStream().use { input -> input.copyTo(out) }
                    } ?: error("Failed to open output stream.")
                } finally {
                    if (sourceToWrite !== file) sourceToWrite.delete()
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    values.clear()
                    values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                    context.contentResolver.update(uri, values, null, null)
                }
                uri
            }
        }

    fun shareFile(file: File, mimeType: String, attribution: String) {
        val shareDir = File(context.cacheDir, "shared").apply { mkdirs() }
        val target = File(shareDir, file.name)
        file.copyTo(target, overwrite = true)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", target)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            if (attribution.isNotBlank()) putExtra(Intent.EXTRA_TEXT, attribution)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "Share wallpaper").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun shareText(text: String, title: String = "Share source link") {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun stripGpsExif(jpegFile: File) {
        runCatching {
            val exif = ExifInterface(jpegFile)
            val gpsTags = listOf(
                ExifInterface.TAG_GPS_LATITUDE,
                ExifInterface.TAG_GPS_LATITUDE_REF,
                ExifInterface.TAG_GPS_LONGITUDE,
                ExifInterface.TAG_GPS_LONGITUDE_REF,
                ExifInterface.TAG_GPS_ALTITUDE,
                ExifInterface.TAG_GPS_ALTITUDE_REF,
                ExifInterface.TAG_GPS_TIMESTAMP,
                ExifInterface.TAG_GPS_DATESTAMP,
                ExifInterface.TAG_GPS_PROCESSING_METHOD,
            )
            gpsTags.forEach { exif.setAttribute(it, null) }
            exif.saveAttributes()
        }
    }

    companion object {
        /**
         * Pure bitmap crop + scale pipeline matching [WallpaperCropMath.computeSourceCropRect]
         * identically. Fails explicitly rather than silently falling back to an uncropped image.
         */
        fun renderExactCropBitmap(
            decoded: Bitmap,
            spec: WallpaperCropSpec,
            maxDimension: Int = WallpaperCropMath.computeSafeMaxDimension(spec.targetWidthPx, spec.targetHeightPx),
        ): Result<Bitmap> {
            val safeSpec = spec.clamped()
            if (decoded.isRecycled || decoded.width <= 0 || decoded.height <= 0) {
                return Result.failure(IllegalArgumentException("Source bitmap is invalid or empty."))
            }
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

            return if (cropped.width != outW || cropped.height != outH) {
                try {
                    val scaled = Bitmap.createScaledBitmap(cropped, outW, outH, true)
                    if (scaled !== cropped && cropped !== decoded) cropped.recycle()
                    Result.success(scaled)
                } catch (e: Throwable) {
                    if (cropped !== decoded) cropped.recycle()
                    Result.failure(IllegalStateException("Scaling failed: ${e.message}", e))
                }
            } else {
                Result.success(cropped)
            }
        }

        /**
         * Normalizes an image file in-place ONLY when its EXIF orientation requires rotation/flip
         * so that every downstream viewer (Coil, preview, editor, live wallpaper, WallpaperManager)
         * reads identical upright pixels and dimensions. Returns upright (width, height).
         */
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

            val decoded = decodeBoundedBitmapWithExifResult(file, maxDimension = WallpaperCropMath.MAX_HIGH_RES_CAP)
                .getOrThrow()
            val format = when {
                mimeType.contains("png") -> Bitmap.CompressFormat.PNG
                mimeType.contains("webp") -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Bitmap.CompressFormat.WEBP_LOSSY
                } else {
                    @Suppress("DEPRECATION")
                    Bitmap.CompressFormat.WEBP
                }
                else -> Bitmap.CompressFormat.JPEG
            }
            val quality = if (format == Bitmap.CompressFormat.PNG) 100 else 95
            val temp = File(file.parentFile, "${file.name}.norm")
            try {
                FileOutputStream(temp).use { out ->
                    if (!decoded.compress(format, quality, out)) {
                        error("Failed to compress EXIF-normalized image.")
                    }
                }
                if (format == Bitmap.CompressFormat.JPEG) {
                    runCatching {
                        val exif = ExifInterface(temp)
                        exif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
                        exif.saveAttributes()
                    }
                }
                if (!temp.renameTo(file)) {
                    temp.copyTo(file, overwrite = true)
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

        fun decodeBoundedBitmapWithExif(file: File, maxDimension: Int = 2560): Bitmap? {
            return decodeBoundedBitmapWithExifResult(file, maxDimension).getOrNull()
        }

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
}
