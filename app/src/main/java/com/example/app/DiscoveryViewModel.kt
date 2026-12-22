package com.example.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.KromaApplication
import com.example.data.repository.KeyedProviderType
import com.example.domain.model.ProviderIssue
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperCategory
import com.example.domain.model.WallpaperQuery
import com.example.domain.policy.DiscoveryLogic
import com.example.domain.policy.DominantColorBucket
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DiscoveryFeedState(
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
)

/**
 * Screen-scoped ViewModel owning Home discovery feeds and Explore search/filter state.
 */
class DiscoveryViewModel(app: Application) : AndroidViewModel(app) {
    private val container = (app as KromaApplication).container

    private val _ui = MutableStateFlow(DiscoveryFeedState())
    val ui: StateFlow<DiscoveryFeedState> = _ui.asStateFlow()

    private var homeLoadJob: Job? = null
    private var exploreLoadJob: Job? = null

    init {
        loadHomeFeeds(forceRetry = false)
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

    fun selectColorForExplore(bucket: DominantColorBucket) {
        val colorQuery = when (bucket) {
            DominantColorBucket.OBSIDIAN -> "obsidian black dark minimalist amoled"
            DominantColorBucket.SILVER -> "minimal white silver mist monochrome"
            DominantColorBucket.EMERALD -> "emerald teal green forest aurora"
            DominantColorBucket.OCEAN -> "deep blue ocean nebula twilight"
            DominantColorBucket.VIOLET -> "violet purple lavender galaxy night"
            DominantColorBucket.CRIMSON -> "crimson red sunset magma mars"
            DominantColorBucket.AMBER -> "amber gold desert sunset warm"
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

    fun pickRandomWallpaper(): Wallpaper? {
        val state = _ui.value
        val pool = (state.featured + state.latest + state.spaceFeed + state.exploreResults).distinctBy { it.id }
        return pool.randomOrNull()
    }

    fun getSimilarWallpapers(target: Wallpaper): List<Wallpaper> {
        val state = _ui.value
        val pool = (state.featured + state.latest + state.spaceFeed + state.exploreResults).distinctBy { it.id }
        return DiscoveryLogic.findSimilar(target, pool)
    }

    fun refreshAfterProviderKeyChange(provider: KeyedProviderType, removed: Boolean) {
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
}
