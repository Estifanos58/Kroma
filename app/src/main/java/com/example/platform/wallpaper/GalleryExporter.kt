package com.example.platform.wallpaper

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private val UNSAFE_FILENAME_REGEX = Regex("[^a-zA-Z0-9._-]")

private val GPS_EXIF_TAGS = listOf(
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

/**
 * Handles MediaStore gallery exports with verified GPS EXIF stripping and orphan cleanup,
 * plus secure FileProvider sharing intents.
 */
class GalleryExporter(private val context: Context) {

    suspend fun exportToGalleryDetailed(
        file: File,
        displayName: String,
        mimeType: String,
    ): Result<GalleryExportResult> = withContext(Dispatchers.IO) {
        var insertedUri: Uri? = null
        var tempFile: File? = null
        try {
            val safeTitle = displayName.replace(UNSAFE_FILENAME_REGEX, "_").take(64)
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

    fun stripGpsExifAndVerify(jpegFile: File): Boolean {
        return runCatching {
            val exif = ExifInterface(jpegFile)
            GPS_EXIF_TAGS.forEach { exif.setAttribute(it, null) }
            exif.saveAttributes()
            val check = ExifInterface(jpegFile)
            GPS_EXIF_TAGS.all { tag -> check.getAttribute(tag).isNullOrBlank() }
        }.getOrDefault(false)
    }
}
