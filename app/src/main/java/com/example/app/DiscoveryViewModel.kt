package com.example.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.KromaApplication
import com.example.data.repository.KeyedProviderType
import com.example.domain.model.ProviderIssue
import com.example.domain.model.ProviderPage
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperCategory
import com.example.domain.model.WallpaperQuery
import com.example.domain.policy.DiscoveryLogic
import com.example.domain.policy.DominantColorBucket
import com.example.domain.policy.RotationLogic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class HomeFeedState(
    val dailyWallpaper: Wallpaper? = null,
    val featured: List<Wallpaper> = emptyList(),
    val latest: List<Wallpaper> = emptyList(),
    val spaceFeed: List<Wallpaper> = emptyList(),
    val amoledIds: Set<String> = emptySet(),
    val isLoading: Boolean = false,
    val isShowingCached: Boolean = false,
    val issues: List<ProviderIssue> = emptyList(),
)

data class ExploreFeedState(
    val query: WallpaperQuery = WallpaperQuery(text = "landscape"),
    val results: List<Wallpaper> = emptyList(),
    val amoledIds: Set<String> = emptySet(),
    val hasMore: Boolean = false,
    val isLoading: Boolean = false,
    val hasLoaded: Boolean = false,
    val issues: List<ProviderIssue> = emptyList(),
    val scrollResetToken: Int = 0,
    val failedNextPage: Int? = null,
)

/**
 * Screen-scoped ViewModel owning separate StateFlows for Home discovery feeds and Explore search/filter state.
 */
class DiscoveryViewModel(app: Application) : AndroidViewModel(app) {
    private val container = (app as KromaApplication).container

    private val _homeUi = MutableStateFlow(HomeFeedState())
    val homeUi: StateFlow<HomeFeedState> = _homeUi.asStateFlow()

    private val _exploreUi = MutableStateFlow(ExploreFeedState())
    val exploreUi: StateFlow<ExploreFeedState> = _exploreUi.asStateFlow()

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
            val current = _homeUi.value
            val hadContent = current.featured.isNotEmpty() || current.latest.isNotEmpty() || current.spaceFeed.isNotEmpty()
            _homeUi.update { it.copy(isLoading = true, issues = if (forceRetry) emptyList() else it.issues) }

            if (!hadContent) {
                val cached = container.discoveryRepository.getCachedWallpapers(limit = 36)
                if (cached.isNotEmpty()) {
                    val cachedSpace = cached.filter { it.providerId == "nasa" }.take(12)
                    val cachedNonSpace = cached.filter { it.providerId != "nasa" }
                    val cachedFeatured = cachedNonSpace.take(14).ifEmpty { cached.take(14) }
                    val cachedLatest = cachedNonSpace.drop(14).take(14).ifEmpty { cached.take(14) }
                    val amoled = withContext(Dispatchers.Default) { computeAmoledIds(cachedFeatured, cachedSpace, cachedLatest) }
                    _homeUi.update { state ->
                        if (state.featured.isEmpty() && state.latest.isEmpty() && state.spaceFeed.isEmpty()) {
                            state.copy(
                                dailyWallpaper = DiscoveryLogic.selectWallpaperOfTheDay(cached),
                                featured = cachedFeatured,
                                spaceFeed = cachedSpace,
                                latest = cachedLatest,
                                amoledIds = amoled,
                                isShowingCached = true,
                            )
                        } else {
                            state
                        }
                    }
                }
            }

            var latestFeatured = ProviderPage<Wallpaper>(emptyList(), 1, false, "aggregated")
            var latestSpace = ProviderPage<Wallpaper>(emptyList(), 1, false, "nasa")
            var latestLatest = ProviderPage<Wallpaper>(emptyList(), 1, false, "aggregated")
            var replacedFeatured = false
            var replacedSpace = false
            var replacedLatest = false
            var lockedFreshDaily: Wallpaper? = null
            val lock = Any()

            fun mergeStable(
                existing: List<Wallpaper>,
                incoming: List<Wallpaper>,
                alreadyReplaced: Boolean,
            ): Pair<List<Wallpaper>, Boolean> {
                if (incoming.isEmpty()) return existing to alreadyReplaced
                if (!alreadyReplaced) return incoming.distinctBy { it.id } to true
                val seen = existing.mapTo(HashSet(existing.size + incoming.size)) { it.id }
                val additions = incoming.filter { seen.add(it.id) }
                return (if (additions.isEmpty()) existing else existing + additions) to true
            }

            suspend fun publishHome(isDone: Boolean) {
                val (fPage, sPage, lPage) = synchronized(lock) {
                    Triple(latestFeatured, latestSpace, latestLatest)
                }
                val freshTotal = fPage.items.size + sPage.items.size + lPage.items.size
                val allErrors = (fPage.errors + sPage.errors + lPage.errors)
                    .distinctBy { err -> err.providerId }
                    .let { errs ->
                        if (freshTotal > 0 || !isDone) errs.map { it.copy(isOffline = false) } else errs
                    }

                val prev = _homeUi.value
                val (nextFeatured, rF) = mergeStable(prev.featured, fPage.items, replacedFeatured)
                val (nextSpace, rS) = mergeStable(prev.spaceFeed, sPage.items, replacedSpace)
                val (nextLatest, rL) = mergeStable(prev.latest, lPage.items, replacedLatest)
                replacedFeatured = rF
                replacedSpace = rS
                replacedLatest = rL
                val amoled = withContext(Dispatchers.Default) {
                    computeAmoledIds(nextFeatured, nextSpace, nextLatest)
                }

                _homeUi.update { currentState ->
                    val combined = (nextFeatured + nextLatest + nextSpace).distinctBy { it.id }
                    val daily = when {
                        lockedFreshDaily != null -> lockedFreshDaily
                        freshTotal > 0 -> {
                            DiscoveryLogic.selectWallpaperOfTheDay(
                                (fPage.items + lPage.items + sPage.items).distinctBy { it.id },
                            ).also { lockedFreshDaily = it }
                        }
                        else -> currentState.dailyWallpaper ?: DiscoveryLogic.selectWallpaperOfTheDay(combined)
                    }
                    currentState.copy(
                        dailyWallpaper = daily,
                        featured = nextFeatured,
                        spaceFeed = nextSpace,
                        latest = nextLatest,
                        amoledIds = amoled,
                        isLoading = !isDone,
                        isShowingCached = freshTotal == 0 && combined.isNotEmpty(),
                        issues = allErrors,
                    )
                }
            }

            coroutineScope {
                launch {
                    container.discoveryRepository.searchProgressive(
                        WallpaperQuery(text = "mountain landscape photography", page = 1, pageSize = 14),
                        forceRetry = forceRetry,
                    ).collect { page ->
                        synchronized(lock) { latestFeatured = page }
                        publishHome(isDone = false)
                    }
                }
                launch {
                    container.discoveryRepository.searchProgressive(
                        WallpaperQuery(text = "nebula galaxy earth", providerFilter = "nasa", page = 1, pageSize = 12),
                        forceRetry = forceRetry,
                    ).collect { page ->
                        synchronized(lock) { latestSpace = page }
                        publishHome(isDone = false)
                    }
                }
                launch {
                    container.discoveryRepository.searchProgressive(
                        WallpaperQuery(text = "minimalist architecture nature", page = 1, pageSize = 14),
                        forceRetry = forceRetry,
                    ).collect { page ->
                        synchronized(lock) { latestLatest = page }
                        publishHome(isDone = false)
                    }
                }
            }

            publishHome(isDone = true)
            withContext(Dispatchers.IO) {
                val fourteenDaysAgo = System.currentTimeMillis() - 14L * 24 * 60 * 60 * 1000L
                container.libraryRepository.pruneUnreferencedWallpapers(fourteenDaysAgo)
            }
        }
    }

    fun updateExploreQuery(query: WallpaperQuery) {
        _exploreUi.update { it.copy(query = query) }
    }

    fun selectCategoryForExplore(cat: WallpaperCategory) {
        _exploreUi.update {
            it.copy(
                query = WallpaperQuery(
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
        val colorQuery = bucket.searchTerms
        _exploreUi.update {
            it.copy(
                query = WallpaperQuery(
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
        val state = _exploreUi.value
        if (!state.hasLoaded && state.results.isEmpty() && !state.isLoading) {
            runExploreSearch(reset = true, forceRetry = false)
        }
    }

    fun retryExplorePage() {
        val failedPage = _exploreUi.value.failedNextPage
        if (failedPage != null) {
            runExploreSearch(reset = false, forceRetry = true)
        } else {
            runExploreSearch(reset = true, forceRetry = true)
        }
    }

    fun runExploreSearch(reset: Boolean = true, forceRetry: Boolean = false) {
        val currentState = _exploreUi.value
        if (!reset && (currentState.isLoading || exploreLoadJob?.isActive == true)) {
            return
        }
        val targetPage = when {
            reset -> 1
            currentState.failedNextPage != null -> currentState.failedNextPage
            else -> currentState.query.page + 1
        }
        val q = currentState.query.copy(page = targetPage)
        exploreLoadJob?.cancel()
        exploreLoadJob = viewModelScope.launch {
            _exploreUi.update {
                it.copy(
                    isLoading = true,
                    hasLoaded = true,
                    query = if (reset) q else it.query,
                    issues = if (reset) emptyList() else it.issues,
                    failedNextPage = null,
                )
            }
            val baseResults = if (reset) emptyList() else _exploreUi.value.results
            var replacedForReset = false
            var receivedItemsForPage = false
            var lastErrors: List<ProviderIssue> = emptyList()
            var lastHasMore = false
            container.discoveryRepository.searchProgressive(q, forceRetry = forceRetry).collect { page ->
                lastErrors = page.errors
                lastHasMore = page.hasMore
                if (page.items.isNotEmpty()) receivedItemsForPage = true
                val prevResults = _exploreUi.value.results
                val (nextResults, shouldScrollReset) = when {
                    reset && page.items.isNotEmpty() && !replacedForReset -> {
                        replacedForReset = true
                        page.items.distinctBy { it.id } to true
                    }
                    reset && page.items.isNotEmpty() -> {
                        val seen = prevResults.mapTo(HashSet(prevResults.size + page.items.size)) { it.id }
                        val additions = page.items.filter { seen.add(it.id) }
                        (if (additions.isEmpty()) prevResults else prevResults + additions) to false
                    }
                    reset -> prevResults to false
                    else -> {
                        val current = if (prevResults.isEmpty()) baseResults else prevResults
                        val seen = current.mapTo(HashSet(current.size + page.items.size)) { it.id }
                        val additions = page.items.filter { seen.add(it.id) }
                        (if (additions.isEmpty()) current else current + additions) to false
                    }
                }
                val amoled = withContext(Dispatchers.Default) {
                    computeAmoledIds(nextResults)
                }
                _exploreUi.update { state ->
                    state.copy(
                        results = nextResults,
                        amoledIds = amoled,
                        hasMore = if (!reset && page.items.isEmpty() && page.errors.isNotEmpty()) true else page.hasMore,
                        isLoading = true,
                        issues = page.errors,
                        scrollResetToken = if (shouldScrollReset) state.scrollResetToken + 1 else state.scrollResetToken,
                    )
                }
            }
            _exploreUi.update { state ->
                val clearForEmptyResult = reset && !replacedForReset && lastErrors.isEmpty()
                val nextPageFailed = !reset && !receivedItemsForPage && lastErrors.isNotEmpty()
                state.copy(
                    query = if (nextPageFailed) state.query else state.query.copy(page = targetPage),
                    results = if (clearForEmptyResult) emptyList() else state.results,
                    amoledIds = if (clearForEmptyResult) emptySet() else state.amoledIds,
                    hasMore = if (nextPageFailed) true else lastHasMore,
                    isLoading = false,
                    issues = lastErrors,
                    failedNextPage = if (nextPageFailed) targetPage else null,
                    scrollResetToken = if (clearForEmptyResult) state.scrollResetToken + 1 else state.scrollResetToken,
                )
            }
        }
    }

    fun pickRandomWallpaper(): Wallpaper? {
        val h = _homeUi.value
        val e = _exploreUi.value
        val pool = (h.featured + h.latest + h.spaceFeed + e.results).distinctBy { it.id }
        return pool.randomOrNull()
    }

    fun getSimilarWallpapers(target: Wallpaper): List<Wallpaper> {
        val h = _homeUi.value
        val e = _exploreUi.value
        val pool = (h.featured + h.latest + h.spaceFeed + e.results).distinctBy { it.id }
        return DiscoveryLogic.findSimilar(target, pool)
    }

    fun refreshAfterProviderKeyChange(provider: KeyedProviderType, removed: Boolean) {
        if (removed) {
            _homeUi.update { state ->
                val nextFeatured = state.featured.filterNot { it.providerId == provider.providerId }
                val nextLatest = state.latest.filterNot { it.providerId == provider.providerId }
                state.copy(
                    featured = nextFeatured,
                    latest = nextLatest,
                    amoledIds = computeAmoledIds(nextFeatured, state.spaceFeed, nextLatest),
                )
            }
            _exploreUi.update { state ->
                val filteredExplore = if (state.query.providerFilter == provider.providerId) {
                    emptyList()
                } else {
                    state.results.filterNot { it.providerId == provider.providerId }
                }
                state.copy(
                    results = filteredExplore,
                    amoledIds = computeAmoledIds(filteredExplore),
                )
            }
        }
        loadHomeFeeds(forceRetry = true)
        val exploreState = _exploreUi.value
        val targetingProvider = exploreState.query.providerFilter == provider.providerId ||
            exploreState.query.providerFilter == null
        if (exploreState.hasLoaded && targetingProvider) {
            runExploreSearch(reset = true, forceRetry = true)
        }
    }

    private fun computeAmoledIds(vararg lists: List<Wallpaper>): Set<String> {
        val result = HashSet<String>()
        for (list in lists) {
            for (wp in list) {
                if (RotationLogic.isAmoledCandidate(wp)) {
                    result.add(wp.id)
                }
            }
        }
        return result
    }
}
