package com.example.platform.wallpaper

import android.app.WallpaperManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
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
    data class Success(
        val message: String,
        val appliedTarget: WallpaperTarget,
        val partialError: String? = null,
    ) : ApplyWallpaperResult()
    data class Error(val message: String) : ApplyWallpaperResult()
}

data class GalleryExportResult(
    val uri: Uri,
    val gpsStrippedVerified: Boolean,
    val isJpeg: Boolean,
)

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
        val defaultPreserveOriginal = cropSpec == null && cropZoom <= 1.005f && panX == 0f && panY == 0f
        val effectiveSpec = (cropSpec ?: WallpaperCropSpec(
            zoom = cropZoom,
            normPanX = panX,
            normPanY = panY,
            targetWidthPx = screenW,
            targetHeightPx = screenH,
            preserveOriginal = defaultPreserveOriginal,
        )).clamped()

        val maxDim = if (effectiveSpec.isUncroppedOriginal) {
            WallpaperCropMath.MAX_HIGH_RES_CAP
        } else {
            WallpaperCropMath.computeSafeMaxDimension(
                effectiveSpec.targetWidthPx,
                effectiveSpec.targetHeightPx,
            )
        }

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
                "Wallpaper rendering failed: ${err.message ?: "insufficient memory or invalid bounds"}",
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

            val modeLabel = if (effectiveSpec.isUncroppedOriginal) "original" else "exact fit"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                applyWithFlags(finalBitmap, exactHint, target, modeLabel)
            } else {
                wallpaperManager.setBitmap(finalBitmap)
                ApplyWallpaperResult.Success(
                    "Applied $modeLabel wallpaper (${finalBitmap.width}×${finalBitmap.height}).",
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
        modeLabel: String = "original",
    ): ApplyWallpaperResult {
        val sizeTag = "${finalBitmap.width}×${finalBitmap.height}"
        return when (target) {
            WallpaperTarget.HOME -> {
                val res = runCatching {
                    wallpaperManager.setBitmap(finalBitmap, exactHint, true, WallpaperManager.FLAG_SYSTEM)
                }
                if (res.isSuccess) {
                    ApplyWallpaperResult.Success("Applied $modeLabel to Home screen ($sizeTag).", WallpaperTarget.HOME)
                } else {
                    ApplyWallpaperResult.Error(res.exceptionOrNull()?.message ?: "Failed to apply Home screen wallpaper.")
                }
            }
            WallpaperTarget.LOCK -> {
                val res = runCatching {
                    wallpaperManager.setBitmap(finalBitmap, exactHint, true, WallpaperManager.FLAG_LOCK)
                }
                if (res.isSuccess) {
                    ApplyWallpaperResult.Success("Applied $modeLabel to Lock screen ($sizeTag).", WallpaperTarget.LOCK)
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
                        "Applied $modeLabel to Home & Lock screens ($sizeTag).",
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
                        "Applied $modeLabel to Home & Lock screens ($sizeTag).",
                        WallpaperTarget.BOTH,
                    )
                    homeRes.isSuccess -> ApplyWallpaperResult.Success(
                        message = "Applied to Home screen only ($sizeTag). This device blocked direct Lock screen updates.",
                        appliedTarget = WallpaperTarget.HOME,
                        partialError = lockRes.exceptionOrNull()?.message ?: "Device blocked direct Lock screen updates.",
                    )
                    lockRes.isSuccess -> ApplyWallpaperResult.Success(
                        message = "Applied to Lock screen only ($sizeTag). This device blocked Home screen updates.",
                        appliedTarget = WallpaperTarget.LOCK,
                        partialError = homeRes.exceptionOrNull()?.message ?: "Device blocked Home screen updates.",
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
        exportToGalleryDetailed(file, displayName, mimeType).map { it.uri }

    suspend fun exportToGalleryDetailed(
        file: File,
        displayName: String,
        mimeType: String,
    ): Result<GalleryExportResult> = withContext(Dispatchers.IO) {
        var insertedUri: Uri? = null
        var tempFile: File? = null
        try {
            val safeTitle = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(64)
            val normMime = mimeType.lowercase().trim()
            val isVideo = normMime.startsWith("video/")
            val isJpeg = !isVideo && (normMime == "image/jpeg" || normMime == "image/jpg")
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

            // Strip and verify GPS EXIF metadata from a derivative copy before creating the MediaStore row
            var gpsStrippedVerified = false
            val sourceToWrite = if (isJpeg) {
                val temp = File(context.cacheDir, "export_strip_${System.currentTimeMillis()}.jpg")
                tempFile = temp
                file.copyTo(temp, overwrite = true)
                gpsStrippedVerified = stripGpsExifAndVerify(temp)
                temp
            } else {
                file
            }

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, safeTitle)
                put(MediaStore.MediaColumns.MIME_TYPE, normMime)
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
            insertedUri = uri

            context.contentResolver.openOutputStream(uri)?.use { out ->
                sourceToWrite.inputStream().use { input -> input.copyTo(out) }
            } ?: error("Failed to open output stream.")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                context.contentResolver.update(uri, values, null, null)
            }
            Result.success(
                GalleryExportResult(
                    uri = uri,
                    gpsStrippedVerified = gpsStrippedVerified,
                    isJpeg = isJpeg,
                ),
            )
        } catch (e: Exception) {
            insertedUri?.let { orphan ->
                runCatching { context.contentResolver.delete(orphan, null, null) }
            }
            Result.failure(e)
        } finally {
            tempFile?.delete()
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

    private val gpsTags = listOf(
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

    fun stripGpsExif(jpegFile: File): Boolean = stripGpsExifAndVerify(jpegFile)

    /**
     * Strips GPS EXIF tags and reads the file back to verify no GPS tags remain.
     * Returns `true` ONLY when verification succeeds with zero remaining GPS tags.
     */
    fun stripGpsExifAndVerify(jpegFile: File): Boolean {
        return runCatching {
            val exif = ExifInterface(jpegFile)
            gpsTags.forEach { exif.setAttribute(it, null) }
            exif.saveAttributes()
            val check = ExifInterface(jpegFile)
            gpsTags.all { tag -> check.getAttribute(tag).isNullOrBlank() }
        }.getOrDefault(false)
    }

    companion object {
        /**
         * Pure bitmap crop + scale pipeline matching [WallpaperCropMath.computeSourceCropRect]
         * identically. Fails explicitly rather than silently falling back to an uncropped image.
         */
        fun renderExactCropBitmap(
            decoded: Bitmap,
            spec: WallpaperCropSpec,
            maxDimension: Int = if (spec.isUncroppedOriginal) {
                WallpaperCropMath.MAX_HIGH_RES_CAP
            } else {
                WallpaperCropMath.computeSafeMaxDimension(spec.targetWidthPx, spec.targetHeightPx)
            },
        ): Result<Bitmap> {
            val safeSpec = spec.clamped()
            if (decoded.isRecycled || decoded.width <= 0 || decoded.height <= 0) {
                return Result.failure(IllegalArgumentException("Source bitmap is invalid or empty."))
            }

            val cropped: Bitmap
            val outW: Int
            val outH: Int
            if (safeSpec.isUncroppedOriginal) {
                cropped = decoded
                val dims = WallpaperCropMath.computeOriginalOutputDimensions(
                    srcWidth = decoded.width,
                    srcHeight = decoded.height,
                    maxDimension = maxDimension,
                )
                outW = dims.first
                outH = dims.second
            } else {
                val cropRect = WallpaperCropMath.computeSourceCropRect(
                    srcWidth = decoded.width,
                    srcHeight = decoded.height,
                    spec = safeSpec,
                )
                cropped = try {
                    Bitmap.createBitmap(decoded, cropRect.left, cropRect.top, cropRect.width, cropRect.height)
                } catch (e: Throwable) {
                    return Result.failure(IllegalStateException("Crop failed: ${e.message}", e))
                }
                val dims = WallpaperCropMath.computeOutputDimensions(
                    targetWidthPx = safeSpec.targetWidthPx,
                    targetHeightPx = safeSpec.targetHeightPx,
                    maxDimension = maxDimension,
                )
                outW = dims.first
                outH = dims.second
            }

            val fitted = if (cropped.width != outW || cropped.height != outH) {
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

        /**
         * Applies soft blur (3-pass separable box blur on a proportional working buffer) and a
         * pure-black dimming scrim matching [WallpaperCropSpec] preview parameters.
         * API 24-safe, RenderScript-free, and zero-allocation when both values are ~0.
         */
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
                // Process in bounded strips so 4K bitmaps use ~256 KB scratch instead of ~44 MB.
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

        /**
         * Fast 3-pass separable box blur that approximates a smooth Gaussian blur while keeping
         * memory and CPU modest on high-resolution phone bitmaps.
         */
        fun applySoftBlur(source: Bitmap, blurAmount: Float): Bitmap {
            val clamped = blurAmount.coerceIn(0f, 1f)
            if (clamped <= 0.005f) return source

            val srcW = source.width.coerceAtLeast(1)
            val srcH = source.height.coerceAtLeast(1)
            // Scale down proportionally for smooth Gaussian-like blur & rapid execution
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

        /**
         * Returns the sibling path used to keep the untouched original file when an upright
         * EXIF-normalized derivative is generated for display/cropping.
         */
        fun originalSiblingFileFor(managedFile: File): File {
            val parent = managedFile.parentFile
            val ext = managedFile.extension.takeIf { it.isNotBlank() }?.let { ".$it" }.orEmpty()
            return File(parent, "${managedFile.nameWithoutExtension}_orig$ext")
        }

        /**
         * Deletes a managed file plus any untouched `_orig` sibling kept beside it.
         */
        fun deleteManagedFileAndOriginal(path: String?) {
            if (path.isNullOrBlank()) return
            val managed = File(path)
            val orig = originalSiblingFileFor(managed)
            runCatching { managed.delete() }
            runCatching { if (orig.exists()) orig.delete() }
        }

        /**
         * Writes an upright, EXIF-normalized copy of [sourceFile] to [destFile] ONLY when EXIF
         * orientation requires rotation/flip, leaving [sourceFile] completely untouched.
         *
         * Returns:
         * - [Pair] of upright `(width, height)` on success.
         * - If orientation is already NORMAL/UNDEFINED, [destFile] is NOT created and no pixels
         *   are recompressed; callers should continue using [sourceFile] directly.
         */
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

            // Preserve native resolution safely up to MAX_HIGH_RES_CAP; sourceFile remains untouched.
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

        /**
         * Preserves the untouched original at [originalSiblingFileFor] when EXIF rotation is needed,
         * writing the upright derivative to [workingFile]. When no rotation is needed, [workingFile]
         * stays byte-for-byte untouched with zero recompression.
         */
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

        /**
         * Normalizes an image file in-place (legacy helper retained for callers/tests using temp files).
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
