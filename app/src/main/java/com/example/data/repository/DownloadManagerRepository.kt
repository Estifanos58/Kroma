package com.example.data.repository

import android.content.Context
import com.example.core.database.DownloadDao
import com.example.core.database.DownloadEntity
import com.example.core.database.WallpaperDao
import com.example.data.local.toDomain
import com.example.data.local.toEntity
import com.example.domain.model.DownloadRecord
import com.example.domain.model.DownloadState
import com.example.domain.model.Wallpaper
import com.example.domain.policy.LicensePolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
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
) {
    private val activeJobs = ConcurrentHashMap<String, Job>()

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

        // Deduplicate if already downloaded locally
        val existing = downloadDao.getByMediaId(wallpaper.id)
        if (existing != null && existing.state == DownloadState.COMPLETED.name && File(existing.destinationPath).exists()) {
            return@withContext Result.success(File(existing.destinationPath))
        }

        val downloadsDir = File(context.filesDir, "downloads").apply { mkdirs() }
        val ext = when {
            wallpaper.mimeType.contains("png") -> "png"
            wallpaper.mimeType.contains("webp") -> "webp"
            wallpaper.mimeType.contains("mp4") -> "mp4"
            wallpaper.mimeType.contains("webm") -> "webm"
            else -> "jpg"
        }
        val safeName = wallpaper.id.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val destFile = File(downloadsDir, "$safeName.$ext")
        val downloadId = existing?.id ?: UUID.randomUUID().toString()
        val now = System.currentTimeMillis()

        wallpaperDao.upsert(wallpaper.toEntity())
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
        val tempFile = File(downloadsDir, "$safeName.$ext.part")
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
                    return@withContext Result.failure(IllegalStateException("HTTP ${response.code}"))
                }

                val body = response.body ?: return@withContext Result.failure(IllegalStateException("Empty response body"))
                val total = body.contentLength().takeIf { it > 0 } ?: wallpaper.fileSizeBytes
                var copied = 0L
                var lastPct = -1

                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            copied += read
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
                if (destFile.exists()) destFile.delete()
                tempFile.renameTo(destFile)
                wallpaperDao.updateLocalPath(wallpaper.id, destFile.absolutePath)
                downloadDao.upsert(
                    DownloadEntity(
                        id = downloadId,
                        mediaId = wallpaper.id,
                        title = wallpaper.title,
                        thumbnailUri = wallpaper.thumbnailUri,
                        destinationPath = destFile.absolutePath,
                        state = DownloadState.COMPLETED.name,
                        progress = 100,
                        totalBytes = total.coerceAtLeast(copied),
                        downloadedBytes = copied,
                        startedAt = now,
                        completedAt = System.currentTimeMillis(),
                        errorCode = null,
                    ),
                )
                onCompleted?.invoke(destFile)
                Result.success(destFile)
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
        } finally {
            activeJobs.remove(downloadId)
        }
    }

    suspend fun removeDownload(record: DownloadRecord, deleteFile: Boolean = true) {
        if (deleteFile) {
            runCatching { File(record.destinationPath).delete() }
            wallpaperDao.updateLocalPath(record.mediaId, null)
        }
        downloadDao.deleteById(record.id)
    }
}
