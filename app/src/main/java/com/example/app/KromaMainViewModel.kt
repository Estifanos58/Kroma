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
import com.example.data.repository.KeyedProviderType
import com.example.data.repository.ProviderApiKeysStatus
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
import com.example.domain.model.ScreenWallpaperState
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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class CollectionRotationPlan(
    val playlist: RotationPlaylist,
    val schedule: RotationSchedule,
    val offlineReadyCount: Int,
    val onlineOnlyCount: Int,
    val shouldDisableAmoledOnly: Boolean,
)

object CollectionRotationPlanner {
    fun playlistIdFor(collectionId: String): String = "col_$collectionId"

    fun playlistIdForSlot(collectionId: String, slotId: Int): String =
        RotationScheduler.slotPlaylistId(playlistIdFor(collectionId), slotId)

    fun buildPlan(
        collection: UserCollection,
        items: List<Wallpaper>,
        existingPlaylist: RotationPlaylist?,
        existingSchedule: RotationSchedule?,
        defaultTarget: WallpaperTarget,
        defaultWifiOnly: Boolean,
        currentAmoledOnly: Boolean,
        distinctHomeAndLock: Boolean? = null,
        nowMs: Long = System.currentTimeMillis(),
        fileExists: (String) -> Boolean = { path -> File(path).exists() },
        slotId: Int? = null,
    ): CollectionRotationPlan {
        val imageItems = items.filter { it.mediaType == MediaType.IMAGE }.distinctBy { it.id }
        val offlineReadyCount = imageItems.count { wp ->
            val p = wp.localFilePath
            !p.isNullOrBlank() && fileExists(p)
        }
        val onlineOnlyCount = imageItems.size - offlineReadyCount
        val hasNonAmoled = imageItems.any { !RotationLogic.isAmoledCandidate(it) }
        val playlistId = if (slotId != null) playlistIdForSlot(collection.id, slotId) else playlistIdFor(collection.id)

        val playlist = RotationPlaylist(
            id = playlistId,
            title = collection.name.ifBlank { "Collection Rotation" },
            isShuffle = existingPlaylist?.isShuffle ?: false,
            itemIds = imageItems.map { it.id },
            excludedIds = existingPlaylist?.excludedIds?.filter { id -> imageItems.any { it.id == id } }?.toSet() ?: emptySet(),
            createdAt = existingPlaylist?.createdAt ?: nowMs,
        )

        val resolvedDistinct = if (slotId != null) {
            false
        } else {
            distinctHomeAndLock ?: existingSchedule?.distinctHomeAndLock ?: false
        }
        val resolvedTarget = if (slotId != null) {
            if (slotId == RotationScheduler.SLOT_LOCK) WallpaperTarget.LOCK else WallpaperTarget.HOME
        } else if (resolvedDistinct) {
            WallpaperTarget.BOTH
        } else {
            existingSchedule?.target ?: defaultTarget
        }

        val nextSchedule = (existingSchedule ?: RotationSchedule(
            playlistId = playlistId,
            enabled = false,
            paused = false,
            target = resolvedTarget,
            interval = RotationInterval.DAILY,
            wifiOnlyDownloads = defaultWifiOnly,
            batterySavingOnly = true,
            chargingOnly = false,
            avoidRecentCount = if (resolvedDistinct) 4 else 3,
            recentAppliedIds = emptyList(),
            lastAppliedId = null,
            lastAppliedAt = null,
            nextApproximateRunAt = null,
        )).copy(
            playlistId = playlistId,
            target = resolvedTarget,
            distinctHomeAndLock = resolvedDistinct,
            avoidRecentCount = if (resolvedDistinct) (existingSchedule?.avoidRecentCount ?: 4).coerceAtLeast(2) else existingSchedule?.avoidRecentCount ?: 3,
            paused = false,
        )

        return CollectionRotationPlan(
            playlist = playlist,
            schedule = nextSchedule,
            offlineReadyCount = offlineReadyCount,
            onlineOnlyCount = onlineOnlyCount,
            shouldDisableAmoledOnly = currentAmoledOnly && hasNonAmoled,
        )
    }
}

data class DiscoveryUiState(
    val dailyWallpaper: Wallpaper? = null,
    val featured: List<Wallpaper> = emptyList(),
    val latest: List<Wallpaper> = emptyList(),
    val spaceFeed: List<Wallpaper> = emptyList(),
    val isHomeLoading: Boolean = false,
    val isShowingCachedHome: Boolean = false,
    val homeIssues: List<ProviderIssue> = emptyList(),
    val exploreQuery: WallpaperQuery = WallpaperQuery(text = "landscape"),
    val exploreResults: List<Wallpaper> = emptyList(),
    val exploreHasMore: Boolean = false,
    val isExploreLoading: Boolean = false,
    val hasLoadedExplore: Boolean = false,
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
    val openCollectionId: String? = null,
    val isDownloadingCollection: Boolean = false,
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

    val homeSchedule: StateFlow<RotationSchedule?> = container.database.playlistDao().observeScheduleById(RotationScheduler.SLOT_HOME)
        .map { it?.toDomain() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val lockSchedule: StateFlow<RotationSchedule?> = container.database.playlistDao().observeScheduleById(RotationScheduler.SLOT_LOCK)
        .map { it?.toDomain() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val schedule: StateFlow<RotationSchedule?> = homeSchedule

    val homeWallpaperState: StateFlow<ScreenWallpaperState> = container.libraryRepository.homeWallpaperState
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ScreenWallpaperState(WallpaperTarget.HOME))

    val lockWallpaperState: StateFlow<ScreenWallpaperState> = container.libraryRepository.lockWallpaperState
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ScreenWallpaperState(WallpaperTarget.LOCK))

    val allKnownWallpapers: StateFlow<List<Wallpaper>> = combine(
        container.libraryRepository.allWallpapers,
        localMedia,
    ) { dbWallpapers, locals ->
        (locals.map { it.toWallpaper() } + dbWallpapers).distinctBy { it.id }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val community = CommunityController(
        app = app,
        scope = viewModelScope,
        communityRepository = container.communityRepository,
        mediaImporter = container.mediaImporter,
        onToast = ::toast,
    )

    val blockedUsers: StateFlow<List<BlockedUserEntity>> = community.blockedUsers
    val reports: StateFlow<List<ReportEntry>> = community.reports
    val providerKeysStatus: StateFlow<ProviderApiKeysStatus> = container.providerApiKeyStore.statusFlow
    val isBackendConfigured: Boolean get() = community.isBackendConfigured
    val isCommunityUploadsEnabled: Boolean get() = community.isUploadsEnabled
    fun getUploadQuota() = community.getUploadQuota()

    private val _ui = MutableStateFlow(DiscoveryUiState())
    val ui: StateFlow<DiscoveryUiState> = _ui.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val openCollectionMedia: StateFlow<List<Wallpaper>> = _ui
        .map { it.openCollectionId }
        .distinctUntilChanged()
        .flatMapLatest { id ->
            if (id.isNullOrBlank()) flowOf(emptyList())
            else container.libraryRepository.observeCollectionMedia(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private var homeLoadJob: Job? = null
    private var exploreLoadJob: Job? = null

    init {
        refreshStorageStats()
        loadHomeFeeds(forceRetry = false)
    }

    fun completeOnboarding() {
        viewModelScope.launch { container.settingsRepository.setOnboardingCompleted(true) }
    }

    fun retryHomeFeed(providerId: String? = null) {
        container.discoveryRepository.resetCircuitBreaker(providerId)
        loadHomeFeeds(forceRetry = true)
    }

    fun loadHomeFeeds(forceRetry: Boolean = false) {
        if (!forceRetry && homeLoadJob?.isActive == true) return
        homeLoadJob?.cancel()
        homeLoadJob = viewModelScope.launch {
            val current = _ui.value
            val hadContent = current.featured.isNotEmpty() || current.latest.isNotEmpty() || current.spaceFeed.isNotEmpty()
            _ui.update { it.copy(isHomeLoading = true, homeIssues = if (forceRetry) emptyList() else it.homeIssues) }

            if (!hadContent) {
                val cached = container.discoveryRepository.getCachedWallpapers(limit = 36)
                if (cached.isNotEmpty()) {
                    val cachedSpace = cached.filter { it.providerId == "nasa" }.take(12)
                    val cachedNonSpace = cached.filter { it.providerId != "nasa" }
                    val cachedFeatured = cachedNonSpace.take(14).ifEmpty { cached.take(14) }
                    val cachedLatest = cachedNonSpace.drop(14).take(14).ifEmpty { cached.take(14) }
                    _ui.update { state ->
                        if (state.featured.isEmpty() && state.latest.isEmpty() && state.spaceFeed.isEmpty()) {
                            state.copy(
                                dailyWallpaper = DiscoveryLogic.selectWallpaperOfTheDay(cached),
                                featured = cachedFeatured,
                                spaceFeed = cachedSpace,
                                latest = cachedLatest,
                                isShowingCachedHome = true,
                            )
                        } else {
                            state
                        }
                    }
                }
            }

            val featuredDeferred = async {
                container.discoveryRepository.search(
                    WallpaperQuery(text = "mountain landscape photography", page = 1, pageSize = 14),
                    forceRetry = forceRetry,
                )
            }
            val spaceDeferred = async {
                container.discoveryRepository.search(
                    WallpaperQuery(text = "nebula galaxy earth", providerFilter = "nasa", page = 1, pageSize = 12),
                    forceRetry = forceRetry,
                )
            }
            val latestDeferred = async {
                container.discoveryRepository.search(
                    WallpaperQuery(text = "minimalist architecture nature", page = 1, pageSize = 14),
                    forceRetry = forceRetry,
                )
            }

            val featuredPage = featuredDeferred.await()
            val spacePage = spaceDeferred.await()
            val latestPage = latestDeferred.await()

            val freshTotal = featuredPage.items.size + spacePage.items.size + latestPage.items.size
            val allErrors = (featuredPage.errors + spacePage.errors + latestPage.errors)
                .distinctBy { err -> err.providerId }
                .let { errs ->
                    if (freshTotal > 0) errs.map { it.copy(isOffline = false) } else errs
                }

            _ui.update { prev ->
                val nextFeatured = featuredPage.items.ifEmpty { prev.featured }
                val nextSpace = spacePage.items.ifEmpty { prev.spaceFeed }
                val nextLatest = latestPage.items.ifEmpty { prev.latest }
                val combined = (nextFeatured + nextLatest + nextSpace).distinctBy { it.id }
                val daily = if (freshTotal > 0) {
                    DiscoveryLogic.selectWallpaperOfTheDay(
                        (featuredPage.items + latestPage.items + spacePage.items).distinctBy { it.id },
                    )
                } else {
                    prev.dailyWallpaper ?: DiscoveryLogic.selectWallpaperOfTheDay(combined)
                }
                prev.copy(
                    dailyWallpaper = daily,
                    featured = nextFeatured,
                    spaceFeed = nextSpace,
                    latest = nextLatest,
                    isHomeLoading = false,
                    isShowingCachedHome = freshTotal == 0 && combined.isNotEmpty(),
                    homeIssues = allErrors,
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

    fun ensureExploreLoaded() {
        val state = _ui.value
        if (!state.hasLoadedExplore && state.exploreResults.isEmpty() && !state.isExploreLoading) {
            runExploreSearch(reset = true, forceRetry = false)
        }
    }

    fun runExploreSearch(reset: Boolean = true, forceRetry: Boolean = false) {
        val q = _ui.value.exploreQuery.let { if (reset) it.copy(page = 1) else it.copy(page = it.page + 1) }
        exploreLoadJob?.cancel()
        exploreLoadJob = viewModelScope.launch {
            _ui.update {
                it.copy(
                    isExploreLoading = true,
                    hasLoadedExplore = true,
                    exploreQuery = q,
                    exploreIssues = if (reset) emptyList() else it.exploreIssues,
                )
            }
            val page = container.discoveryRepository.search(q, forceRetry = forceRetry)
            _ui.update { state ->
                val nextResults = when {
                    reset && page.items.isNotEmpty() -> page.items
                    reset && page.errors.isNotEmpty() -> state.exploreResults
                    reset -> emptyList()
                    else -> (state.exploreResults + page.items).distinctBy { it.id }
                }
                state.copy(
                    exploreResults = nextResults,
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
            val res = container.wallpaperApplyManager.exportToGalleryDetailed(file, "${wp.title}.${file.extension}", wp.mimeType)
            _ui.update {
                it.copy(
                    statusMessage = if (res.isSuccess) {
                        val info = res.getOrThrow()
                        when {
                            info.isJpeg && info.gpsStrippedVerified -> "Saved to gallery (GPS EXIF removal verified)."
                            info.isJpeg -> "Saved to gallery (GPS EXIF could not be verified as removed)."
                            else -> "Saved to gallery."
                        }
                    } else {
                        "Gallery export failed: ${res.exceptionOrNull()?.message}"
                    },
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

    fun openCollection(collectionId: String) {
        _ui.update { it.copy(openCollectionId = collectionId) }
    }

    fun closeCollection() {
        _ui.update { it.copy(openCollectionId = null) }
    }

    fun deleteCollection(id: String) {
        viewModelScope.launch {
            container.libraryRepository.deleteCollection(id)
            if (_ui.value.openCollectionId == id) {
                _ui.update { it.copy(openCollectionId = null) }
            }
            val linkedPlaylistId = CollectionRotationPlanner.playlistIdFor(id)
            if (playlists.value.any { it.id == linkedPlaylistId }) {
                deletePlaylist(linkedPlaylistId)
            }
        }
    }

    fun addSelectedToCollection(collectionId: String) {
        val wp = _ui.value.selectedWallpaper ?: return
        viewModelScope.launch {
            container.libraryRepository.addWallpapersToCollection(collectionId, listOf(wp))
            _ui.update { it.copy(statusMessage = "Added to collection.", activeToast = "Added \"${wp.title}\" to collection.") }
        }
    }

    fun addWallpapersToCollection(collectionId: String, wallpapers: List<Wallpaper>) {
        if (wallpapers.isEmpty()) return
        viewModelScope.launch {
            container.libraryRepository.addWallpapersToCollection(collectionId, wallpapers)
            toast("Added ${wallpapers.size} wallpaper(s) to collection.")
        }
    }

    fun removeFromCollection(collectionId: String, mediaId: String) {
        viewModelScope.launch {
            container.libraryRepository.removeFromCollection(collectionId, mediaId)
            toast("Removed from collection.")
        }
    }

    fun downloadCollectionForOffline(collectionId: String) {
        if (_ui.value.isDownloadingCollection) return
        viewModelScope.launch {
            _ui.update { it.copy(isDownloadingCollection = true) }
            try {
                val items = container.libraryRepository.observeCollectionMedia(collectionId).first()
                val pending = items.filter {
                    it.mediaType == MediaType.IMAGE &&
                        (it.localFilePath.isNullOrBlank() || !File(it.localFilePath).exists())
                }
                if (pending.isEmpty()) {
                    toast("All collection images are already ready offline.")
                    return@launch
                }
                var downloaded = 0
                var failed = 0
                pending.forEach { wp ->
                    val detailed = container.discoveryRepository.getDetails(wp)
                    val res = container.downloadManager.downloadWallpaper(detailed)
                    if (res.isSuccess) downloaded++ else failed++
                }
                refreshStorageStats()
                val msg = when {
                    failed == 0 -> "Downloaded $downloaded wallpaper(s) for offline & auto-rotation."
                    downloaded > 0 -> "Downloaded $downloaded wallpaper(s); $failed failed."
                    else -> "Could not download collection wallpapers ($failed failed)."
                }
                toast(msg)
            } finally {
                _ui.update { it.copy(isDownloadingCollection = false) }
            }
        }
    }

    fun prepareCollectionForRotation(
        collection: UserCollection,
        distinctHomeAndLock: Boolean? = null,
        slotId: Int = RotationScheduler.SLOT_HOME,
    ) {
        viewModelScope.launch {
            val items = container.libraryRepository.observeCollectionMedia(collection.id).first()
            val legacyPlaylistId = CollectionRotationPlanner.playlistIdFor(collection.id)
            val now = System.currentTimeMillis()

            if (distinctHomeAndLock == true) {
                val homePlaylistId = CollectionRotationPlanner.playlistIdForSlot(collection.id, RotationScheduler.SLOT_HOME)
                val lockPlaylistId = CollectionRotationPlanner.playlistIdForSlot(collection.id, RotationScheduler.SLOT_LOCK)
                val existingHomePlaylist = container.database.playlistDao().getById(homePlaylistId)?.toDomain()
                    ?: container.database.playlistDao().getById(legacyPlaylistId)?.toDomain()
                val existingLockPlaylist = container.database.playlistDao().getById(lockPlaylistId)?.toDomain()
                    ?: container.database.playlistDao().getById(legacyPlaylistId)?.toDomain()
                val existingHome = container.database.playlistDao().getScheduleById(RotationScheduler.SLOT_HOME)?.toDomain()
                val existingLock = container.database.playlistDao().getScheduleById(RotationScheduler.SLOT_LOCK)?.toDomain()
                val homePlan = CollectionRotationPlanner.buildPlan(
                    collection = collection,
                    items = items,
                    existingPlaylist = existingHomePlaylist,
                    existingSchedule = existingHome,
                    defaultTarget = WallpaperTarget.HOME,
                    defaultWifiOnly = settings.value.wifiOnlyDownloads,
                    currentAmoledOnly = settings.value.rotationAmoledOnly,
                    distinctHomeAndLock = false,
                    nowMs = now,
                    slotId = RotationScheduler.SLOT_HOME,
                )
                val lockPlan = CollectionRotationPlanner.buildPlan(
                    collection = collection,
                    items = items,
                    existingPlaylist = existingLockPlaylist,
                    existingSchedule = existingLock,
                    defaultTarget = WallpaperTarget.LOCK,
                    defaultWifiOnly = settings.value.wifiOnlyDownloads,
                    currentAmoledOnly = settings.value.rotationAmoledOnly,
                    distinctHomeAndLock = false,
                    nowMs = now,
                    slotId = RotationScheduler.SLOT_LOCK,
                )
                if (homePlan.shouldDisableAmoledOnly) {
                    container.settingsRepository.setRotationAmoledOnly(false)
                }
                val nextHome = homePlan.schedule.copy(
                    slotId = RotationScheduler.SLOT_HOME,
                    playlistId = homePlan.playlist.id,
                    target = WallpaperTarget.HOME,
                    distinctHomeAndLock = false,
                )
                val nextLock = lockPlan.schedule.copy(
                    slotId = RotationScheduler.SLOT_LOCK,
                    playlistId = lockPlan.playlist.id,
                    target = WallpaperTarget.LOCK,
                    distinctHomeAndLock = false,
                )
                container.database.playlistDao().upsert(homePlan.playlist.toEntity())
                container.database.playlistDao().upsert(lockPlan.playlist.toEntity())
                container.database.playlistDao().upsertSchedule(nextHome.toEntity(RotationScheduler.SLOT_HOME))
                container.database.playlistDao().upsertSchedule(nextLock.toEntity(RotationScheduler.SLOT_LOCK))
                if (nextHome.enabled && !nextHome.paused) {
                    RotationScheduler.scheduleOrUpdate(getApplication(), nextHome, RotationScheduler.SLOT_HOME, nowMs = now)
                }
                if (nextLock.enabled && !nextLock.paused) {
                    RotationScheduler.scheduleOrUpdate(getApplication(), nextLock, RotationScheduler.SLOT_LOCK, nowMs = now)
                }
                val note = buildString {
                    append("Loaded \"${collection.name}\" into separate Home & Lock schedules")
                    if (homePlan.playlist.itemIds.isEmpty()) {
                        append(" (empty album — add images first).")
                    } else {
                        append(" (${homePlan.offlineReadyCount} ready offline")
                        if (homePlan.onlineOnlyCount > 0) append(", ${homePlan.onlineOnlyCount} online-only")
                        append("). Save each screen to start its own timer.")
                    }
                    if (homePlan.shouldDisableAmoledOnly) {
                        append(" Turned off AMOLED-only filter to include all items.")
                    }
                }
                toast(note)
                return@launch
            }

            val slotPlaylistId = CollectionRotationPlanner.playlistIdForSlot(collection.id, slotId)
            val existingPlaylist = container.database.playlistDao().getById(slotPlaylistId)?.toDomain()
                ?: container.database.playlistDao().getById(legacyPlaylistId)?.toDomain()
            val existingSchedule = container.database.playlistDao().getScheduleById(slotId)?.toDomain()
            val slotDefaultTarget = if (slotId == RotationScheduler.SLOT_LOCK) WallpaperTarget.LOCK else WallpaperTarget.HOME
            val plan = CollectionRotationPlanner.buildPlan(
                collection = collection,
                items = items,
                existingPlaylist = existingPlaylist,
                existingSchedule = existingSchedule,
                defaultTarget = slotDefaultTarget,
                defaultWifiOnly = settings.value.wifiOnlyDownloads,
                currentAmoledOnly = settings.value.rotationAmoledOnly,
                distinctHomeAndLock = false,
                nowMs = now,
                slotId = slotId,
            )
            if (plan.shouldDisableAmoledOnly) {
                container.settingsRepository.setRotationAmoledOnly(false)
            }
            val computedSchedule = plan.schedule.copy(
                slotId = slotId,
                playlistId = plan.playlist.id,
                target = slotDefaultTarget,
                distinctHomeAndLock = false,
            )
            container.database.playlistDao().upsert(plan.playlist.toEntity())
            container.database.playlistDao().upsertSchedule(computedSchedule.toEntity(slotId))
            if (computedSchedule.enabled && !computedSchedule.paused) {
                RotationScheduler.scheduleOrUpdate(getApplication(), computedSchedule, slotId = slotId, nowMs = now)
            }
            val screenLabel = if (slotId == RotationScheduler.SLOT_LOCK) "Lock screen" else "Home screen"
            val note = buildString {
                append("Loaded \"${collection.name}\" for $screenLabel")
                if (plan.playlist.itemIds.isEmpty()) {
                    append(" (empty album — add images first).")
                } else {
                    append(" (${plan.offlineReadyCount} ready offline")
                    if (plan.onlineOnlyCount > 0) append(", ${plan.onlineOnlyCount} online-only")
                    append(").")
                }
                if (plan.shouldDisableAmoledOnly) {
                    append(" Turned off AMOLED-only filter to include all items.")
                }
            }
            toast(note)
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
            val fallback = playlists.value.firstOrNull { it.id != playlistId }
            listOf(RotationScheduler.SLOT_HOME to homeSchedule.value, RotationScheduler.SLOT_LOCK to lockSchedule.value)
                .forEach { (slotId, currentSchedule) ->
                    if (currentSchedule?.playlistId == playlistId) {
                        val updated = if (fallback != null) {
                            currentSchedule.copy(playlistId = fallback.id, slotId = slotId)
                        } else {
                            currentSchedule.copy(enabled = false, paused = false, nextApproximateRunAt = null, slotId = slotId)
                        }
                        container.database.playlistDao().upsertSchedule(updated.toEntity(slotId))
                        RotationScheduler.scheduleOrUpdate(getApplication(), updated, slotId = slotId)
                    }
                }
            toast("Playlist deleted.")
        }
    }

    fun savePlaylistAndSchedule(
        playlist: RotationPlaylist,
        schedule: RotationSchedule,
        slotId: Int = schedule.slotId,
    ) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val otherSlotId = if (slotId == RotationScheduler.SLOT_LOCK) RotationScheduler.SLOT_HOME else RotationScheduler.SLOT_LOCK
            val previous = container.database.playlistDao().getScheduleById(slotId)?.toDomain()
            val otherSchedule = container.database.playlistDao().getScheduleById(otherSlotId)?.toDomain()
            val ownerSlot = RotationScheduler.ownerSlotForPlaylistId(playlist.id)
            val mustIsolatePlaylist = otherSchedule?.playlistId == playlist.id || ownerSlot == otherSlotId
            val isolatedPlaylist = if (mustIsolatePlaylist) {
                playlist.copy(id = RotationScheduler.slotPlaylistId(playlist.id, slotId))
            } else {
                playlist
            }
            val slotTarget = if (slotId == RotationScheduler.SLOT_LOCK) WallpaperTarget.LOCK else WallpaperTarget.HOME
            val incomingNormalized = schedule.copy(
                slotId = slotId,
                playlistId = isolatedPlaylist.id,
                target = slotTarget,
                distinctHomeAndLock = false,
            )
            val computedSchedule = RotationLogic.resolveScheduleForSave(
                previous = previous,
                incoming = incomingNormalized,
                nowMs = now,
            )
            container.database.playlistDao().upsert(isolatedPlaylist.toEntity())
            container.database.playlistDao().upsertSchedule(computedSchedule.toEntity(slotId))
            RotationScheduler.scheduleOrUpdate(getApplication(), computedSchedule, slotId = slotId, nowMs = now)
            val screenLabel = if (slotId == RotationScheduler.SLOT_LOCK) "Lock screen" else "Home screen"
            val timerPreserved = previous != null &&
                previous.enabled &&
                !previous.paused &&
                computedSchedule.enabled &&
                !computedSchedule.paused &&
                previous.configuredAt == computedSchedule.configuredAt &&
                previous.nextApproximateRunAt == computedSchedule.nextApproximateRunAt
            toast(
                when {
                    !computedSchedule.enabled -> "$screenLabel auto-rotation disabled."
                    timerPreserved -> "$screenLabel schedule updated (timer preserved)."
                    else -> "$screenLabel auto-rotation scheduled (${computedSchedule.interval.label}, counting from now)."
                },
            )
        }
    }

    fun toggleRotationPause(slotId: Int = RotationScheduler.SLOT_HOME) {
        val current = (if (slotId == RotationScheduler.SLOT_LOCK) lockSchedule.value else homeSchedule.value) ?: return
        val now = System.currentTimeMillis()
        val resuming = current.paused
        val next = RotationLogic.resolveScheduleForSave(
            previous = current,
            incoming = current.copy(slotId = slotId, paused = !resuming),
            nowMs = now,
        )
        val screenLabel = if (slotId == RotationScheduler.SLOT_LOCK) "Lock screen" else "Home screen"
        viewModelScope.launch {
            container.database.playlistDao().upsertSchedule(next.toEntity(slotId))
            RotationScheduler.scheduleOrUpdate(getApplication(), next, slotId = slotId, nowMs = now)
            toast(if (next.paused) "$screenLabel auto-rotation paused." else "$screenLabel auto-rotation resumed.")
        }
    }

    fun advanceRotationNow(slotId: Int = RotationScheduler.SLOT_HOME) {
        viewModelScope.launch {
            val executor = WallpaperRotationWorker.createExecutor(
                getApplication(),
                useDefaultScheduleIfMissing = true,
                slotId = slotId,
            )
            val screenLabel = if (slotId == RotationScheduler.SLOT_LOCK) "Lock screen" else "Home screen"
            when (
                val outcome = executor.execute(
                    ignoreScheduleWindow = true,
                    ignoreEnabledState = true,
                    persistSchedule = false,
                    persistRotationProgress = true,
                    resetActiveTimerOnManualRun = true,
                )
            ) {
                is RotationExecutionOutcome.Applied -> {
                    refreshStorageStats()
                    val msg = if (outcome.partialError != null) {
                        "$screenLabel updated to \"${outcome.title}\", but Lock failed: ${outcome.partialError}"
                    } else {
                        "$screenLabel rotated to \"${outcome.title}\"."
                    }
                    toast(msg)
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

    fun saveProviderApiKey(provider: KeyedProviderType, rawKey: String) {
        val configured = container.providerApiKeyStore.setKey(provider, rawKey)
        container.discoveryRepository.resetCircuitBreaker(provider.providerId)
        refreshAfterProviderKeyChange(provider, removed = !configured)
        toast(
            if (configured) {
                "${provider.displayName} API key saved securely. Refreshing feeds…"
            } else {
                "${provider.displayName} API key removed. Integration disabled."
            },
        )
    }

    fun removeProviderApiKey(provider: KeyedProviderType) {
        container.providerApiKeyStore.removeKey(provider)
        container.discoveryRepository.resetCircuitBreaker(provider.providerId)
        refreshAfterProviderKeyChange(provider, removed = true)
        toast("${provider.displayName} API key removed. Integration disabled.")
    }

    private fun refreshAfterProviderKeyChange(provider: KeyedProviderType, removed: Boolean) {
        if (removed) {
            _ui.update { state ->
                val filteredExplore = if (state.exploreQuery.providerFilter == provider.providerId) {
                    emptyList()
                } else {
                    state.exploreResults.filterNot { it.providerId == provider.providerId }
                }
                state.copy(
                    featured = state.featured.filterNot { it.providerId == provider.providerId },
                    latest = state.latest.filterNot { it.providerId == provider.providerId },
                    exploreResults = filteredExplore,
                )
            }
        }
        loadHomeFeeds(forceRetry = true)
        val exploreLoaded = _ui.value.hasLoadedExplore
        val targetingProvider = _ui.value.exploreQuery.providerFilter == provider.providerId ||
            _ui.value.exploreQuery.providerFilter == null
        if (exploreLoaded && targetingProvider) {
            runExploreSearch(reset = true, forceRetry = true)
        }
    }

    fun clearCache() {
        viewModelScope.launch {
            val (cleared, cacheBytes, managedBytes) = withContext(Dispatchers.IO) {
                val clearedBytes = container.libraryRepository.clearDisposableCache()
                Triple(
                    clearedBytes,
                    container.libraryRepository.computeCacheSizeBytes(),
                    container.libraryRepository.computeManagedStorageBytes(),
                )
            }
            _ui.update {
                it.copy(
                    cacheBytes = cacheBytes,
                    managedStorageBytes = managedBytes,
                )
            }
            toast("Cleared ${com.example.domain.model.formatBytes(cleared)} of disposable cache. Imports untouched.")
        }
    }

    fun refreshStorageStats() {
        viewModelScope.launch {
            val (cacheBytes, managedBytes) = withContext(Dispatchers.IO) {
                container.libraryRepository.computeCacheSizeBytes() to
                    container.libraryRepository.computeManagedStorageBytes()
            }
            _ui.update {
                it.copy(
                    cacheBytes = cacheBytes,
                    managedStorageBytes = managedBytes,
                )
            }
        }
    }

    fun clearToast() {
        _ui.update { it.copy(activeToast = null) }
    }

    private fun toast(msg: String) {
        _ui.update { it.copy(activeToast = msg) }
    }
}
