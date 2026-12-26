package com.example.core.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.AppSettings
import com.example.domain.model.DownloadQuality
import com.example.domain.model.GridDensity
import com.example.domain.model.LiveWallpaperConfig
import com.example.domain.model.LiveWallpaperMode
import com.example.domain.model.RotationTriggerMode
import com.example.domain.model.ThemeMode
import com.example.domain.model.WallpaperTarget
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.kromaDataStore: DataStore<Preferences> by preferencesDataStore(name = "kroma_settings")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val GRID_DENSITY = stringPreferencesKey("grid_density")
        val DOWNLOAD_QUALITY = stringPreferencesKey("download_quality")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only_downloads")
        val PREFERRED_TARGET = stringPreferencesKey("preferred_target")
        val PREFERRED_MEDIA_TYPE = stringPreferencesKey("preferred_media_type")
        val PREFERRED_CATEGORIES = stringSetPreferencesKey("preferred_categories")
        val NOTIF_DOWNLOADS = booleanPreferencesKey("notif_downloads")
        val NOTIF_DAILY = booleanPreferencesKey("notif_daily")
        val NOTIF_ROTATION = booleanPreferencesKey("notif_rotation")
        val QUIET_ENABLED = booleanPreferencesKey("quiet_hours_enabled")
        val QUIET_START = intPreferencesKey("quiet_hours_start")
        val QUIET_END = intPreferencesKey("quiet_hours_end")
        val PARALLAX_ENABLED = booleanPreferencesKey("parallax_enabled")
        val PARALLAX_INTENSITY = floatPreferencesKey("parallax_intensity")
        val PARALLAX_BATTERY_SAVER = booleanPreferencesKey("parallax_battery_saver")
        val ROTATION_AMOLED_ONLY = booleanPreferencesKey("rotation_amoled_only")
        val ROTATION_AUTO_FETCH_AMOLED = booleanPreferencesKey("rotation_auto_fetch_amoled")
        val ROTATION_TRIGGER_MODE = stringPreferencesKey("rotation_trigger_mode")
        val ROTATION_PREFETCH_WIFI_CHARGING = booleanPreferencesKey("rotation_prefetch_wifi_charging")
        val LIVE_DOUBLE_TAP_ROTATE = booleanPreferencesKey("live_double_tap_rotate")
        val AUTOPLAY_VIDEO_DETAIL = booleanPreferencesKey("autoplay_video_detail")
        val HIGH_CONTRAST_LABELS = booleanPreferencesKey("high_contrast_labels")
        val TERMS_VERSION = stringPreferencesKey("terms_accepted_version")
        val KILL_SWITCH = booleanPreferencesKey("community_kill_switch")
        val ORIGINAL_BORDER_MODE = stringPreferencesKey("original_border_mode")
        val ORIGINAL_BORDER_COLOR_HEX = longPreferencesKey("original_border_color_hex")

        // Live wallpaper config
        val LIVE_MODE = stringPreferencesKey("live_mode")
        val LIVE_MEDIA_PATH = stringPreferencesKey("live_media_path")
        val LIVE_POSTER_PATH = stringPreferencesKey("live_poster_path")
        val LIVE_TRIM_START = longPreferencesKey("live_trim_start_ms")
        val LIVE_TRIM_END = longPreferencesKey("live_trim_end_ms")
        val LIVE_MUTED = booleanPreferencesKey("live_muted")
        val LIVE_TITLE = stringPreferencesKey("live_title")
        val LIVE_AUTO_ROTATE_ENABLED = booleanPreferencesKey("live_auto_rotate_enabled")
        val LIVE_AUTO_ROTATE_INTERVAL_MIN = longPreferencesKey("live_auto_rotate_interval_min")
        val LIVE_LAST_AUTO_ROTATED_AT = longPreferencesKey("live_last_auto_rotated_at")
    }

    val settingsFlow: Flow<AppSettings> = context.kromaDataStore.data.map { prefs ->
        AppSettings(
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
            themeMode = prefs[Keys.THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.AMOLED,
            dynamicColor = prefs[Keys.DYNAMIC_COLOR] ?: false,
            gridDensity = prefs[Keys.GRID_DENSITY]?.let { runCatching { GridDensity.valueOf(it) }.getOrNull() } ?: GridDensity.COMFORTABLE,
            defaultDownloadQuality = prefs[Keys.DOWNLOAD_QUALITY]?.let { runCatching { DownloadQuality.valueOf(it) }.getOrNull() } ?: DownloadQuality.HIGH,
            wifiOnlyDownloads = prefs[Keys.WIFI_ONLY] ?: true,
            preferredTarget = prefs[Keys.PREFERRED_TARGET]?.let { runCatching { WallpaperTarget.valueOf(it) }.getOrNull() } ?: WallpaperTarget.BOTH,
            preferredMediaType = prefs[Keys.PREFERRED_MEDIA_TYPE] ?: "BOTH",
            preferredCategoryIds = prefs[Keys.PREFERRED_CATEGORIES] ?: emptySet(),
            notificationsDownloads = prefs[Keys.NOTIF_DOWNLOADS] ?: true,
            notificationsDaily = prefs[Keys.NOTIF_DAILY] ?: false,
            notificationsRotation = prefs[Keys.NOTIF_ROTATION] ?: false,
            quietHoursEnabled = prefs[Keys.QUIET_ENABLED] ?: true,
            quietHoursStart = prefs[Keys.QUIET_START] ?: 22,
            quietHoursEnd = prefs[Keys.QUIET_END] ?: 7,
            parallaxEnabled = prefs[Keys.PARALLAX_ENABLED] ?: false,
            parallaxIntensity = prefs[Keys.PARALLAX_INTENSITY] ?: 0.35f,
            parallaxBatterySaver = prefs[Keys.PARALLAX_BATTERY_SAVER] ?: true,
            rotationAmoledOnly = prefs[Keys.ROTATION_AMOLED_ONLY] ?: true,
            rotationAutoFetchAmoled = prefs[Keys.ROTATION_AUTO_FETCH_AMOLED] ?: true,
            rotationTriggerMode = prefs[Keys.ROTATION_TRIGGER_MODE]?.let {
                runCatching { RotationTriggerMode.valueOf(it) }.getOrNull()
            } ?: RotationTriggerMode.ALWAYS,
            rotationPrefetchWifiCharging = prefs[Keys.ROTATION_PREFETCH_WIFI_CHARGING] ?: true,
            liveDoubleTapRotate = prefs[Keys.LIVE_DOUBLE_TAP_ROTATE] ?: true,
            autoplayVideoDetail = prefs[Keys.AUTOPLAY_VIDEO_DETAIL] ?: true,
            highContrastLabels = prefs[Keys.HIGH_CONTRAST_LABELS] ?: false,
            termsAcceptedVersion = prefs[Keys.TERMS_VERSION] ?: "",
            communityUploadsKillSwitch = prefs[Keys.KILL_SWITCH] ?: false,
            originalBorderMode = prefs[Keys.ORIGINAL_BORDER_MODE]?.let {
                runCatching { com.example.domain.policy.OriginalBorderMode.valueOf(it) }.getOrNull()
            } ?: com.example.domain.policy.OriginalBorderMode.BLACK,
            originalBorderColorHex = prefs[Keys.ORIGINAL_BORDER_COLOR_HEX]
                ?: com.example.domain.policy.WallpaperCropMath.DEFAULT_BORDER_COLOR_HEX,
        )
    }

    val liveConfigFlow: Flow<LiveWallpaperConfig> = context.kromaDataStore.data.map { prefs ->
        LiveWallpaperConfig(
            mode = prefs[Keys.LIVE_MODE]?.let { runCatching { LiveWallpaperMode.valueOf(it) }.getOrNull() }
                ?: LiveWallpaperMode.PARALLAX_IMAGE,
            mediaPath = prefs[Keys.LIVE_MEDIA_PATH].orEmpty(),
            posterPath = prefs[Keys.LIVE_POSTER_PATH].orEmpty(),
            trimStartMs = prefs[Keys.LIVE_TRIM_START] ?: 0L,
            trimEndMs = prefs[Keys.LIVE_TRIM_END] ?: 0L,
            muted = prefs[Keys.LIVE_MUTED] ?: true,
            parallaxEnabled = prefs[Keys.PARALLAX_ENABLED] ?: false,
            parallaxIntensity = prefs[Keys.PARALLAX_INTENSITY] ?: 0.35f,
            batterySaver = prefs[Keys.PARALLAX_BATTERY_SAVER] ?: true,
            doubleTapToRotate = prefs[Keys.LIVE_DOUBLE_TAP_ROTATE] ?: true,
            title = prefs[Keys.LIVE_TITLE].orEmpty(),
            autoRotateEnabled = prefs[Keys.LIVE_AUTO_ROTATE_ENABLED] ?: false,
            autoRotateIntervalMinutes = (prefs[Keys.LIVE_AUTO_ROTATE_INTERVAL_MIN] ?: 60L).coerceAtLeast(15L),
            lastAutoRotatedAtMs = prefs[Keys.LIVE_LAST_AUTO_ROTATED_AT] ?: 0L,
        )
    }

    suspend fun setOnboardingCompleted(done: Boolean) = edit { it[Keys.ONBOARDING_COMPLETED] = done }
    suspend fun setThemeMode(mode: ThemeMode) = edit { it[Keys.THEME_MODE] = mode.name }
    suspend fun setDynamicColor(enabled: Boolean) = edit { it[Keys.DYNAMIC_COLOR] = enabled }
    suspend fun setGridDensity(density: GridDensity) = edit { it[Keys.GRID_DENSITY] = density.name }
    suspend fun setDownloadQuality(q: DownloadQuality) = edit { it[Keys.DOWNLOAD_QUALITY] = q.name }
    suspend fun setWifiOnlyDownloads(enabled: Boolean) = edit { it[Keys.WIFI_ONLY] = enabled }
    suspend fun setPreferredTarget(target: WallpaperTarget) = edit { it[Keys.PREFERRED_TARGET] = target.name }
    suspend fun setPreferredMediaType(type: String) = edit { it[Keys.PREFERRED_MEDIA_TYPE] = type }
    suspend fun togglePreferredCategory(id: String) = edit { prefs ->
        val current = prefs[Keys.PREFERRED_CATEGORIES]?.toMutableSet() ?: mutableSetOf()
        if (!current.add(id)) current.remove(id)
        prefs[Keys.PREFERRED_CATEGORIES] = current
    }
    suspend fun setNotificationDownloads(enabled: Boolean) = edit { it[Keys.NOTIF_DOWNLOADS] = enabled }
    suspend fun setNotificationDaily(enabled: Boolean) = edit { it[Keys.NOTIF_DAILY] = enabled }
    suspend fun setNotificationRotation(enabled: Boolean) = edit { it[Keys.NOTIF_ROTATION] = enabled }
    suspend fun setQuietHours(enabled: Boolean, start: Int, end: Int) = edit {
        it[Keys.QUIET_ENABLED] = enabled
        it[Keys.QUIET_START] = start.coerceIn(0, 23)
        it[Keys.QUIET_END] = end.coerceIn(0, 23)
    }
    suspend fun setParallax(enabled: Boolean, intensity: Float, batterySaver: Boolean) = edit {
        it[Keys.PARALLAX_ENABLED] = enabled
        it[Keys.PARALLAX_INTENSITY] = intensity.coerceIn(0f, 1f)
        it[Keys.PARALLAX_BATTERY_SAVER] = batterySaver
    }
    suspend fun setRotationAmoledOnly(enabled: Boolean) = edit { it[Keys.ROTATION_AMOLED_ONLY] = enabled }
    suspend fun setRotationAutoFetchAmoled(enabled: Boolean) = edit { it[Keys.ROTATION_AUTO_FETCH_AMOLED] = enabled }
    suspend fun setRotationTriggerMode(mode: RotationTriggerMode) = edit { it[Keys.ROTATION_TRIGGER_MODE] = mode.name }
    suspend fun setRotationPrefetchWifiCharging(enabled: Boolean) = edit { it[Keys.ROTATION_PREFETCH_WIFI_CHARGING] = enabled }
    suspend fun setLiveDoubleTapRotate(enabled: Boolean) = edit { it[Keys.LIVE_DOUBLE_TAP_ROTATE] = enabled }
    suspend fun setAutoplayVideoDetail(enabled: Boolean) = edit { it[Keys.AUTOPLAY_VIDEO_DETAIL] = enabled }
    suspend fun setHighContrastLabels(enabled: Boolean) = edit { it[Keys.HIGH_CONTRAST_LABELS] = enabled }
    suspend fun setTermsAcceptedVersion(version: String) = edit { it[Keys.TERMS_VERSION] = version }
    suspend fun setOriginalBorder(
        mode: com.example.domain.policy.OriginalBorderMode,
        colorHex: Long? = null,
    ) = edit {
        it[Keys.ORIGINAL_BORDER_MODE] = mode.name
        if (colorHex != null) {
            it[Keys.ORIGINAL_BORDER_COLOR_HEX] = colorHex or 0xFF000000L
        }
    }
    suspend fun saveLiveWallpaperConfig(config: LiveWallpaperConfig) = edit {
        it[Keys.LIVE_MODE] = config.mode.name
        it[Keys.LIVE_MEDIA_PATH] = config.mediaPath
        it[Keys.LIVE_POSTER_PATH] = config.posterPath
        it[Keys.LIVE_TRIM_START] = config.trimStartMs
        it[Keys.LIVE_TRIM_END] = config.trimEndMs
        it[Keys.LIVE_MUTED] = config.muted
        it[Keys.PARALLAX_ENABLED] = config.parallaxEnabled
        it[Keys.PARALLAX_INTENSITY] = config.parallaxIntensity.coerceIn(0f, 1f)
        it[Keys.PARALLAX_BATTERY_SAVER] = config.batterySaver
        it[Keys.LIVE_DOUBLE_TAP_ROTATE] = config.doubleTapToRotate
        it[Keys.LIVE_TITLE] = config.title
        it[Keys.LIVE_AUTO_ROTATE_ENABLED] = config.autoRotateEnabled
        it[Keys.LIVE_AUTO_ROTATE_INTERVAL_MIN] = config.autoRotateIntervalMinutes.coerceAtLeast(15L)
        it[Keys.LIVE_LAST_AUTO_ROTATED_AT] = config.lastAutoRotatedAtMs
    }

    suspend fun setLiveAutoRotate(enabled: Boolean, intervalMinutes: Long? = null) = edit {
        it[Keys.LIVE_AUTO_ROTATE_ENABLED] = enabled
        if (intervalMinutes != null) {
            it[Keys.LIVE_AUTO_ROTATE_INTERVAL_MIN] = intervalMinutes.coerceAtLeast(15L)
        }
    }

    suspend fun updateLiveAutoRotateMedia(mediaPath: String, posterPath: String, lastRotatedAtMs: Long) = edit {
        it[Keys.LIVE_MEDIA_PATH] = mediaPath
        it[Keys.LIVE_POSTER_PATH] = posterPath
        it[Keys.LIVE_LAST_AUTO_ROTATED_AT] = lastRotatedAtMs
    }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.kromaDataStore.edit { block(it) }
    }
}
