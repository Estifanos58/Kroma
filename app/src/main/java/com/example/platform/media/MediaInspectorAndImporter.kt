package com.example.platform.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.exifinterface.media.ExifInterface
import com.example.core.database.LocalMediaEntity
import com.example.domain.model.AvailabilityState
import com.example.domain.model.MediaType
import com.example.domain.policy.MediaPolicy
import com.example.domain.policy.WallpaperCropMath
import com.example.platform.wallpaper.WallpaperApplyManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

sealed class ImportResult {
    data class Success(
        val entity: LocalMediaEntity,
        val warning: String?,
        val dominantColorHex: String? = null,
        val posterPath: String? = null,
    ) : ImportResult()
    data class Rejected(val reason: String) : ImportResult()
}

/**
 * Inspects selected Photo Picker URIs safely, validates MIME/size/dimensions/duration,
 * normalizes EXIF orientation into app-private upright storage, extracts video posters &
 * dominant color, and never modifies original user files.
 */
class MediaInspectorAndImporter(private val context: Context) {

    suspend fun importUri(uri: Uri): ImportResult = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri)?.lowercase()?.trim().orEmpty()
        val isVideo = mime.startsWith("video/")
        val mediaType = if (isVideo) MediaType.VIDEO else MediaType.IMAGE

        var displayName = "Import_${System.currentTimeMillis()}"
        var sizeBytes = 0L
        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0) displayName = cursor.getString(nameIdx) ?: displayName
                        if (sizeIdx >= 0) sizeBytes = cursor.getLong(sizeIdx)
                    }
                }
        }

        var width = 0
        var height = 0
        var durationMs = 0L

        if (isVideo) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                if (rotation == 90 || rotation == 270) {
                    width = rawH
                    height = rawW
                } else {
                    width = rawW
                    height = rawH
                }
                durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            } catch (_: Exception) {
                return@withContext ImportResult.Rejected("Could not read video metadata. File may be unsupported or corrupt.")
            } finally {
                runCatching { retriever.release() }
            }
        } else {
            runCatching {
                resolver.openInputStream(uri)?.use { stream ->
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeStream(stream, null, opts)
                    width = opts.outWidth
                    height = opts.outHeight
                }
            }
            if (width <= 0 || height <= 0) {
                return@withContext ImportResult.Rejected("Could not decode image dimensions. File may be unsupported or corrupt.")
            }
            val orientation = runCatching {
                resolver.openInputStream(uri)?.use { stream ->
                    ExifInterface(stream).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL,
                    )
                }
            }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL
            val (uprightW, uprightH) = WallpaperCropMath.applyExifDimensions(width, height, orientation)
            width = uprightW
            height = uprightH
        }

        val validation = MediaPolicy.validateImport(
            mediaType = mediaType,
            mimeType = mime,
            sizeBytes = sizeBytes,
            width = width,
            height = height,
            durationMs = durationMs,
        )
        if (!validation.isValid) {
            return@withContext ImportResult.Rejected(validation.errorMessage ?: "Unsupported media.")
        }

        val normMime = MediaSignatureValidator.normalizeMime(mime)
        if (normMime.isNotEmpty() && !MediaSignatureValidator.isSupportedMime(normMime)) {
            return@withContext ImportResult.Rejected("Unsupported media MIME type: $normMime. Allowed: JPEG, PNG, WebP, MP4, WebM.")
        }

        val maxBytes = if (isVideo) {
            MediaPolicy.DEFAULT_MAX_VIDEO_BYTES
        } else {
            MediaPolicy.DEFAULT_MAX_IMAGE_BYTES * 2
        }

        val id = "local:${UUID.randomUUID()}"
        val importsDir = File(context.filesDir, "imports").apply { mkdirs() }
        val tempFile = File(importsDir, "${id.replace(':', '_')}.part")

        val copiedResult = try {
            resolver.openInputStream(uri)?.use { input ->
                copyStreamWithByteLimit(input, tempFile, maxBytes)
            } ?: return@withContext ImportResult.Rejected("Unable to read selected file.")
        } catch (e: Exception) {
            tempFile.delete()
            return@withContext ImportResult.Rejected("Failed to copy media into private storage: ${e.message}")
        }
        val copiedBytes = copiedResult.getOrElse { err ->
            tempFile.delete()
            return@withContext ImportResult.Rejected(err.message ?: "File exceeds maximum allowed size.")
        }

        val sig = MediaSignatureValidator.validateFile(
            file = tempFile,
            expectedVideo = isVideo,
            declaredMime = normMime.ifBlank { null },
        ).getOrElse { err ->
            tempFile.delete()
            return@withContext ImportResult.Rejected(err.message ?: "Unsupported or corrupted media file.")
        }
        val destFile = File(importsDir, "${id.replace(':', '_')}.${sig.extension}")
        if (destFile.exists()) destFile.delete()
        if (!tempFile.renameTo(destFile)) {
            tempFile.copyTo(destFile, overwrite = true)
            tempFile.delete()
        }

        var warning = validation.warningMessage
        var dominantColorHex: String? = null
        var posterPath: String? = null

        if (isVideo) {
            val posterFile = posterFileFor(context, id)
            val generated = extractVideoPoster(destFile, posterFile)
            if (generated) {
                posterPath = posterFile.absolutePath
                dominantColorHex = DominantColorExtractor.extractFromFile(posterFile)
            } else {
                warning = listOfNotNull(warning, "Could not generate video poster preview.").joinToString(" ")
            }
        } else {
            // Keeps untouched byte-for-byte original when EXIF rotation requires a derivative copy
            val normRes = WallpaperApplyManager.ensureUprightKeepingOriginal(destFile, sig.mimeType)
            if (normRes.isSuccess) {
                val (nw, nh) = normRes.getOrThrow()
                width = nw
                height = nh
            } else {
                warning = listOfNotNull(warning, "EXIF normalization skipped: ${normRes.exceptionOrNull()?.message}").joinToString(" ")
            }
            dominantColorHex = DominantColorExtractor.extractFromFile(destFile)
        }

        val actualSize = destFile.length().coerceAtLeast(copiedBytes)
        val now = System.currentTimeMillis()
        val entity = LocalMediaEntity(
            id = id,
            sourceUri = uri.toString(),
            managedFilePath = destFile.absolutePath,
            mediaType = mediaType.name,
            title = displayName.substringBeforeLast(".").ifBlank { "Imported Media" },
            mimeType = sig.mimeType,
            width = width,
            height = height,
            durationMs = durationMs,
            sizeBytes = actualSize,
            importedAt = now,
            lastModifiedAt = now,
            isManagedCopy = true,
            isFavorite = false,
            origin = "local",
            attributionText = "Imported privately from device",
            sourcePageUri = "",
            availabilityState = AvailabilityState.AVAILABLE.name,
        )
        ImportResult.Success(entity, warning, dominantColorHex, posterPath)
    }

    companion object {
        /**
         * Copies [input] into [destFile] while counting every streamed byte and aborting immediately
         * if [maxBytes] is exceeded — never relies on untrusted ContentProvider cursor SIZE values.
         */
        fun copyStreamWithByteLimit(
            input: java.io.InputStream,
            destFile: File,
            maxBytes: Long,
        ): Result<Long> {
            destFile.parentFile?.mkdirs()
            var total = 0L
            val buffer = ByteArray(16 * 1024)
            return try {
                FileOutputStream(destFile).use { output ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        total += read
                        if (total > maxBytes) {
                            throw IllegalArgumentException(
                                "File exceeds the ${maxBytes / (1024L * 1024L)} MB safety limit.",
                            )
                        }
                        output.write(buffer, 0, read)
                    }
                }
                if (total <= 0L) {
                    destFile.delete()
                    Result.failure(IllegalArgumentException("Selected file is empty."))
                } else {
                    Result.success(total)
                }
            } catch (e: Exception) {
                destFile.delete()
                Result.failure(e)
            }
        }

        fun posterFileFor(context: Context, mediaId: String): File {
            val dir = File(context.filesDir, "posters").apply { mkdirs() }
            val safe = mediaId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            return File(dir, "$safe.jpg")
        }

        /**
         * Reliably extracts a representative poster frame from a local video file.
         * Tries 1s, 500ms, 0ms, and default sync frames to skip pure-black intros, downsamples
         * safely to [maxDimension], and saves as JPEG.
         */
        suspend fun extractVideoPoster(
            videoFile: File,
            outputFile: File,
            maxDimension: Int = 1280,
        ): Boolean = withContext(Dispatchers.IO) {
            if (!videoFile.exists()) return@withContext false
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(videoFile.absolutePath)
                val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: 0L
                val candidateTimesUs = buildList {
                    if (durationMs > 1500L) add(1_000_000L)
                    if (durationMs > 600L) add(500_000L)
                    add(0L)
                }

                var frame: Bitmap? = null
                for (timeUs in candidateTimesUs) {
                    val candidate = runCatching {
                        retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    }.getOrNull()
                    if (candidate != null) {
                        frame = candidate
                        break
                    }
                }
                if (frame == null) {
                    frame = runCatching { retriever.getFrameAtTime(-1L) }.getOrNull()
                }
                val finalFrame = frame ?: return@withContext false
                val scaled = scaleDownIfNeeded(finalFrame, maxDimension)
                outputFile.parentFile?.mkdirs()
                val temp = File(outputFile.parentFile, "${outputFile.name}.tmp")
                try {
                    FileOutputStream(temp).use { out ->
                        if (!scaled.compress(Bitmap.CompressFormat.JPEG, 86, out)) {
                            return@withContext false
                        }
                    }
                    if (outputFile.exists()) outputFile.delete()
                    if (!temp.renameTo(outputFile)) {
                        temp.copyTo(outputFile, overwrite = true)
                        temp.delete()
                    }
                    true
                } finally {
                    if (scaled !== finalFrame) scaled.recycle()
                    finalFrame.recycle()
                }
            } catch (_: Exception) {
                false
            } finally {
                runCatching { retriever.release() }
            }
        }

        private fun scaleDownIfNeeded(bitmap: Bitmap, maxDimension: Int): Bitmap {
            val longest = max(bitmap.width, bitmap.height)
            if (longest <= maxDimension) return bitmap
            val scale = maxDimension.toFloat() / longest.toFloat()
            val w = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
            val h = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
            return Bitmap.createScaledBitmap(bitmap, w, h, true)
        }
    }
}
