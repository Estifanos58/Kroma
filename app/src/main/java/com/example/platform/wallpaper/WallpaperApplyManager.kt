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
import kotlin.math.max
import kotlin.math.roundToInt

sealed class ApplyWallpaperResult {
    data class Success(val message: String, val appliedTarget: WallpaperTarget) : ApplyWallpaperResult()
    data class Error(val message: String) : ApplyWallpaperResult()
}

class WallpaperApplyManager(private val context: Context) {

    private val wallpaperManager: WallpaperManager
        get() = WallpaperManager.getInstance(context)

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

        val decoded = decodeBoundedBitmapWithExif(file, maxDimension = 3072)
            ?: return@withContext ApplyWallpaperResult.Error("Unable to decode image file.")

        val cropRect = WallpaperCropMath.computeSourceCropRect(
            srcWidth = decoded.width,
            srcHeight = decoded.height,
            spec = effectiveSpec,
        )
        val cropped = runCatching {
            Bitmap.createBitmap(decoded, cropRect.left, cropRect.top, cropRect.width, cropRect.height)
        }.getOrElse { decoded }

        val (outW, outH) = WallpaperCropMath.computeOutputDimensions(
            targetWidthPx = effectiveSpec.targetWidthPx,
            targetHeightPx = effectiveSpec.targetHeightPx,
            maxDimension = 2560,
        )
        val finalBitmap = if (cropped.width != outW || cropped.height != outH) {
            runCatching { Bitmap.createScaledBitmap(cropped, outW, outH, true) }.getOrElse { cropped }
        } else {
            cropped
        }

        try {
            if (!wallpaperManager.isWallpaperSupported) {
                return@withContext ApplyWallpaperResult.Error("Wallpaper changes are disabled on this device.")
            }
            val exactHint = Rect(0, 0, finalBitmap.width, finalBitmap.height)
            runCatching { wallpaperManager.suggestDesiredDimensions(finalBitmap.width, finalBitmap.height) }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                val flags = when (target) {
                    WallpaperTarget.HOME -> WallpaperManager.FLAG_SYSTEM
                    WallpaperTarget.LOCK -> WallpaperManager.FLAG_LOCK
                    WallpaperTarget.BOTH -> WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK
                }
                val resultCode = runCatching {
                    wallpaperManager.setBitmap(finalBitmap, exactHint, true, flags)
                }
                if (resultCode.isSuccess) {
                    val label = when (target) {
                        WallpaperTarget.HOME -> "Applied exact fit to Home screen."
                        WallpaperTarget.LOCK -> "Applied exact fit to Lock screen."
                        WallpaperTarget.BOTH -> "Applied exact fit to Home & Lock screens."
                    }
                    ApplyWallpaperResult.Success(label, target)
                } else {
                    if (target == WallpaperTarget.LOCK || target == WallpaperTarget.BOTH) {
                        val fallback = runCatching {
                            wallpaperManager.setBitmap(finalBitmap, exactHint, true, WallpaperManager.FLAG_SYSTEM)
                        }
                        if (fallback.isSuccess) {
                            ApplyWallpaperResult.Success(
                                "Applied exact fit to Home screen (this device blocked direct Lock screen updates).",
                                WallpaperTarget.HOME,
                            )
                        } else {
                            ApplyWallpaperResult.Error(resultCode.exceptionOrNull()?.message ?: "Failed to apply wallpaper.")
                        }
                    } else {
                        ApplyWallpaperResult.Error(resultCode.exceptionOrNull()?.message ?: "Failed to apply wallpaper.")
                    }
                }
            } else {
                wallpaperManager.setBitmap(finalBitmap)
                ApplyWallpaperResult.Success("Applied exact fit wallpaper.", WallpaperTarget.HOME)
            }
        } catch (e: SecurityException) {
            ApplyWallpaperResult.Error("Permission denied by system wallpaper manager.")
        } catch (e: OutOfMemoryError) {
            ApplyWallpaperResult.Error("Image is too large for device memory.")
        } catch (e: Exception) {
            ApplyWallpaperResult.Error(e.message ?: "Failed to apply wallpaper.")
        } finally {
            if (finalBitmap !== cropped && finalBitmap !== decoded) finalBitmap.recycle()
            if (cropped !== decoded) cropped.recycle()
            decoded.recycle()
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
        fun readImageSizeWithExif(file: File): Pair<Int, Int>? {
            if (!file.exists()) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val orientation = runCatching {
                ExifInterface(file).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
            return if (
                orientation == ExifInterface.ORIENTATION_ROTATE_90 ||
                orientation == ExifInterface.ORIENTATION_ROTATE_270 ||
                orientation == ExifInterface.ORIENTATION_TRANSPOSE ||
                orientation == ExifInterface.ORIENTATION_TRANSVERSE
            ) {
                bounds.outHeight to bounds.outWidth
            } else {
                bounds.outWidth to bounds.outHeight
            }
        }

        fun decodeBoundedBitmapWithExif(file: File, maxDimension: Int = 2560): Bitmap? {
            val raw = decodeBoundedBitmap(file, maxDimension) ?: return null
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
                    else -> return raw
                }
            }
            val rotated = runCatching {
                Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
            }.getOrDefault(raw)
            if (rotated !== raw) raw.recycle()
            return rotated
        }

        fun decodeBoundedBitmap(file: File, maxDimension: Int = 2048): Bitmap? {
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
            return BitmapFactory.decodeFile(file.absolutePath, opts)
        }
    }
}
