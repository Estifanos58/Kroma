package com.example.data.local

import com.example.core.database.DownloadEntity
import com.example.core.database.LocalMediaEntity
import com.example.core.database.PlaylistEntity
import com.example.core.database.ReportEntity
import com.example.core.database.RotationScheduleEntity
import com.example.core.database.ScreenWallpaperStateEntity
import com.example.core.database.WallpaperEntity
import com.example.domain.model.AvailabilityState
import com.example.domain.model.DownloadRecord
import com.example.domain.model.DownloadState
import com.example.domain.model.LicenseInfo
import com.example.domain.model.LocalMedia
import com.example.domain.model.MediaType
import com.example.domain.model.ReportEntry
import com.example.domain.model.RotationInterval
import com.example.domain.model.RotationPlaylist
import com.example.domain.model.RotationSchedule
import com.example.domain.model.ScreenWallpaperState
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperOrientation
import com.example.domain.model.WallpaperTarget

fun Wallpaper.toEntity(): WallpaperEntity = WallpaperEntity(
    id = id,
    providerId = providerId,
    providerItemId = providerItemId,
    mediaType = mediaType.name,
    title = title,
    description = description,
    creator = creator,
    tagsCsv = tags.joinToString(",") { it.replace(",", " ") },
    categoryIdsCsv = categoryIds.joinToString(","),
    previewUri = previewUri,
    thumbnailUri = thumbnailUri,
    downloadUri = downloadUri,
    sourcePageUri = sourcePageUri,
    licenseId = license.licenseId,
    licenseName = license.licenseName,
    licenseUri = license.licenseUri,
    rightsStatement = license.rightsStatement,
    attributionText = license.attributionText,
    isDownloadAllowed = license.isDownloadAllowed,
    isEditableAllowed = license.isEditableAllowed,
    isRedistributionAllowed = license.isRedistributionAllowed,
    isAttributionRequired = license.isAttributionRequired,
    isShareAlike = license.isShareAlike,
    isNoDerivatives = license.isNoDerivatives,
    width = width,
    height = height,
    aspectRatio = aspectRatio,
    durationMs = durationMs,
    mimeType = mimeType,
    fileSizeBytes = fileSizeBytes,
    frameRate = frameRate,
    orientation = orientation.name,
    dominantColor = dominantColor,
    localFilePath = localFilePath,
    isProviderPopular = isProviderPopular,
    retrievedAt = retrievedAt,
    rightsVerifiedAt = rightsVerifiedAt,
    availabilityState = availabilityState.name,
)

fun WallpaperEntity.toDomain(): Wallpaper = Wallpaper(
    id = id,
    providerId = providerId,
    providerItemId = providerItemId,
    mediaType = runCatching { MediaType.valueOf(mediaType) }.getOrDefault(MediaType.IMAGE),
    title = title,
    description = description,
    creator = creator,
    tags = tagsCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() },
    categoryIds = categoryIdsCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() },
    previewUri = previewUri,
    thumbnailUri = thumbnailUri,
    downloadUri = downloadUri,
    sourcePageUri = sourcePageUri,
    license = LicenseInfo(
        licenseId = licenseId,
        licenseName = licenseName,
        licenseUri = licenseUri,
        rightsStatement = rightsStatement,
        attributionText = attributionText,
        isDownloadAllowed = isDownloadAllowed,
        isEditableAllowed = isEditableAllowed,
        isRedistributionAllowed = isRedistributionAllowed,
        isAttributionRequired = isAttributionRequired,
        isShareAlike = isShareAlike,
        isNoDerivatives = isNoDerivatives,
    ),
    width = width,
    height = height,
    aspectRatio = aspectRatio,
    durationMs = durationMs,
    mimeType = mimeType,
    fileSizeBytes = fileSizeBytes,
    frameRate = frameRate,
    orientation = runCatching { WallpaperOrientation.valueOf(orientation) }.getOrDefault(WallpaperOrientation.UNKNOWN),
    dominantColor = dominantColor,
    localFilePath = localFilePath,
    isProviderPopular = isProviderPopular,
    retrievedAt = retrievedAt,
    rightsVerifiedAt = rightsVerifiedAt,
    availabilityState = runCatching { AvailabilityState.valueOf(availabilityState) }.getOrDefault(AvailabilityState.AVAILABLE),
)

fun LocalMediaEntity.toDomain(): LocalMedia = LocalMedia(
    id = id,
    sourceUri = sourceUri,
    managedFilePath = managedFilePath,
    mediaType = runCatching { MediaType.valueOf(mediaType) }.getOrDefault(MediaType.IMAGE),
    title = title,
    mimeType = mimeType,
    width = width,
    height = height,
    durationMs = durationMs,
    sizeBytes = sizeBytes,
    importedAt = importedAt,
    lastModifiedAt = lastModifiedAt,
    isManagedCopy = isManagedCopy,
    isFavorite = isFavorite,
    origin = origin,
    attributionText = attributionText,
    sourcePageUri = sourcePageUri,
    availabilityState = runCatching { AvailabilityState.valueOf(availabilityState) }.getOrDefault(AvailabilityState.AVAILABLE),
)

fun LocalMedia.toWallpaper(): Wallpaper {
    val bestUri = managedFilePath?.let { "file://$it" } ?: sourceUri
    return Wallpaper(
        id = id,
        providerId = if (origin == "editor") "editor" else "local",
        providerItemId = id,
        mediaType = mediaType,
        title = title,
        creator = if (origin == "editor") "Edited locally" else "Personal device import",
        previewUri = bestUri,
        thumbnailUri = bestUri,
        downloadUri = null,
        sourcePageUri = sourcePageUri,
        license = LicenseInfo(
            licenseId = "local",
            licenseName = if (origin == "editor") "Local Derivative" else "Private Local Media",
            licenseUri = "",
            rightsStatement = "Stored privately on your device. Never published without your explicit action.",
            attributionText = attributionText.ifBlank { "Private local item" },
            isDownloadAllowed = false,
            isEditableAllowed = mediaType == MediaType.IMAGE,
            isRedistributionAllowed = false,
            isAttributionRequired = attributionText.isNotBlank(),
            isShareAlike = false,
            isNoDerivatives = false,
        ),
        width = width,
        height = height,
        aspectRatio = if (height > 0) width.toFloat() / height.toFloat() else 0f,
        durationMs = durationMs,
        mimeType = mimeType,
        fileSizeBytes = sizeBytes,
        orientation = orientationFromSize(width, height),
        localFilePath = managedFilePath,
        retrievedAt = importedAt,
        availabilityState = availabilityState,
    )
}

fun DownloadEntity.toDomain(): DownloadRecord = DownloadRecord(
    id = id,
    mediaId = mediaId,
    title = title,
    thumbnailUri = thumbnailUri,
    destinationPath = destinationPath,
    state = runCatching { DownloadState.valueOf(state) }.getOrDefault(DownloadState.QUEUED),
    progress = progress,
    totalBytes = totalBytes,
    downloadedBytes = downloadedBytes,
    startedAt = startedAt,
    completedAt = completedAt,
    errorCode = errorCode,
)

fun PlaylistEntity.toDomain(): RotationPlaylist = RotationPlaylist(
    id = id,
    title = title,
    isShuffle = isShuffle,
    itemIds = itemIdsCsv.split(",").filter { it.isNotBlank() },
    excludedIds = excludedIdsCsv.split(",").filter { it.isNotBlank() }.toSet(),
    createdAt = createdAt,
)

fun RotationPlaylist.toEntity(): PlaylistEntity = PlaylistEntity(
    id = id,
    title = title,
    isShuffle = isShuffle,
    itemIdsCsv = itemIds.joinToString(","),
    excludedIdsCsv = excludedIds.joinToString(","),
    createdAt = createdAt,
)

fun RotationScheduleEntity.toDomain(): RotationSchedule = RotationSchedule(
    playlistId = playlistId,
    enabled = enabled,
    paused = paused,
    target = runCatching { WallpaperTarget.valueOf(target) }.getOrDefault(WallpaperTarget.BOTH),
    interval = runCatching { RotationInterval.valueOf(intervalName) }.getOrDefault(RotationInterval.SIX_HOURS),
    wifiOnlyDownloads = wifiOnlyDownloads,
    batterySavingOnly = batterySavingOnly,
    chargingOnly = chargingOnly,
    avoidRecentCount = avoidRecentCount,
    recentAppliedIds = recentAppliedIdsCsv.split(",").filter { it.isNotBlank() },
    lastAppliedId = lastAppliedId,
    lastAppliedAt = lastAppliedAt,
    nextApproximateRunAt = nextApproximateRunAt,
    scheduleWindowStartHour = scheduleWindowStartHour,
    scheduleWindowEndHour = scheduleWindowEndHour,
    distinctHomeAndLock = distinctHomeAndLock,
    lastHomeAppliedId = lastHomeAppliedId,
    lastLockAppliedId = lastLockAppliedId,
    slotId = id,
    configuredAt = configuredAt,
)

fun RotationSchedule.toEntity(slotIdOverride: Int = slotId): RotationScheduleEntity = RotationScheduleEntity(
    id = slotIdOverride,
    playlistId = playlistId,
    enabled = enabled,
    paused = paused,
    target = target.name,
    intervalName = interval.name,
    wifiOnlyDownloads = wifiOnlyDownloads,
    batterySavingOnly = batterySavingOnly,
    chargingOnly = chargingOnly,
    avoidRecentCount = avoidRecentCount,
    recentAppliedIdsCsv = recentAppliedIds.joinToString(","),
    lastAppliedId = lastAppliedId,
    lastAppliedAt = lastAppliedAt,
    nextApproximateRunAt = nextApproximateRunAt,
    scheduleWindowStartHour = scheduleWindowStartHour,
    scheduleWindowEndHour = scheduleWindowEndHour,
    distinctHomeAndLock = distinctHomeAndLock,
    lastHomeAppliedId = lastHomeAppliedId,
    lastLockAppliedId = lastLockAppliedId,
    configuredAt = configuredAt,
)

fun ScreenWallpaperStateEntity.toDomain(): ScreenWallpaperState {
    val target = runCatching { WallpaperTarget.valueOf(screen) }.getOrDefault(WallpaperTarget.HOME)
    return ScreenWallpaperState(
        screen = target,
        currentWallpaperId = currentWallpaperId,
        lastSetAt = lastSetAt,
    )
}

fun ScreenWallpaperState.toEntity(): ScreenWallpaperStateEntity = ScreenWallpaperStateEntity(
    screen = screen.name,
    currentWallpaperId = currentWallpaperId,
    lastSetAt = lastSetAt,
)

fun ReportEntity.toDomain(): ReportEntry = ReportEntry(
    id = id,
    targetId = targetId,
    targetType = targetType,
    reason = reason,
    details = details,
    status = status,
    createdAt = createdAt,
)

fun orientationFromSize(width: Int, height: Int): WallpaperOrientation = when {
    width <= 0 || height <= 0 -> WallpaperOrientation.UNKNOWN
    height > width * 1.1f -> WallpaperOrientation.PORTRAIT
    width > height * 1.1f -> WallpaperOrientation.LANDSCAPE
    else -> WallpaperOrientation.SQUARE
}
