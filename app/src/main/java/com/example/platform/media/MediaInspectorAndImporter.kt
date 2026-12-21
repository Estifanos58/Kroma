package com.example.platform.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.example.core.database.LocalMediaEntity
import com.example.domain.model.AvailabilityState
import com.example.domain.model.MediaType
import com.example.domain.policy.MediaPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

sealed class ImportResult {
    data class Success(val entity: LocalMediaEntity, val warning: String?) : ImportResult()
    data class Rejected(val reason: String) : ImportResult()
}

/**
 * Inspects selected Photo Picker URIs safely, validates MIME/size/dimensions/duration,
 * and copies media into app-private storage for reliable offline access without requiring
 * broad storage permissions. Never modifies original user files.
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
                width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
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

        val ext = when {
            mime.contains("png") -> "png"
            mime.contains("webp") -> "webp"
            mime.contains("mp4") -> "mp4"
            mime.contains("webm") -> "webm"
            else -> if (isVideo) "mp4" else "jpg"
        }

        val id = "local:${UUID.randomUUID()}"
        val importsDir = File(context.filesDir, "imports").apply { mkdirs() }
        val destFile = File(importsDir, "${id.replace(':', '_')}.$ext")

        try {
            resolver.openInputStream(uri)?.use { input ->
                FileOutputStream(destFile).use { output ->
                    input.copyTo(output, bufferSize = 16 * 1024)
                }
            } ?: return@withContext ImportResult.Rejected("Unable to read selected file.")
        } catch (e: Exception) {
            destFile.delete()
            return@withContext ImportResult.Rejected("Failed to copy media into private storage: ${e.message}")
        }

        val actualSize = destFile.length().coerceAtLeast(sizeBytes)
        val now = System.currentTimeMillis()
        val entity = LocalMediaEntity(
            id = id,
            sourceUri = uri.toString(),
            managedFilePath = destFile.absolutePath,
            mediaType = mediaType.name,
            title = displayName.substringBeforeLast(".").ifBlank { "Imported Media" },
            mimeType = mime.ifBlank { if (isVideo) "video/mp4" else "image/jpeg" },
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
        ImportResult.Success(entity, validation.warningMessage)
    }

    suspend fun extractVideoPoster(videoFile: File, outputFile: File): Boolean = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(videoFile.absolutePath)
            val frame = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return@withContext false
            FileOutputStream(outputFile).use { out ->
                frame.compress(Bitmap.CompressFormat.JPEG, 85, out)
            }
            frame.recycle()
            true
        } catch (_: Exception) {
            false
        } finally {
            runCatching { retriever.release() }
        }
    }
}
