package com.example.domain.model

import androidx.compose.runtime.Immutable

enum class MediaType {
    IMAGE,
    VIDEO,
}

enum class WallpaperOrientation {
    PORTRAIT,
    LANDSCAPE,
    SQUARE,
    UNKNOWN,
}

enum class AvailabilityState {
    AVAILABLE,
    STALE,
    REMOVED,
    BLOCKED,
    UNKNOWN,
}

enum class WallpaperTarget {
    HOME,
    LOCK,
    BOTH,
}

enum class SortOption(val label: String) {
    RELEVANCE("Relevance"),
    NEWEST("Newest"),
    PROVIDER_POPULAR("Provider Popular"),
}

enum class ThemeMode(val label: String) {
    AMOLED("AMOLED Black"),
    DARK("Dark"),
    LIGHT("Light"),
    SYSTEM("Follow System"),
}

enum class GridDensity(val label: String, val compactColumns: Int) {
    COMFORTABLE("Comfortable", 2),
    COMPACT("Compact", 3),
}

enum class DownloadQuality(val label: String) {
    ORIGINAL("Original"),
    HIGH("High (up to 1440p)"),
    BALANCED("Balanced (1080p)"),
}

enum class DownloadState {
    QUEUED,
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    FAILED,
    CANCELLED,
}

enum class ModerationStatus {
    PENDING_REVIEW,
    APPROVED,
    REJECTED,
    HIDDEN,
    REMOVED,
}

enum class HistoryType {
    VIEWED,
    APPLIED,
}

enum class RotationInterval(val label: String, val minutes: Long) {
    FIFTEEN_MINUTES("15 min", 15L),
    THIRTY_MINUTES("30 min", 30L),
    ONE_HOUR("1 hour", 60L),
    THREE_HOURS("3 hours", 180L),
    SIX_HOURS("6 hours", 360L),
    TWELVE_HOURS("12 hours", 720L),
    DAILY("Daily", 1440L),
    WEEKLY("Weekly", 10080L),
}

enum class RotationTriggerMode(val label: String, val subtitle: String) {
    ALWAYS("Anytime", "Rotate regardless of theme or time of day"),
    DARK_MODE_ONLY("Dark mode only", "Rotate when system Dark Mode is active"),
    NIGHT_HOURS("Night hours", "Prefer rotations between 19:00 and 06:59"),
    DAY_HOURS("Day hours", "Prefer rotations between 07:00 and 18:59"),
}

@Immutable
data class AppliedHistoryEntry(
    val rowId: Long,
    val mediaId: String,
    val target: WallpaperTarget,
    val timestamp: Long,
)


enum class SourceBadge {
    EXTERNAL,
    LOCAL,
    EDITOR,
    COMMUNITY,
}

@Immutable
data class LicenseInfo(
    val licenseId: String,
    val licenseName: String,
    val licenseUri: String,
    val rightsStatement: String,
    val attributionText: String,
    val isDownloadAllowed: Boolean,
    val isEditableAllowed: Boolean,
    val isRedistributionAllowed: Boolean,
    val isAttributionRequired: Boolean,
    val isShareAlike: Boolean,
    val isNoDerivatives: Boolean,
)

@Immutable
data class Wallpaper(
    val id: String,
    val providerId: String,
    val providerItemId: String,
    val mediaType: MediaType,
    val title: String,
    val description: String = "",
    val creator: String = "Unknown creator",
    val tags: List<String> = emptyList(),
    val categoryIds: List<String> = emptyList(),
    val previewUri: String,
    val thumbnailUri: String,
    val downloadUri: String? = null,
    val sourcePageUri: String = "",
    val license: LicenseInfo,
    val width: Int = 0,
    val height: Int = 0,
    val aspectRatio: Float = 0f,
    val durationMs: Long = 0L,
    val mimeType: String = "image/jpeg",
    val fileSizeBytes: Long = 0L,
    val frameRate: Float = 0f,
    val orientation: WallpaperOrientation = WallpaperOrientation.UNKNOWN,
    val dominantColor: String? = null,
    val localFilePath: String? = null,
    val isProviderPopular: Boolean = false,
    val retrievedAt: Long = System.currentTimeMillis(),
    val rightsVerifiedAt: Long = System.currentTimeMillis(),
    val availabilityState: AvailabilityState = AvailabilityState.AVAILABLE,
) {
    val sourceBadge: SourceBadge
        get() = when (providerId) {
            "local" -> SourceBadge.LOCAL
            "editor" -> SourceBadge.EDITOR
            "community" -> SourceBadge.COMMUNITY
            else -> SourceBadge.EXTERNAL
        }

    val resolutionLabel: String
        get() = if (width > 0 && height > 0) "${width} × ${height}" else "Unknown size"

    val fileSizeLabel: String
        get() = formatBytes(fileSizeBytes)

    val durationLabel: String
        get() {
            if (durationMs <= 0L) return ""
            val totalSeconds = durationMs / 1000L
            val mins = totalSeconds / 60L
            val secs = totalSeconds % 60L
            return "%d:%02d".format(mins, secs)
        }
}

@Immutable
data class WallpaperCategory(
    val id: String,
    val name: String,
    val query: String,
    val description: String,
    val accentHex: Long,
    val prefersVideo: Boolean = false,
    val preferredProvider: String? = null,
)

@Immutable
data class WallpaperQuery(
    val text: String = "",
    val categoryId: String? = null,
    val mediaType: MediaType? = null,
    val orientation: WallpaperOrientation? = null,
    val minWidth: Int = 0,
    val minHeight: Int = 0,
    val aspectRatioFilter: String? = null,
    val dominantColor: String? = null,
    val licenseAllowList: Set<String> = emptySet(),
    val providerFilter: String? = null,
    val sort: SortOption = SortOption.RELEVANCE,
    val page: Int = 1,
    val pageSize: Int = 20,
)

data class ProviderPage<T>(
    val items: List<T>,
    val page: Int,
    val hasMore: Boolean,
    val providerId: String,
    val errors: List<ProviderIssue> = emptyList(),
)

@Immutable
data class ProviderIssue(
    val providerId: String,
    val message: String,
    val isRateLimited: Boolean = false,
    val isOffline: Boolean = false,
    val isNotConfigured: Boolean = false,
)

@Immutable
data class LocalMedia(
    val id: String,
    val sourceUri: String,
    val managedFilePath: String?,
    val mediaType: MediaType,
    val title: String,
    val mimeType: String,
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val sizeBytes: Long,
    val importedAt: Long,
    val lastModifiedAt: Long,
    val isManagedCopy: Boolean,
    val isFavorite: Boolean,
    val origin: String = "local",
    val attributionText: String = "",
    val sourcePageUri: String = "",
    val availabilityState: AvailabilityState = AvailabilityState.AVAILABLE,
)

@Immutable
data class UserCollection(
    val id: String,
    val name: String,
    val description: String,
    val createdAt: Long,
    val updatedAt: Long,
    val sortOrder: Int,
    val isSystemCollection: Boolean = false,
    val itemCount: Int = 0,
    val coverUri: String? = null,
)

@Immutable
data class DownloadRecord(
    val id: String,
    val mediaId: String,
    val title: String,
    val thumbnailUri: String,
    val destinationPath: String,
    val state: DownloadState,
    val progress: Int,
    val totalBytes: Long,
    val downloadedBytes: Long,
    val startedAt: Long,
    val completedAt: Long?,
    val errorCode: String?,
)

@Immutable
data class RotationPlaylist(
    val id: String,
    val title: String,
    val isShuffle: Boolean,
    val itemIds: List<String>,
    val excludedIds: Set<String>,
    val createdAt: Long,
)

@Immutable
data class RotationSchedule(
    val playlistId: String,
    val enabled: Boolean,
    val paused: Boolean,
    val target: WallpaperTarget,
    val interval: RotationInterval,
    val wifiOnlyDownloads: Boolean,
    val batterySavingOnly: Boolean,
    val chargingOnly: Boolean,
    val avoidRecentCount: Int,
    val recentAppliedIds: List<String>,
    val lastAppliedId: String?,
    val lastAppliedAt: Long?,
    val nextApproximateRunAt: Long?,
    val scheduleWindowStartHour: Int = 0,
    val scheduleWindowEndHour: Int = 24,
    val distinctHomeAndLock: Boolean = false,
    val lastHomeAppliedId: String? = null,
    val lastLockAppliedId: String? = null,
    val slotId: Int = 1,
    val configuredAt: Long? = null,
)

@Immutable
data class ScreenWallpaperState(
    val screen: WallpaperTarget,
    val currentWallpaperId: String? = null,
    val lastSetAt: Long? = null,
)

@Immutable
data class AppSettings(
    val onboardingCompleted: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.AMOLED,
    val dynamicColor: Boolean = false,
    val gridDensity: GridDensity = GridDensity.COMFORTABLE,
    val defaultDownloadQuality: DownloadQuality = DownloadQuality.HIGH,
    val wifiOnlyDownloads: Boolean = true,
    val preferredTarget: WallpaperTarget = WallpaperTarget.BOTH,
    val preferredMediaType: String = "BOTH",
    val preferredCategoryIds: Set<String> = emptySet(),
    val notificationsDownloads: Boolean = true,
    val notificationsDaily: Boolean = false,
    val notificationsRotation: Boolean = false,
    val quietHoursEnabled: Boolean = true,
    val quietHoursStart: Int = 22,
    val quietHoursEnd: Int = 7,
    val parallaxEnabled: Boolean = false,
    val parallaxIntensity: Float = 0.35f,
    val parallaxBatterySaver: Boolean = true,
    val rotationAmoledOnly: Boolean = true,
    val rotationAutoFetchAmoled: Boolean = true,
    val rotationTriggerMode: RotationTriggerMode = RotationTriggerMode.ALWAYS,
    val rotationPrefetchWifiCharging: Boolean = true,
    val liveDoubleTapRotate: Boolean = true,
    val autoplayVideoDetail: Boolean = true,
    val highContrastLabels: Boolean = false,
    val termsAcceptedVersion: String = "",
    val communityUploadsKillSwitch: Boolean = false,
    val videoMaxDurationSec: Int = 60,
    val videoMaxSizeMb: Int = 100,
    val imageMaxSizeMb: Int = 20,
    val originalBorderMode: com.example.domain.policy.OriginalBorderMode = com.example.domain.policy.OriginalBorderMode.BLACK,
    val originalBorderColorHex: Long = com.example.domain.policy.WallpaperCropMath.DEFAULT_BORDER_COLOR_HEX,
)

@Immutable
data class LiveWallpaperConfig(
    val mode: LiveWallpaperMode = LiveWallpaperMode.PARALLAX_IMAGE,
    val mediaPath: String = "",
    val posterPath: String = "",
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = 0L,
    val muted: Boolean = true,
    val parallaxEnabled: Boolean = true,
    val parallaxIntensity: Float = 0.35f,
    val batterySaver: Boolean = true,
    val doubleTapToRotate: Boolean = true,
    val title: String = "",
    val autoRotateEnabled: Boolean = false,
    val autoRotateIntervalMinutes: Long = 60L,
    val lastAutoRotatedAtMs: Long = 0L,
)

enum class LiveWallpaperMode {
    VIDEO,
    PARALLAX_IMAGE,
}

@Immutable
data class EditorParams(
    val rotationDegrees: Float = 0f,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val cropZoom: Float = 1f,
    val panX: Float = 0f,
    val panY: Float = 0f,
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val saturation: Float = 1f,
    val warmth: Float = 0f,
    val blurRadius: Float = 0f,
    val filterPreset: EditorFilterPreset = EditorFilterPreset.NONE,
    val overlayColorHex: Long? = null,
    val overlayAlpha: Float = 0f,
    val gradientOverlay: Boolean = false,
    val overlayText: String = "",
    val textSizeSp: Float = 28f,
    val textColorHex: Long = 0xFFFFFFFF,
    val textAlignment: Int = 1, // 0 left, 1 center, 2 right
    val textVerticalBias: Float = 0.8f,
)

enum class EditorFilterPreset(val label: String) {
    NONE("Original"),
    AMOLED_CRISP("AMOLED"),
    NOIR("Noir"),
    STUDIO_COOL("Cool"),
    GOLDEN_HOUR("Warm"),
    MATTE("Matte"),
    CYBER("Chroma"),
}

@Immutable
data class CommunityPost(
    val id: String,
    val ownerId: String,
    val ownerName: String,
    val title: String,
    val description: String,
    val categoryId: String,
    val tags: List<String>,
    val mediaType: MediaType,
    val previewUrl: String,
    val moderationStatus: ModerationStatus,
    val visibility: String,
    val likesCount: Int,
    val createdAt: Long,
    val rightsDeclarationAccepted: Boolean,
    val licenseName: String,
)

@Immutable
data class ReportEntry(
    val id: String,
    val targetId: String,
    val targetType: String, // "wallpaper" or "user"
    val reason: String,
    val details: String,
    val status: String,
    val createdAt: Long,
)

@Immutable
data class UploadQuotaStatus(
    val maxImageMb: Int = 20,
    val maxVideoMb: Int = 100,
    val maxVideoDurationSec: Int = 60,
    val dailyUploadLimit: Int = 5,
    val uploadsUsedToday: Int = 0,
    val projectStorageThresholdGb: Double = 8.0,
    val projectStorageLimitGb: Double = 10.0,
    val isEnabled: Boolean = false,
)

fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "Size unknown"
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        bytes >= gb -> "%.1f GB".format(bytes / gb)
        bytes >= mb -> "%.1f MB".format(bytes / mb)
        bytes >= kb -> "%.0f KB".format(bytes / kb)
        else -> "$bytes B"
    }
}

object WallpaperCategories {
    val all: List<WallpaperCategory> = listOf(
        WallpaperCategory("nature", "Nature", "landscape nature forest", "Valleys, forests, and serene horizons", 0xFF7DF9C6),
        WallpaperCategory("mountains_oceans", "Mountains & Oceans", "mountain ocean coast wave", "Alpine peaks and deep water", 0xFF56CCF2),
        WallpaperCategory("wildlife", "Wildlife", "wildlife animal bird", "Animals in natural habitats", 0xFFA3E635),
        WallpaperCategory("architecture", "Architecture", "architecture city skyline", "Brutalist, minimal, and urban geometry", 0xFFB39DFF),
        WallpaperCategory("cars", "Cars & Moto", "classic car motorcycle", "Automotive photography and design", 0xFFFF9F68),
        WallpaperCategory("space", "Space", "nebula galaxy earth", "NASA deep-space and Earth observation", 0xFF7C8CFF, preferredProvider = "nasa"),
        WallpaperCategory("technology", "Tech & Sci-Fi", "technology circuit futuristic", "Macro hardware and sci-fi vistas", 0xFF4FD1C5),
        WallpaperCategory("minimalist", "Minimalist", "minimalist geometric abstract", "Clean compositions and negative space", 0xFFE2E8F0),
        WallpaperCategory("abstract", "Abstract", "abstract gradient texture", "Fluid forms and bold palettes", 0xFFC084FC),
        WallpaperCategory("art", "Art & Illustration", "painting botanical illustration", "Museum archives and classic art", 0xFFFBBF24),
        WallpaperCategory("anime_gaming", "Art & Worlds", "concept art fantasy illustration", "Licensed original illustrations", 0xFFF472B6),
        WallpaperCategory("dark_amoled", "Dark & AMOLED", "night sky dark shadow minimalist", "True black high-contrast scenes", 0xFF7DF9C6),
        WallpaperCategory("photography", "Photography", "travel street photography", "Documentary and travel stills", 0xFF93C5FD),
    )

    fun findById(id: String?): WallpaperCategory? = all.firstOrNull { it.id == id }
}
