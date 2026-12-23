package com.example.data.repository

import android.content.Context
import com.example.core.coroutines.runCatchingCancellable
import com.example.core.database.DownloadDao
import com.example.core.database.DownloadEntity
import com.example.core.database.WallpaperDao
import com.example.data.local.orientationFromSize
import com.example.data.local.toDomain
import com.example.data.local.toEntity
import com.example.domain.model.DownloadRecord
import com.example.domain.model.DownloadState
import com.example.domain.model.MediaType
import com.example.domain.model.Wallpaper
import com.example.domain.policy.LicensePolicy
import com.example.domain.policy.MediaPolicy
import com.example.platform.media.DominantColorExtractor
import com.example.platform.media.MediaInspectorAndImporter
import com.example.platform.wallpaper.WallpaperApplyManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class DownloadManagerRepository(
    private val context: Context,
    private val httpClient: OkHttpClient,
    private val downloadDao: DownloadDao,
    private val wallpaperDao: WallpaperDao,
    private val maxCacheBytes: Long = DEFAULT_MAX_CACHE_BYTES,
    private val protectedMediaIds: suspend () -> Set<String> = { emptySet() },
) {
    private val downloadMutexes = ConcurrentHashMap<String, Mutex>()

    val downloads: Flow<List<DownloadRecord>> = downloadDao.observeAll().map { list -> list.map { it.toDomain() } }

    suspend fun downloadWallpaper(
        wallpaper: Wallpaper,
        onCompleted: ((File) -> Unit)? = null,
        onFailed: ((String) -> Unit)? = null,
    ): Result<File> = withContext(Dispatchers.IO) {
        if (!wallpaper.license.isDownloadAllowed) {
            return@withContext Result.failure(IllegalStateException("License does not allow downloading this item."))
        }
        val url = wallpaper.downloadUri?.takeIf { LicensePolicy.isSafeHttpUrl(it) }
            ?: return@withContext Result.failure(IllegalStateException("No verified download URL available."))

        val mutex = downloadMutexes.computeIfAbsent(wallpaper.id) { Mutex() }
        mutex.withLock {
            // Deduplicate inside the per-wallpaper lock so concurrent callers reuse the completed file
            val existing = downloadDao.getByMediaId(wallpaper.id)
            if (existing != null && existing.state == DownloadState.COMPLETED.name && File(existing.destinationPath).exists()) {
                val existingFile = File(existing.destinationPath)
                if (wallpaper.mediaType == MediaType.VIDEO) {
                    val posterFile = MediaInspectorAndImporter.posterFileFor(context, wallpaper.id)
                    if (!posterFile.exists()) {
                        MediaInspectorAndImporter.extractVideoPoster(existingFile, posterFile)
                    }
                }
                return@withLock Result.success(existingFile)
            }

        val downloadsDir = File(context.filesDir, "downloads").apply { mkdirs() }
        val normalizedHintMime = com.example.platform.media.MediaSignatureValidator.normalizeMime(wallpaper.mimeType)
        val initialExt = when (normalizedHintMime) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            "video/mp4" -> "mp4"
            "video/webm" -> "webm"
            "image/jpeg" -> "jpg"
            else -> if (wallpaper.mediaType == MediaType.VIDEO) "mp4" else "jpg"
        }
        val safeName = wallpaper.id.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val destFile = File(downloadsDir, "$safeName.$initialExt")
        val downloadId = existing?.id ?: UUID.randomUUID().toString()
        val now = System.currentTimeMillis()

        wallpaperDao.upsertPreservingLocal(wallpaper.toEntity())
        downloadDao.upsert(
            DownloadEntity(
                id = downloadId,
                mediaId = wallpaper.id,
                title = wallpaper.title,
                thumbnailUri = wallpaper.thumbnailUri,
                destinationPath = destFile.absolutePath,
                state = DownloadState.DOWNLOADING.name,
                progress = 0,
                totalBytes = wallpaper.fileSizeBytes,
                downloadedBytes = 0L,
                startedAt = now,
                completedAt = null,
                errorCode = null,
            ),
        )

        val request = Request.Builder().url(url).build()
        val tempFile = File(downloadsDir, "$safeName.$initialExt.part")
        try {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val code = "HTTP_${response.code}"
                    downloadDao.upsert(
                        DownloadEntity(
                            id = downloadId,
                            mediaId = wallpaper.id,
                            title = wallpaper.title,
                            thumbnailUri = wallpaper.thumbnailUri,
                            destinationPath = destFile.absolutePath,
                            state = DownloadState.FAILED.name,
                            progress = 0,
                            totalBytes = wallpaper.fileSizeBytes,
                            downloadedBytes = 0L,
                            startedAt = now,
                            completedAt = null,
                            errorCode = code,
                        ),
                    )
                    onFailed?.invoke("Download failed ($code)")
                    return@withLock Result.failure(IllegalStateException("HTTP ${response.code}"))
                }

                val maxDownloadBytes = if (wallpaper.mediaType == MediaType.VIDEO) {
                    MediaPolicy.DEFAULT_MAX_VIDEO_BYTES
                } else {
                    MediaPolicy.DEFAULT_MAX_IMAGE_BYTES * 2
                }
                val body = response.body ?: throw IllegalStateException("Empty response body.")
                val responseMime = com.example.platform.media.MediaSignatureValidator.normalizeMime(
                    response.header("Content-Type"),
                )
                if (responseMime.isNotEmpty() &&
                    responseMime != "application/octet-stream" &&
                    responseMime != "binary/octet-stream" &&
                    !com.example.platform.media.MediaSignatureValidator.isSupportedMime(responseMime)
                ) {
                    throw IllegalArgumentException("Unsupported server Content-Type ($responseMime).")
                }

                val total = body.contentLength().takeIf { it > 0 } ?: wallpaper.fileSizeBytes
                if (total > maxDownloadBytes) {
                    throw IllegalArgumentException(
                        "Remote file exceeds the ${maxDownloadBytes / (1024L * 1024L)} MB safety limit.",
                    )
                }
                var copied = 0L
                var lastPct = -1

                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            copied += read
                            if (copied > maxDownloadBytes) {
                                throw IllegalArgumentException(
                                    "Download exceeded the ${maxDownloadBytes / (1024L * 1024L)} MB safety limit.",
                                )
                            }
                            output.write(buffer, 0, read)
                            val pct = if (total > 0) ((copied * 100L) / total).toInt().coerceIn(0, 100) else 0
                            if (pct >= lastPct + 5 || pct == 100) {
                                lastPct = pct
                                downloadDao.upsert(
                                    DownloadEntity(
                                        id = downloadId,
                                        mediaId = wallpaper.id,
                                        title = wallpaper.title,
                                        thumbnailUri = wallpaper.thumbnailUri,
                                        destinationPath = destFile.absolutePath,
                                        state = DownloadState.DOWNLOADING.name,
                                        progress = pct,
                                        totalBytes = total,
                                        downloadedBytes = copied,
                                        startedAt = now,
                                        completedAt = null,
                                        errorCode = null,
                                    ),
                                )
                            }
                        }
                    }
                }
                if (copied <= 0L || !tempFile.exists() || tempFile.length() <= 0L) {
                    tempFile.delete()
                    throw IllegalStateException("Downloaded file was empty (0 bytes).")
                }

                // Verify actual binary magic-byte signature instead of trusting headers/extensions
                val sig = com.example.platform.media.MediaSignatureValidator.validateFile(
                    file = tempFile,
                    expectedVideo = wallpaper.mediaType == MediaType.VIDEO,
                ).getOrElse { err ->
                    tempFile.delete()
                    throw err
                }
                val finalDestFile = File(downloadsDir, "$safeName.${sig.extension}")
                if (finalDestFile.exists()) finalDestFile.delete()
                if (destFile != finalDestFile && destFile.exists()) destFile.delete()
                if (!tempFile.renameTo(finalDestFile)) {
                    tempFile.copyTo(finalDestFile, overwrite = true)
                    tempFile.delete()
                }

                // Canonical post-download normalization: keep untouched original if EXIF rotation needed
                var finalW = wallpaper.width
                var finalH = wallpaper.height
                var dominantColor = wallpaper.dominantColor
                if (wallpaper.mediaType == MediaType.VIDEO) {
                    val posterFile = MediaInspectorAndImporter.posterFileFor(context, wallpaper.id)
                    if (MediaInspectorAndImporter.extractVideoPoster(finalDestFile, posterFile)) {
                        dominantColor = DominantColorExtractor.extractFromFile(posterFile) ?: dominantColor
                    }
                } else {
                    val normRes = WallpaperApplyManager.ensureUprightKeepingOriginal(finalDestFile, sig.mimeType)
                    if (normRes.isSuccess) {
                        val (nw, nh) = normRes.getOrThrow()
                        finalW = nw
                        finalH = nh
                    } else {
                        val size = WallpaperApplyManager.readImageSizeWithExif(finalDestFile)
                        if (size != null) {
                            finalW = size.first
                            finalH = size.second
                        }
                    }
                    dominantColor = DominantColorExtractor.extractFromFile(finalDestFile) ?: dominantColor
                }

                val finalSize = finalDestFile.length().coerceAtLeast(copied)
                wallpaperDao.updateDownloadedMetadata(
                    id = wallpaper.id,
                    path = finalDestFile.absolutePath,
                    width = finalW,
                    height = finalH,
                    aspectRatio = if (finalH > 0) finalW.toFloat() / finalH.toFloat() else wallpaper.aspectRatio,
                    orientation = orientationFromSize(finalW, finalH).name,
                    dominantColor = dominantColor,
                    fileSizeBytes = finalSize,
                )

                downloadDao.upsert(
                    DownloadEntity(
                        id = downloadId,
                        mediaId = wallpaper.id,
                        title = wallpaper.title,
                        thumbnailUri = wallpaper.thumbnailUri,
                        destinationPath = finalDestFile.absolutePath,
                        state = DownloadState.COMPLETED.name,
                        progress = 100,
                        totalBytes = total.coerceAtLeast(finalSize),
                        downloadedBytes = finalSize,
                        startedAt = now,
                        completedAt = System.currentTimeMillis(),
                        errorCode = null,
                    ),
                )
                enforceLruCacheCap(excludedMediaId = wallpaper.id)
                onCompleted?.invoke(finalDestFile)
                Result.success(finalDestFile)
            }
        } catch (ce: CancellationException) {
            tempFile.delete()
            downloadDao.upsert(
                DownloadEntity(
                    id = downloadId,
                    mediaId = wallpaper.id,
                    title = wallpaper.title,
                    thumbnailUri = wallpaper.thumbnailUri,
                    destinationPath = destFile.absolutePath,
                    state = DownloadState.CANCELLED.name,
                    progress = 0,
                    totalBytes = wallpaper.fileSizeBytes,
                    downloadedBytes = 0L,
                    startedAt = now,
                    completedAt = null,
                    errorCode = "CANCELLED",
                ),
            )
            throw ce
        } catch (e: Exception) {
            tempFile.delete()
            downloadDao.upsert(
                DownloadEntity(
                    id = downloadId,
                    mediaId = wallpaper.id,
                    title = wallpaper.title,
                    thumbnailUri = wallpaper.thumbnailUri,
                    destinationPath = destFile.absolutePath,
                    state = DownloadState.FAILED.name,
                    progress = 0,
                    totalBytes = wallpaper.fileSizeBytes,
                    downloadedBytes = 0L,
                    startedAt = now,
                    completedAt = null,
                    errorCode = e.javaClass.simpleName,
                ),
            )
            onFailed?.invoke(e.message ?: "Download failed")
            Result.failure(e)
        }
        }
    }

    suspend fun removeDownload(record: DownloadRecord, deleteFile: Boolean = true) {
        if (deleteFile) {
            WallpaperApplyManager.deleteManagedFileAndOriginal(record.destinationPath)
            runCatching { MediaInspectorAndImporter.posterFileFor(context, record.mediaId).delete() }
            wallpaperDao.updateLocalPath(record.mediaId, null)
        }
        downloadDao.deleteById(record.id)
    }

    /**
     * Evicts oldest unprotected COMPLETED downloads when total managed download cache exceeds [maxCacheBytes].
     */
    suspend fun enforceLruCacheCap(excludedMediaId: String? = null): Int = withContext(Dispatchers.IO) {
        if (maxCacheBytes <= 0L) return@withContext 0
        val completed = downloadDao.observeAll().first()
            .filter { it.state == DownloadState.COMPLETED.name }
            .sortedBy { it.completedAt ?: it.startedAt }
        var totalBytes = completed.sumOf { rec ->
            val f = File(rec.destinationPath)
            if (f.exists()) f.length() else rec.downloadedBytes.coerceAtLeast(0L)
        }
        if (totalBytes <= maxCacheBytes) return@withContext 0

        val protectedIds = runCatchingCancellable { protectedMediaIds() }.getOrDefault(emptySet())
        var evicted = 0
        for (entry in completed) {
            if (totalBytes <= maxCacheBytes) break
            if (entry.mediaId == excludedMediaId || entry.mediaId in protectedIds) continue
            val file = File(entry.destinationPath)
            val entryBytes = if (file.exists()) file.length() else entry.downloadedBytes.coerceAtLeast(0L)
            removeDownload(entry.toDomain(), deleteFile = true)
            totalBytes = (totalBytes - entryBytes).coerceAtLeast(0L)
            evicted++
        }
        evicted
    }

    companion object {
        const val DEFAULT_MAX_CACHE_BYTES: Long = 500L * 1024L * 1024L // 500 MB
    }
}
