package com.example.app

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.KromaApplication
import com.example.core.database.BlockedUserEntity
import com.example.data.local.toDomain
import com.example.data.local.toEntity
import com.example.data.local.toWallpaper
import com.example.domain.model.AppSettings
import com.example.domain.model.CommunityPost
import com.example.domain.model.DownloadQuality
import com.example.domain.model.DownloadRecord
import com.example.domain.model.EditorParams
import com.example.domain.model.GridDensity
import com.example.domain.model.LiveWallpaperConfig
import com.example.domain.model.LiveWallpaperMode
import com.example.domain.model.LocalMedia
import com.example.domain.model.MediaType
import com.example.domain.model.ProviderIssue
import com.example.domain.model.ReportEntry
import com.example.domain.model.RotationInterval
import com.example.domain.model.RotationPlaylist
import com.example.domain.model.RotationSchedule
import com.example.domain.model.ThemeMode
import com.example.domain.model.UserCollection
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperCategory
import com.example.domain.model.WallpaperQuery
import com.example.domain.model.WallpaperTarget
import com.example.domain.policy.DiscoveryLogic
import com.example.domain.policy.RotationLogic
import com.example.domain.policy.WallpaperCropSpec
import com.example.platform.media.ImageEditorRenderer
import com.example.platform.media.ImportResult
import com.example.platform.media.MediaInspectorAndImporter
import com.example.platform.scheduling.RotationExecutionOutcome
import com.example.platform.scheduling.RotationScheduler
import com.example.platform.scheduling.WallpaperRotationWorker
import com.example.platform.wallpaper.ApplyWallpaperResult
import com.example.platform.widget.KromaWallpaperWidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class DiscoveryUiState(
    val dailyWallpaper: Wallpaper? = null,
    val featured: List<Wallpaper> = emptyList(),
    val latest: List<Wallpaper> = emptyList(),
    val spaceFeed: List<Wallpaper> = emptyList(),
    val isHomeLoading: Boolean = false,
    val homeIssues: List<ProviderIssue> = emptyList(),
    val exploreQuery: WallpaperQuery = WallpaperQuery(text = "landscape"),
    val exploreResults: List<Wallpaper> = emptyList(),
    val exploreHasMore: Boolean = false,
    val isExploreLoading: Boolean = false,
    val exploreIssues: List<ProviderIssue> = emptyList(),
    val selectedWallpaper: Wallpaper? = null,
    val downloadProgress: Int? = null,
    val statusMessage: String? = null,
    val cacheBytes: Long = 0L,
    val managedStorageBytes: Long = 0L,
    val communityPosts: List<CommunityPost> = emptyList(),
    val editingTarget: Pair<File, Wallpaper>? = null,
    val fitPreviewWallpaper: Wallpaper? = null,
    val isDownloadingFitPreview: Boolean = false,
    val fitPreviewError: String? = null,
    val isApplyingWallpaper: Boolean = false,
    val activeToast: String? = null,
)

class KromaMainViewModel(app: Application) : AndroidViewModel(app) {
    private val container = (app as KromaApplication).container

    val settings: StateFlow<AppSettings> = container.settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    val favoriteIds: StateFlow<Set<String>> = container.libraryRepository.favoriteIds
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    val favoriteWallpapers: StateFlow<List<Wallpaper>> = container.libraryRepository.favoriteWallpapers
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val localMedia: StateFlow<List<LocalMedia>> = container.libraryRepository.allLocalMedia
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val downloads: StateFlow<List<DownloadRecord>> = container.downloadManager.downloads
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val downloadedWallpapers: StateFlow<List<Wallpaper>> = container.database.wallpaperDao().observeAll()
        .map { list ->
            list.map { it.toDomain() }
                .filter { !it.localFilePath.isNullOrBlank() && it.mediaType == MediaType.IMAGE }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val collections: StateFlow<List<UserCollection>> = container.libraryRepository.collections
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val recentlyViewed: StateFlow<List<Wallpaper>> = container.libraryRepository.recentlyViewed
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val recentlyApplied: StateFlow<List<Wallpaper>> = container.libraryRepository.recentlyApplied
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val playlists: StateFlow<List<RotationPlaylist>> = container.database.playlistDao().observeAll()
        .map { list -> list.map { it.toDomain() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val schedule: StateFlow<RotationSchedule?> = container.database.playlistDao().observeSchedule()
        .map { it?.toDomain() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val community = CommunityController(
        app = app,
        scope = viewModelScope,
        communityRepository = container.communityRepository,
        mediaImporter = container.mediaImporter,
        onToast = ::toast,
    )

    val blockedUsers: StateFlow<List<BlockedUserEntity>> = community.blockedUsers
    val reports: StateFlow<List<ReportEntry>> = community.reports
    val isBackendConfigured: Boolean get() = community.isBackendConfigured
    val isCommunityUploadsEnabled: Boolean get() = community.isUploadsEnabled
    fun getUploadQuota() = community.getUploadQuota()

    private val _ui = MutableStateFlow(DiscoveryUiState())
    val ui: StateFlow<DiscoveryUiState> = _ui.asStateFlow()

    init {
        refreshStorageStats()
        loadHomeFeeds()
        runExploreSearch(reset = true)
    }

    fun completeOnboarding() {
        viewModelScope.launch { container.settingsRepository.setOnboardingCompleted(true) }
    }

    fun loadHomeFeeds() {
        viewModelScope.launch {
            _ui.update { it.copy(isHomeLoading = true, homeIssues = emptyList()) }
            val featuredPage = container.discoveryRepository.search(
                WallpaperQuery(text = "mountain landscape photography", page = 1, pageSize = 14),
            )
            val spacePage = container.discoveryRepository.search(
                WallpaperQuery(text = "nebula galaxy earth", providerFilter = "nasa", page = 1, pageSize = 12),
            )
            val latestPage = container.discoveryRepository.search(
                WallpaperQuery(text = "minimalist architecture nature", page = 1, pageSize = 14),
            )
            val combined = (featuredPage.items + latestPage.items + spacePage.items).distinctBy { it.id }
            val daily = DiscoveryLogic.selectWallpaperOfTheDay(combined)
            _ui.update {
                it.copy(
                    dailyWallpaper = daily,
                    featured = featuredPage.items,
                    spaceFeed = spacePage.items,
                    latest = latestPage.items,
                    isHomeLoading = false,
                    homeIssues = (featuredPage.errors + spacePage.errors).distinctBy { err -> err.providerId },
                )
            }
        }
    }

    fun updateExploreQuery(query: WallpaperQuery) {
        _ui.update { it.copy(exploreQuery = query) }
    }

    fun selectCategoryForExplore(cat: WallpaperCategory) {
        _ui.update {
            it.copy(
                exploreQuery = WallpaperQuery(
                    text = cat.query,
                    categoryId = cat.id,
                    providerFilter = cat.preferredProvider,
                    page = 1,
                ),
            )
        }
        runExploreSearch(reset = true)
    }

    fun selectColorForExplore(bucket: com.example.domain.policy.DominantColorBucket) {
        val colorQuery = when (bucket) {
            com.example.domain.policy.DominantColorBucket.OBSIDIAN -> "obsidian black dark minimalist amoled"
            com.example.domain.policy.DominantColorBucket.SILVER -> "minimal white silver mist monochrome"
            com.example.domain.policy.DominantColorBucket.EMERALD -> "emerald teal green forest aurora"
            com.example.domain.policy.DominantColorBucket.OCEAN -> "deep blue ocean nebula twilight"
            com.example.domain.policy.DominantColorBucket.VIOLET -> "violet purple lavender galaxy night"
            com.example.domain.policy.DominantColorBucket.CRIMSON -> "crimson red sunset magma mars"
            com.example.domain.policy.DominantColorBucket.AMBER -> "amber gold desert sunset warm"
        }
        _ui.update {
            it.copy(
                exploreQuery = WallpaperQuery(
                    text = colorQuery,
                    categoryId = null,
                    providerFilter = null,
                    dominantColor = null,
                    page = 1,
                ),
            )
        }
        runExploreSearch(reset = true)
    }

    fun runExploreSearch(reset: Boolean = true) {
        val q = _ui.value.exploreQuery.let { if (reset) it.copy(page = 1) else it.copy(page = it.page + 1) }
        viewModelScope.launch {
            _ui.update { it.copy(isExploreLoading = true, exploreQuery = q, exploreIssues = emptyList()) }
            val page = container.discoveryRepository.search(q)
            _ui.update { state ->
                state.copy(
                    exploreResults = if (reset) page.items else (state.exploreResults + page.items).distinctBy { it.id },
                    exploreHasMore = page.hasMore,
                    isExploreLoading = false,
                    exploreIssues = page.errors,
                )
            }
        }
    }

    fun openWallpaper(wallpaper: Wallpaper) {
        _ui.update { it.copy(selectedWallpaper = wallpaper, statusMessage = null, downloadProgress = null) }
        viewModelScope.launch {
            container.libraryRepository.recordViewed(wallpaper)
            val detailed = container.discoveryRepository.getDetails(wallpaper)
            _ui.update { state ->
                if (state.selectedWallpaper?.id == wallpaper.id) state.copy(selectedWallpaper = detailed) else state
            }
        }
    }

    fun openRandomWallpaper() {
        val pool = (_ui.value.featured + _ui.value.latest + _ui.value.spaceFeed + _ui.value.exploreResults).distinctBy { it.id }
        val chosen = pool.randomOrNull()
        if (chosen != null) openWallpaper(chosen)
        else toast("Load the feed or import a local wallpaper first.")
    }

    fun closeDetail() {
        _ui.update { it.copy(selectedWallpaper = null, statusMessage = null, downloadProgress = null) }
    }

    fun getSimilarWallpapers(target: Wallpaper): List<Wallpaper> {
        val pool = (_ui.value.featured + _ui.value.latest + _ui.value.spaceFeed + _ui.value.exploreResults).distinctBy { it.id }
        return DiscoveryLogic.findSimilar(target, pool)
    }

    fun toggleFavorite(wallpaper: Wallpaper) {
        viewModelScope.launch {
            container.libraryRepository.toggleFavorite(wallpaper)
        }
    }

    fun downloadSelectedWallpaper() {
        val wp = _ui.value.selectedWallpaper ?: return
        viewModelScope.launch {
            _ui.update { it.copy(downloadProgress = 10, statusMessage = "Downloading…") }
            val res = container.downloadManager.downloadWallpaper(
                wallpaper = wp,
                onCompleted = { file ->
                    container.notificationHelper.notifyDownloadCompleted(settings.value, wp.title)
                    _ui.update { s ->
                        s.copy(
                            selectedWallpaper = s.selectedWallpaper?.copy(localFilePath = file.absolutePath),
                            downloadProgress = null,
                            statusMessage = "Saved offline for fast apply & live playback.",
                        )
                    }
                    refreshStorageStats()
                },
                onFailed = { msg ->
                    container.notificationHelper.notifyDownloadFailed(settings.value, wp.title, msg)
                    _ui.update { it.copy(downloadProgress = null, statusMessage = msg) }
                },
            )
            if (res.isFailure) {
                _ui.update { it.copy(downloadProgress = null, statusMessage = res.exceptionOrNull()?.message ?: "Download failed.") }
            }
        }
    }

    fun openFitPreview(wallpaper: Wallpaper) {
        val hasLocal = wallpaper.localFilePath?.let { File(it).exists() } == true
        if (hasLocal) {
            _ui.update {
                it.copy(
                    fitPreviewWallpaper = wallpaper,
                    isDownloadingFitPreview = false,
                    fitPreviewError = null,
                    statusMessage = null,
                )
            }
            return
        }
        _ui.update {
            it.copy(
                fitPreviewWallpaper = wallpaper,
                isDownloadingFitPreview = true,
                fitPreviewError = null,
                statusMessage = "Downloading canonical full-resolution image…",
            )
        }
        viewModelScope.launch {
            val detailed = container.discoveryRepository.getDetails(wallpaper)
            val dl = container.downloadManager.downloadWallpaper(detailed)
            if (dl.isSuccess) {
                val file = dl.getOrThrow()
                val updated = detailed.copy(localFilePath = file.absolutePath)
                refreshStorageStats()
                _ui.update { state ->
                    if (state.fitPreviewWallpaper?.id == wallpaper.id) {
                        state.copy(
                            fitPreviewWallpaper = updated,
                            selectedWallpaper = if (state.selectedWallpaper?.id == wallpaper.id) updated else state.selectedWallpaper,
                            isDownloadingFitPreview = false,
                            fitPreviewError = null,
                            statusMessage = null,
                        )
                    } else {
                        state
                    }
                }
            } else {
                val msg = dl.exceptionOrNull()?.message ?: "Could not download full-resolution image."
                _ui.update { state ->
                    if (state.fitPreviewWallpaper?.id == wallpaper.id) {
                        state.copy(
                            isDownloadingFitPreview = false,
                            fitPreviewError = msg,
                            statusMessage = msg,
                            activeToast = msg,
                        )
                    } else {
                        state
                    }
                }
            }
        }
    }

    fun retryFitPreviewDownload() {
        val wp = _ui.value.fitPreviewWallpaper ?: return
        openFitPreview(wp)
    }

    fun closeFitPreview() {
        _ui.update {
            it.copy(
                fitPreviewWallpaper = null,
                isDownloadingFitPreview = false,
                fitPreviewError = null,
                isApplyingWallpaper = false,
            )
        }
    }

    fun getRealScreenSizePx(): Pair<Int, Int> = container.wallpaperApplyManager.getRealScreenSizePx()

    fun applySelectedStatic(target: WallpaperTarget, cropSpec: WallpaperCropSpec) {
        val wp = _ui.value.fitPreviewWallpaper ?: _ui.value.selectedWallpaper ?: return
        val localPath = wp.localFilePath
        val file = localPath?.let { File(it) }?.takeIf { it.exists() }
        if (file == null) {
            val msg = "Canonical full-resolution image is not downloaded yet. Retry download before applying."
            _ui.update {
                it.copy(
                    isApplyingWallpaper = false,
                    fitPreviewError = msg,
                    statusMessage = msg,
                    activeToast = msg,
                )
            }
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(isApplyingWallpaper = true, statusMessage = null, fitPreviewError = null) }
            when (val res = container.wallpaperApplyManager.applyStaticWallpaper(file, target, cropSpec = cropSpec)) {
                is ApplyWallpaperResult.Success -> {
                    val updatedWp = wp.copy(localFilePath = localPath)
                    container.libraryRepository.recordApplied(updatedWp, res.appliedTarget)
                    KromaWallpaperWidgetProvider.requestRefresh(getApplication(), wp.title, file.absolutePath)
                    _ui.update {
                        it.copy(
                            selectedWallpaper = if (it.selectedWallpaper?.id == wp.id) updatedWp else it.selectedWallpaper,
                            fitPreviewWallpaper = null,
                            isApplyingWallpaper = false,
                            statusMessage = res.message,
                            activeToast = res.message,
                        )
                    }
                }
                is ApplyWallpaperResult.Error -> _ui.update {
                    it.copy(
                        isApplyingWallpaper = false,
                        statusMessage = res.message,
                        activeToast = res.message,
                    )
                }
            }
        }
    }

    fun saveSelectedToGallery() {
        val wp = _ui.value.selectedWallpaper ?: return
        viewModelScope.launch {
            var localPath = wp.localFilePath
            if (localPath == null || !File(localPath).exists()) {
                val dl = container.downloadManager.downloadWallpaper(wp)
                localPath = dl.getOrNull()?.absolutePath
            }
            val file = localPath?.let { File(it) } ?: run {
                _ui.update { it.copy(statusMessage = "Download failed; cannot save to gallery.") }
                return@launch
            }
            val res = container.wallpaperApplyManager.exportToGallery(file, "${wp.title}.${file.extension}", wp.mimeType)
            _ui.update {
                it.copy(
                    statusMessage = if (res.isSuccess) "Saved to gallery (GPS metadata stripped on JPEG exports)."
                    else "Gallery export failed: ${res.exceptionOrNull()?.message}",
                )
            }
        }
    }

    fun shareSelected() {
        val wp = _ui.value.selectedWallpaper ?: return
        val localFile = wp.localFilePath?.takeIf { File(it).exists() }?.let { File(it) }
        if (localFile != null) {
            container.wallpaperApplyManager.shareFile(localFile, wp.mimeType, wp.license.attributionText)
        } else if (wp.sourcePageUri.isNotBlank()) {
            container.wallpaperApplyManager.shareText("${wp.title}\n${wp.license.attributionText}\n${wp.sourcePageUri}")
        }
    }

    fun prepareLiveWallpaper(config: LiveWallpaperConfig) {
        viewModelScope.launch {
            var updatedConfig = config
            if (config.mode == LiveWallpaperMode.VIDEO && config.posterPath.isBlank()) {
                val videoFile = File(config.mediaPath)
                if (videoFile.exists()) {
                    val posterFile = MediaInspectorAndImporter.posterFileFor(getApplication(), config.mediaPath.hashCode().toString())
                    if (MediaInspectorAndImporter.extractVideoPoster(videoFile, posterFile)) {
                        updatedConfig = config.copy(posterPath = posterFile.absolutePath)
                    }
                }
            }
            container.settingsRepository.saveLiveWallpaperConfig(updatedConfig)
            toast("Live wallpaper configured. Confirm in Android's system preview.")
        }
    }

    fun importLocalUris(uris: List<Uri>) {
        viewModelScope.launch {
            var imported = 0
            var rejected = 0
            var lastMsg = ""
            uris.forEach { uri ->
                when (val res = container.mediaImporter.importUri(uri)) {
                    is ImportResult.Success -> {
                        container.libraryRepository.saveLocalMedia(res.entity, res.dominantColorHex)
                        imported++
                        res.warning?.let { lastMsg = it }
                    }
                    is ImportResult.Rejected -> {
                        rejected++
                        lastMsg = res.reason
                    }
                }
            }
            refreshStorageStats()
            toast(
                when {
                    imported > 0 && rejected == 0 -> "Imported $imported item(s) privately." + if (lastMsg.isNotBlank()) " $lastMsg" else ""
                    imported > 0 -> "Imported $imported, skipped $rejected ($lastMsg)."
                    else -> lastMsg.ifBlank { "No items imported." }
                },
            )
        }
    }

    fun openEditorForWallpaper(wallpaper: Wallpaper) {
        viewModelScope.launch {
            var localPath = wallpaper.localFilePath
            if (localPath == null || !File(localPath).exists()) {
                val dl = container.downloadManager.downloadWallpaper(wallpaper)
                localPath = dl.getOrNull()?.absolutePath
            }
            val file = localPath?.let { File(it) } ?: run {
                toast("Download image first to open the editor.")
                return@launch
            }
            _ui.update { it.copy(editingTarget = file to wallpaper) }
        }
    }

    fun closeEditor() {
        _ui.update { it.copy(editingTarget = null) }
    }

    fun exportEdit(params: EditorParams) {
        val (srcFile, wp) = _ui.value.editingTarget ?: return
        viewModelScope.launch {
            val res = ImageEditorRenderer.exportToNewLocalFile(
                context = getApplication(),
                sourceFile = srcFile,
                params = params,
                title = wp.title,
                originalAttribution = wp.license.attributionText,
                originalSourcePage = wp.sourcePageUri,
                applyManager = container.wallpaperApplyManager,
            )
            if (res.isSuccess) {
                val entity = res.getOrThrow()
                container.libraryRepository.saveLocalMedia(entity)
                refreshStorageStats()
                _ui.update { it.copy(editingTarget = null, activeToast = "Saved edited copy to Library (original untouched).") }
            } else {
                toast("Export failed: ${res.exceptionOrNull()?.message}")
            }
        }
    }

    fun removeDownload(record: DownloadRecord) {
        viewModelScope.launch {
            container.downloadManager.removeDownload(record, deleteFile = true)
            refreshStorageStats()
        }
    }

    fun deleteLocalMedia(item: LocalMedia) {
        viewModelScope.launch {
            container.libraryRepository.deleteLocalMedia(item.id, deleteManagedFile = true)
            refreshStorageStats()
        }
    }

    fun createCollection(name: String, desc: String) {
        viewModelScope.launch { container.libraryRepository.createCollection(name, desc) }
    }

    fun deleteCollection(id: String) {
        viewModelScope.launch { container.libraryRepository.deleteCollection(id) }
    }

    fun addSelectedToCollection(collectionId: String) {
        val wp = _ui.value.selectedWallpaper ?: return
        viewModelScope.launch {
            container.libraryRepository.addToCollection(collectionId, listOf(wp.id))
            _ui.update { it.copy(statusMessage = "Added to collection.") }
        }
    }

    fun exportCollectionsJson() {
        viewModelScope.launch {
            val file = container.libraryRepository.exportCollectionsMetadataJson(collections.value, favoriteIds.value)
            toast("Backup exported to ${file.name}")
        }
    }

    fun exportCollectionsToUri(uri: Uri) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val json = container.libraryRepository.buildBackupJsonString(collections.value, favoriteIds.value)
                    getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    } ?: error("Could not open backup destination.")
                }
            }
            if (res.isSuccess) {
                toast("Library backup JSON saved.")
            } else {
                toast("Backup export failed: ${res.exceptionOrNull()?.message}")
            }
        }
    }

    fun restoreCollectionsFromUri(uri: Uri) {
        viewModelScope.launch {
            val readRes = withContext(Dispatchers.IO) {
                runCatching {
                    getApplication<Application>().contentResolver.openInputStream(uri)?.use { input ->
                        input.bufferedReader(Charsets.UTF_8).readText()
                    } ?: error("Could not read selected backup file.")
                }
            }
            val json = readRes.getOrElse { err ->
                toast("Restore failed: ${err.message}")
                return@launch
            }
            val restoreRes = container.libraryRepository.importCollectionsMetadataJson(json)
            if (restoreRes.isSuccess) {
                val summary = restoreRes.getOrThrow()
                val missingNote = if (summary.missingMediaIds.isNotEmpty()) {
                    " Skipped ${summary.missingMediaIds.size} missing media reference(s) (metadata-only backup)."
                } else {
                    ""
                }
                toast("Restored ${summary.collectionsRestored} collection(s), ${summary.itemsLinked} link(s), ${summary.favoritesRestored} favorite(s).$missingNote")
            } else {
                toast("Invalid backup JSON: ${restoreRes.exceptionOrNull()?.message}")
            }
        }
    }

    fun deletePlaylist(playlistId: String) {
        viewModelScope.launch {
            container.database.playlistDao().deleteById(playlistId)
            val currentSchedule = schedule.value
            if (currentSchedule?.playlistId == playlistId) {
                val fallback = playlists.value.firstOrNull { it.id != playlistId }
                val updated = if (fallback != null) {
                    currentSchedule.copy(playlistId = fallback.id)
                } else {
                    currentSchedule.copy(enabled = false, paused = false, nextApproximateRunAt = null)
                }
                container.database.playlistDao().upsertSchedule(updated.toEntity())
                RotationScheduler.scheduleOrUpdate(getApplication(), updated)
            }
            toast("Playlist deleted.")
        }
    }

    fun savePlaylistAndSchedule(playlist: RotationPlaylist, schedule: RotationSchedule) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val computedSchedule = schedule.copy(
                nextApproximateRunAt = if (schedule.enabled && !schedule.paused) {
                    RotationLogic.calculateNextRunAt(
                        nowMs = now,
                        interval = schedule.interval,
                        windowStartHour = schedule.scheduleWindowStartHour,
                        windowEndHour = schedule.scheduleWindowEndHour,
                    )
                } else {
                    null
                },
            )
            container.database.playlistDao().upsert(playlist.toEntity())
            container.database.playlistDao().upsertSchedule(computedSchedule.toEntity())
            RotationScheduler.scheduleOrUpdate(getApplication(), computedSchedule)
            toast(
                if (computedSchedule.enabled) {
                    val modeLabel = if (settings.value.rotationAmoledOnly) "AMOLED " else ""
                    "${modeLabel}auto-rotation scheduled (${computedSchedule.interval.label}, approx.)."
                } else {
                    "Auto-rotation disabled."
                },
            )
        }
    }

    fun quickSetAmoledRotation(enabled: Boolean, interval: RotationInterval) {
        val currentSchedule = schedule.value
        val existingPlaylist = playlists.value.firstOrNull()
        val localPool = (downloadedWallpapers.value +
            localMedia.value.filter { it.managedFilePath != null && it.mediaType == MediaType.IMAGE }.map { it.toWallpaper() })
            .distinctBy { it.id }
            .filter { !settings.value.rotationAmoledOnly || RotationLogic.isAmoledCandidate(it) }
            .map { it.id }

        val playlist = (existingPlaylist ?: RotationPlaylist(
            id = "default_rotation",
            title = "AMOLED Rotation",
            isShuffle = true,
            itemIds = localPool,
            excludedIds = emptySet(),
            createdAt = System.currentTimeMillis(),
        )).copy(itemIds = if (localPool.isNotEmpty()) localPool else existingPlaylist?.itemIds.orEmpty())

        val nextSchedule = (currentSchedule ?: RotationSchedule(
            playlistId = playlist.id,
            enabled = enabled,
            paused = false,
            target = settings.value.preferredTarget,
            interval = interval,
            wifiOnlyDownloads = settings.value.wifiOnlyDownloads,
            batterySavingOnly = true,
            chargingOnly = false,
            avoidRecentCount = 3,
            recentAppliedIds = emptyList(),
            lastAppliedId = null,
            lastAppliedAt = null,
            nextApproximateRunAt = null,
        )).copy(
            playlistId = playlist.id,
            enabled = enabled,
            paused = false,
            interval = interval,
        )
        savePlaylistAndSchedule(playlist, nextSchedule)
    }

    fun toggleRotationPause() {
        val current = schedule.value ?: return
        val next = current.copy(
            paused = !current.paused,
            nextApproximateRunAt = if (!current.paused) null else RotationLogic.calculateNextRunAt(
                nowMs = System.currentTimeMillis(),
                interval = current.interval,
                windowStartHour = current.scheduleWindowStartHour,
                windowEndHour = current.scheduleWindowEndHour,
            ),
        )
        viewModelScope.launch {
            container.database.playlistDao().upsertSchedule(next.toEntity())
            RotationScheduler.scheduleOrUpdate(getApplication(), next)
            toast(if (next.paused) "Auto-rotation paused." else "Auto-rotation resumed.")
        }
    }

    fun advanceRotationNow() {
        viewModelScope.launch {
            val executor = WallpaperRotationWorker.createExecutor(getApplication())
            when (val outcome = executor.execute(ignoreScheduleWindow = true)) {
                is RotationExecutionOutcome.Applied -> {
                    refreshStorageStats()
                    toast("Rotated to \"${outcome.title}\".")
                }
                is RotationExecutionOutcome.Skipped -> toast(outcome.reason)
                is RotationExecutionOutcome.RetryLater -> toast(outcome.reason)
            }
        }
    }

    fun submitReport(targetId: String, targetType: String, reason: String, details: String) {
        community.submitReport(targetId, targetType, reason, details)
    }

    fun unblockUser(userId: String) {
        community.unblockUser(userId)
    }

    fun acceptTerms() {
        viewModelScope.launch { container.settingsRepository.setTermsAcceptedVersion("1.0") }
    }

    // Settings updates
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

    fun clearCache() {
        val cleared = container.libraryRepository.clearDisposableCache()
        refreshStorageStats()
        toast("Cleared ${com.example.domain.model.formatBytes(cleared)} of disposable cache. Imports untouched.")
    }

    fun refreshStorageStats() {
        _ui.update {
            it.copy(
                cacheBytes = container.libraryRepository.computeCacheSizeBytes(),
                managedStorageBytes = container.libraryRepository.computeManagedStorageBytes(),
            )
        }
    }

    fun clearToast() {
        _ui.update { it.copy(activeToast = null) }
    }

    private fun toast(msg: String) {
        _ui.update { it.copy(activeToast = msg) }
    }
}
