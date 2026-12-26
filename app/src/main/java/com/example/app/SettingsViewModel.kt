package com.example.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.KromaApplication
import com.example.data.repository.KeyedProviderType
import com.example.data.repository.ProviderApiKeysStatus
import com.example.domain.model.AppSettings
import com.example.domain.model.DownloadQuality
import com.example.domain.model.GridDensity
import com.example.domain.model.RotationTriggerMode
import com.example.domain.model.ThemeMode
import com.example.domain.model.WallpaperTarget
import com.example.domain.model.formatBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Screen-scoped ViewModel owning user preferences, provider API keys, and storage/cache stats.
 */
class SettingsViewModel(app: Application) : AndroidViewModel(app) {
    private val container = (app as KromaApplication).container

    private val loadedSettings: StateFlow<AppSettings?> = container.settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val isSettingsLoaded: StateFlow<Boolean> = loadedSettings
        .map { it != null }
        .stateIn(viewModelScope, SharingStarted.Eagerly, loadedSettings.value != null)

    val settings: StateFlow<AppSettings> = loadedSettings
        .map { it ?: AppSettings() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, loadedSettings.value ?: AppSettings())

    val liveAutoRotateState: StateFlow<Pair<Boolean, Long>> = container.settingsRepository.liveConfigFlow
        .map { it.autoRotateEnabled to it.autoRotateIntervalMinutes }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false to 60L)

    val providerKeysStatus: StateFlow<ProviderApiKeysStatus> = container.providerApiKeyStore.statusFlow

    private val _cacheBytes = MutableStateFlow(0L)
    val cacheBytes: StateFlow<Long> = _cacheBytes.asStateFlow()

    private val _managedStorageBytes = MutableStateFlow(0L)
    val managedStorageBytes: StateFlow<Long> = _managedStorageBytes.asStateFlow()

    init {
        refreshStorageStats()
    }

    fun completeOnboarding() {
        viewModelScope.launch { container.settingsRepository.setOnboardingCompleted(true) }
    }

    fun acceptTerms() {
        viewModelScope.launch { container.settingsRepository.setTermsAcceptedVersion("1.0") }
    }

    fun setThemeMode(m: ThemeMode) { viewModelScope.launch { container.settingsRepository.setThemeMode(m) } }
    fun setDynamicColor(v: Boolean) { viewModelScope.launch { container.settingsRepository.setDynamicColor(v) } }
    fun setGridDensity(d: GridDensity) { viewModelScope.launch { container.settingsRepository.setGridDensity(d) } }
    fun setDownloadQuality(q: DownloadQuality) { viewModelScope.launch { container.settingsRepository.setDownloadQuality(q) } }
    fun setWifiOnly(v: Boolean) { viewModelScope.launch { container.settingsRepository.setWifiOnlyDownloads(v) } }
    fun setPreferredTarget(t: WallpaperTarget) { viewModelScope.launch { container.settingsRepository.setPreferredTarget(t) } }
    fun setNotificationDownloads(v: Boolean) { viewModelScope.launch { container.settingsRepository.setNotificationDownloads(v) } }
    fun setNotificationDaily(v: Boolean) { viewModelScope.launch { container.settingsRepository.setNotificationDaily(v) } }
    fun setNotificationRotation(v: Boolean) { viewModelScope.launch { container.settingsRepository.setNotificationRotation(v) } }
    fun setQuietHours(e: Boolean, s: Int, end: Int) { viewModelScope.launch { container.settingsRepository.setQuietHours(e, s, end) } }
    fun setParallax(e: Boolean, i: Float, b: Boolean) { viewModelScope.launch { container.settingsRepository.setParallax(e, i, b) } }
    fun setRotationAmoledOnly(v: Boolean) { viewModelScope.launch { container.settingsRepository.setRotationAmoledOnly(v) } }
    fun setRotationAutoFetchAmoled(v: Boolean) { viewModelScope.launch { container.settingsRepository.setRotationAutoFetchAmoled(v) } }
    fun setRotationTriggerMode(mode: RotationTriggerMode) {
        viewModelScope.launch { container.settingsRepository.setRotationTriggerMode(mode) }
    }
    fun setRotationPrefetchWifiCharging(v: Boolean) {
        viewModelScope.launch { container.settingsRepository.setRotationPrefetchWifiCharging(v) }
        if (v) {
            com.example.platform.scheduling.RotationScheduler.schedulePrefetch(getApplication(), enabled = true)
        } else {
            com.example.platform.scheduling.RotationScheduler.schedulePrefetch(getApplication(), enabled = false)
        }
    }
    fun setLiveDoubleTapRotate(v: Boolean) {
        viewModelScope.launch { container.settingsRepository.setLiveDoubleTapRotate(v) }
    }
    fun setLiveAutoRotate(enabled: Boolean, intervalMinutes: Long) {
        viewModelScope.launch { container.settingsRepository.setLiveAutoRotate(enabled, intervalMinutes) }
    }
    fun setOriginalBorder(mode: com.example.domain.policy.OriginalBorderMode, colorHex: Long) {
        viewModelScope.launch { container.settingsRepository.setOriginalBorder(mode, colorHex) }
    }


    fun saveProviderApiKey(
        provider: KeyedProviderType,
        rawKey: String,
        onProviderKeyChanged: (KeyedProviderType, Boolean) -> Unit = { _, _ -> },
    ) {
        val configured = container.providerApiKeyStore.setKey(provider, rawKey)
        container.discoveryRepository.resetCircuitBreaker(provider.providerId)
        onProviderKeyChanged(provider, !configured)
        container.messageBus.emit(
            if (configured) {
                "${provider.displayName} API key saved securely. Refreshing feeds…"
            } else {
                "${provider.displayName} API key removed. Integration disabled."
            },
        )
    }

    fun removeProviderApiKey(
        provider: KeyedProviderType,
        onProviderKeyChanged: (KeyedProviderType, Boolean) -> Unit = { _, _ -> },
    ) {
        container.providerApiKeyStore.removeKey(provider)
        container.discoveryRepository.resetCircuitBreaker(provider.providerId)
        onProviderKeyChanged(provider, true)
        container.messageBus.emit("${provider.displayName} API key removed. Integration disabled.")
    }

    fun clearCache() {
        viewModelScope.launch {
            val (cleared, cache, managed) = withContext(Dispatchers.IO) {
                val clearedBytes = container.libraryRepository.clearDisposableCache()
                Triple(
                    clearedBytes,
                    container.libraryRepository.computeCacheSizeBytes(),
                    container.libraryRepository.computeManagedStorageBytes(),
                )
            }
            _cacheBytes.value = cache
            _managedStorageBytes.value = managed
            container.messageBus.emit("Cleared ${formatBytes(cleared)} of disposable cache. Imports untouched.")
        }
    }

    fun refreshStorageStats() {
        viewModelScope.launch {
            val (cache, managed) = withContext(Dispatchers.IO) {
                container.libraryRepository.computeCacheSizeBytes() to
                    container.libraryRepository.computeManagedStorageBytes()
            }
            _cacheBytes.value = cache
            _managedStorageBytes.value = managed
        }
    }
}
