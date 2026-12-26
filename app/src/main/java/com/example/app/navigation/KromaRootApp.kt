package com.example.app.navigation

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.app.CommunityViewModel
import com.example.app.DiscoveryViewModel
import com.example.app.KromaMessageBus
import com.example.app.LibraryViewModel
import com.example.app.RotationViewModel
import com.example.app.SettingsViewModel
import com.example.app.WallpaperPreviewViewModel
import com.example.data.local.toWallpaper
import com.example.domain.model.AppSettings
import com.example.domain.model.MediaType
import com.example.feature.community.CommunityScreen
import com.example.feature.detail.WallpaperDetailScreen
import com.example.feature.detail.WallpaperFitPreviewScreen
import com.example.feature.explore.ExploreScreen
import com.example.feature.home.HomeScreen
import com.example.feature.library.CollectionDetailScreen
import com.example.feature.library.LibraryScreen
import com.example.feature.onboarding.OnboardingScreen
import com.example.feature.rotation.AutoRotationScreen
import com.example.feature.settings.SettingsScreen
import com.example.feature.studio.ProceduralGeneratorScreen
import com.example.feature.studio.StudioScreen
import com.example.feature.studio.WallpaperEditorScreen
import com.example.ui.components.KromaAmbientBackdrop
import com.example.ui.components.KromaFloatingNavBar

private val TabSwitchEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
private val TabSwitchTween = tween<Float>(durationMillis = 120, easing = TabSwitchEasing)

private class TabDirectionHolder(var lastTab: Int, var direction: Float)

/**
 * Lazy keep-alive tab container that composes each tab on first visit and keeps its
 * layout measured & cached across switches. Inactive tabs are placed offscreen, skipped
 * in draw, and have semantics cleared so switching back only runs O(1) placement plus a
 * GPU-driven fade/slide with zero recomposition per frame.
 */
@Composable
internal fun KromaKeepAliveTabHost(
    currentTab: Int,
    modifier: Modifier = Modifier,
    content: @Composable (tabIndex: Int, isActive: Boolean) -> Unit,
) {
    val visitedTabs = remember { mutableStateListOf(currentTab) }
    val initialTab = remember { currentTab }
    val directionHolder = remember { TabDirectionHolder(currentTab, 1f) }
    if (currentTab != directionHolder.lastTab) {
        directionHolder.direction = if (currentTab > directionHolder.lastTab) 1f else -1f
        directionHolder.lastTab = currentTab
    }
    val slideDirection = directionHolder.direction
    if (currentTab !in visitedTabs) {
        visitedTabs.add(currentTab)
    }
    val slideOffsetPx = with(LocalDensity.current) { 12.dp.toPx() }

    Box(modifier = modifier.clipToBounds()) {
        visitedTabs.forEach { tabIndex ->
            key(tabIndex) {
                val isActive = tabIndex == currentTab
                val activeState = rememberUpdatedState(isActive)
                val directionState = rememberUpdatedState(slideDirection)
                val progress = remember {
                    Animatable(if (tabIndex == initialTab) 1f else 0.85f)
                }

                LaunchedEffect(isActive) {
                    if (isActive) {
                        if (progress.value >= 0.99f) return@LaunchedEffect
                        progress.animateTo(1f, TabSwitchTween)
                    } else {
                        progress.snapTo(0.85f)
                    }
                }

                val semanticModifier = if (isActive) Modifier else Modifier.clearAndSetSemantics {}
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(semanticModifier),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                if (activeState.value) {
                                    val p = progress.value
                                    alpha = p
                                    translationX = directionState.value * (1f - p) * slideOffsetPx
                                } else {
                                    alpha = 0f
                                    translationX = 0f
                                }
                            }
                            .drawWithContent {
                                if (activeState.value) drawContent()
                            }
                            .layout { measurable, constraints ->
                                val placeable = measurable.measure(constraints)
                                layout(placeable.width, placeable.height) {
                                    if (activeState.value) {
                                        placeable.place(0, 0)
                                    } else {
                                        placeable.place(x = -placeable.width - 10_000, y = 0)
                                    }
                                }
                            },
                    ) {
                        content(tabIndex, isActive)
                    }
                }
            }
        }
    }
}

/**
 * Top-level Compose shell coordinating screen-scoped ViewModels, modals, snackbar messages,
 * and adaptive navigation (bottom floating bar on compact screens, rail on >= 600.dp).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun KromaRootApp(
    discoveryViewModel: DiscoveryViewModel,
    libraryViewModel: LibraryViewModel,
    rotationViewModel: RotationViewModel,
    settingsViewModel: SettingsViewModel,
    previewViewModel: WallpaperPreviewViewModel,
    communityViewModel: CommunityViewModel,
    messageBus: KromaMessageBus,
    shortcutDestination: ShortcutDestination?,
) {
    val settings by settingsViewModel.settings.collectAsStateWithLifecycle()
    val isSettingsLoaded by settingsViewModel.isSettingsLoaded.collectAsStateWithLifecycle()
    val previewUi by previewViewModel.ui.collectAsStateWithLifecycle()
    val activeToast by messageBus.activeToast.collectAsStateWithLifecycle()
    val nav = rememberKromaNavState()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(nav.currentTab) {
        if (nav.currentTab == TAB_EXPLORE) {
            withFrameNanos { }
            discoveryViewModel.ensureExploreLoaded()
        }
    }

    LaunchedEffect(shortcutDestination) {
        when (shortcutDestination) {
            ShortcutDestination.Favorites -> nav.openFavoritesInLibrary()
            ShortcutDestination.RandomWallpaper -> {
                val chosen = discoveryViewModel.pickRandomWallpaper()
                if (chosen != null) previewViewModel.openWallpaper(chosen)
                else messageBus.emit("Load the feed or import a local wallpaper first.")
            }
            ShortcutDestination.ImportMedia -> nav.selectTab(TAB_STUDIO)
            null -> Unit
        }
    }

    LaunchedEffect(activeToast) {
        activeToast?.let {
            snackbarHostState.showSnackbar(it)
            messageBus.clear()
        }
    }

    if (!isSettingsLoaded) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {}
        return
    }

    if (!settings.onboardingCompleted) {
        OnboardingScreen(onFinish = settingsViewModel::completeOnboarding)
        return
    }

    val openCollectionId by libraryViewModel.openCollectionId.collectAsStateWithLifecycle()
    val fitWp = previewUi.fitPreviewWallpaper
    val editingTarget = previewUi.editingTarget
    val selectedWp = previewUi.selectedWallpaper

    val hasOverlay = fitWp != null ||
        editingTarget != null ||
        nav.showProceduralStudio ||
        selectedWp != null ||
        nav.showCommunity ||
        nav.showAutoRotation ||
        openCollectionId != null

    val focusManager = LocalFocusManager.current
    LaunchedEffect(hasOverlay) {
        if (hasOverlay) focusManager.clearFocus()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        val coveredState = rememberUpdatedState(hasOverlay)
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .semantics { testTagsAsResourceId = true }
                .then(if (hasOverlay) Modifier.clearAndSetSemantics {} else Modifier)
                .focusProperties { canFocus = !hasOverlay }
                .graphicsLayer { alpha = if (coveredState.value) 0f else 1f }
                .drawWithContent {
                    if (!coveredState.value) drawContent()
                }
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    layout(placeable.width, placeable.height) {
                        if (!coveredState.value) {
                            placeable.place(0, 0)
                        } else {
                            placeable.place(x = -placeable.width - 10_000, y = 0)
                        }
                    }
                },
            color = MaterialTheme.colorScheme.background,
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val useRail = maxWidth >= 600.dp

                Row(modifier = Modifier.fillMaxSize()) {
                    if (useRail) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                            modifier = Modifier
                                .fillMaxHeight()
                                .statusBarsPadding()
                                .navigationBarsPadding(),
                        ) {
                            kromaTabs.forEachIndexed { idx, tab ->
                                val selected = nav.currentTab == idx
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { nav.selectTab(idx) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = tab.label,
                                        )
                                    },
                                    label = { Text(tab.label) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                    ),
                                    modifier = Modifier.testTag(tab.tag),
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        // Single shared cached backdrop behind all keep-alive tabs (no per-tab shader duplication)
                        KromaAmbientBackdrop {
                            KromaKeepAliveTabHost(
                                currentTab = nav.currentTab,
                                modifier = Modifier.fillMaxSize(),
                            ) { tabIndex, isActive ->
                                when (tabIndex) {
                                    TAB_HOME -> HomeTabContent(
                                        discoveryViewModel = discoveryViewModel,
                                        libraryViewModel = libraryViewModel,
                                        previewViewModel = previewViewModel,
                                        settingsViewModel = settingsViewModel,
                                        messageBus = messageBus,
                                        nav = nav,
                                    )
                                    TAB_EXPLORE -> ExploreTabContent(
                                        discoveryViewModel = discoveryViewModel,
                                        libraryViewModel = libraryViewModel,
                                        previewViewModel = previewViewModel,
                                        settings = settings,
                                    )
                                    TAB_STUDIO -> StudioTabContent(
                                        libraryViewModel = libraryViewModel,
                                        previewViewModel = previewViewModel,
                                        settingsViewModel = settingsViewModel,
                                        communityViewModel = communityViewModel,
                                        settings = settings,
                                        nav = nav,
                                        isTabActive = isActive && !hasOverlay,
                                    )
                                    TAB_LIBRARY -> LibraryTabContent(
                                        libraryViewModel = libraryViewModel,
                                        rotationViewModel = rotationViewModel,
                                        previewViewModel = previewViewModel,
                                        settingsViewModel = settingsViewModel,
                                        settings = settings,
                                        nav = nav,
                                    )
                                    TAB_SETTINGS -> SettingsTabContent(
                                        settingsViewModel = settingsViewModel,
                                        rotationViewModel = rotationViewModel,
                                        discoveryViewModel = discoveryViewModel,
                                        communityViewModel = communityViewModel,
                                        settings = settings,
                                        nav = nav,
                                    )
                                }
                            }
                        }

                        SnackbarHost(
                            hostState = snackbarHostState,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(bottom = if (useRail) 16.dp else 84.dp, start = 16.dp, end = 16.dp),
                        )

                        if (!useRail) {
                            KromaFloatingNavBar(
                                items = kromaTabs,
                                selectedIndex = nav.currentTab,
                                onSelect = nav::selectTab,
                                modifier = Modifier.align(Alignment.BottomCenter),
                            )
                        }
                    }
                }
            }
        }

        if (hasOverlay) {
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .semantics { testTagsAsResourceId = true },
                color = MaterialTheme.colorScheme.background,
            ) {
                when {
                    fitWp != null -> {
                        val (screenW, screenH) = remember { previewViewModel.getRealScreenSizePx() }
                        WallpaperFitPreviewScreen(
                            wallpaper = fitWp,
                            screenWidthPx = screenW,
                            screenHeightPx = screenH,
                            isApplying = previewUi.isApplyingWallpaper,
                            statusMessage = previewUi.statusMessage,
                            onBack = previewViewModel::closeFitPreview,
                            onConfirmApply = previewViewModel::applySelectedStatic,
                            onConfirmPairedApply = previewViewModel::applySelectedPaired,
                            isDownloadingOriginal = previewUi.isDownloadingFitPreview,
                            downloadError = previewUi.fitPreviewError,
                            onRetryDownload = { previewViewModel.retryFitPreviewDownload(settingsViewModel::refreshStorageStats) },
                            initialBorderMode = settings.originalBorderMode,
                            initialBorderColorHex = settings.originalBorderColorHex,
                            onBorderChanged = settingsViewModel::setOriginalBorder,
                        )
                    }
                    editingTarget != null -> {
                        WallpaperEditorScreen(
                            sourceFile = editingTarget.first,
                            title = editingTarget.second.title,
                            onBack = previewViewModel::closeEditor,
                            onExport = { params -> previewViewModel.exportEdit(params, settingsViewModel::refreshStorageStats) },
                            initialParams = previewUi.editingInitialParams,
                            onSaveRecipe = previewViewModel::saveEditorRecipe,
                            onResetRecipe = previewViewModel::resetEditorRecipe,
                        )
                    }
                    nav.showProceduralStudio -> {
                        ProceduralGeneratorScreen(
                            isSaving = previewUi.isSavingProcedural,
                            onBack = nav::closeProceduralStudio,
                            onSave = { params ->
                                previewViewModel.saveProceduralWallpaper(
                                    params = params,
                                    onStorageChanged = settingsViewModel::refreshStorageStats,
                                    onSaved = nav::closeProceduralStudio,
                                )
                            },
                        )
                    }
                    selectedWp != null -> {
                        val favoriteIds by libraryViewModel.favoriteIds.collectAsStateWithLifecycle()
                        val collections by libraryViewModel.collections.collectAsStateWithLifecycle()
                        val similarItems = remember(selectedWp.id) {
                            discoveryViewModel.getSimilarWallpapers(selectedWp)
                        }
                        WallpaperDetailScreen(
                            wallpaper = selectedWp,
                            isFavorite = selectedWp.id in favoriteIds,
                            downloadProgress = previewUi.downloadProgress,
                            similarItems = similarItems,
                            collections = collections,
                            statusMessage = previewUi.statusMessage,
                            onBack = previewViewModel::closeDetail,
                            onToggleFavorite = { libraryViewModel.toggleFavorite(selectedWp) },
                            onDownload = { previewViewModel.downloadSelectedWallpaper(settings, settingsViewModel::refreshStorageStats) },
                            onSaveToGallery = previewViewModel::saveSelectedToGallery,
                            onShare = previewViewModel::shareSelected,
                            onEdit = { previewViewModel.openEditorForWallpaper(selectedWp) },
                            onOpenFitPreview = { previewViewModel.openFitPreview(selectedWp, settingsViewModel::refreshStorageStats) },
                            onPrepareLiveWallpaper = previewViewModel::prepareLiveWallpaper,
                            onAddToCollection = { colId ->
                                libraryViewModel.addWallpaperToCollection(colId, selectedWp, previewViewModel::markAddedToCollection)
                            },
                            onReport = { reason, details ->
                                communityViewModel.submitReport(selectedWp.id, "wallpaper", reason, details)
                            },
                            onSelectSimilar = previewViewModel::openWallpaper,
                        )
                    }
                    nav.showCommunity -> {
                        CommunityModalHost(
                            communityViewModel = communityViewModel,
                            settings = settings,
                            onAcceptTerms = settingsViewModel::acceptTerms,
                            onBack = nav::closeCommunity,
                        )
                    }
                    nav.showAutoRotation -> {
                        AutoRotationModalHost(
                            libraryViewModel = libraryViewModel,
                            rotationViewModel = rotationViewModel,
                            settingsViewModel = settingsViewModel,
                            settings = settings,
                            onBack = nav::closeAutoRotation,
                        )
                    }
                    openCollectionId != null -> {
                        CollectionDetailModalHost(
                            openCollectionId = openCollectionId!!,
                            libraryViewModel = libraryViewModel,
                            rotationViewModel = rotationViewModel,
                            previewViewModel = previewViewModel,
                            settingsViewModel = settingsViewModel,
                            settings = settings,
                            onOpenAutoRotation = nav::openAutoRotation,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeTabContent(
    discoveryViewModel: DiscoveryViewModel,
    libraryViewModel: LibraryViewModel,
    previewViewModel: WallpaperPreviewViewModel,
    settingsViewModel: SettingsViewModel,
    messageBus: KromaMessageBus,
    nav: KromaNavState,
) {
    val homeUi by discoveryViewModel.homeUi.collectAsStateWithLifecycle()
    val favoriteIds by libraryViewModel.favoriteIds.collectAsStateWithLifecycle()
    HomeScreen(
        dailyWallpaper = homeUi.dailyWallpaper,
        featured = homeUi.featured,
        latest = homeUi.latest,
        spaceFeed = homeUi.spaceFeed,
        isLoading = homeUi.isLoading,
        issues = homeUi.issues,
        isShowingCached = homeUi.isShowingCached,
        favoriteIds = favoriteIds,
        onRefresh = { discoveryViewModel.retryHomeFeed(null) },
        onRetryProvider = { providerId -> discoveryViewModel.retryHomeFeed(providerId) },
        onRandomClick = {
            val chosen = discoveryViewModel.pickRandomWallpaper()
            if (chosen != null) previewViewModel.openWallpaper(chosen)
            else messageBus.emit("Load the feed or import a local wallpaper first.")
        },
        onCommunityClick = nav::openCommunity,
        onOpenAutoRotation = nav::openAutoRotation,
        onCategoryClick = { cat ->
            discoveryViewModel.selectCategoryForExplore(cat)
            nav.selectTab(TAB_EXPLORE)
        },
        onColorClick = { bucket ->
            discoveryViewModel.selectColorForExplore(bucket)
            nav.selectTab(TAB_EXPLORE)
        },
        onWallpaperClick = previewViewModel::openWallpaper,
        onPreviewAndSet = { wp -> previewViewModel.openFitPreview(wp, settingsViewModel::refreshStorageStats) },
        onToggleFavorite = libraryViewModel::toggleFavorite,
        showAmbientBackdrop = false,
        amoledIds = homeUi.amoledIds,
    )
}

@Composable
private fun ExploreTabContent(
    discoveryViewModel: DiscoveryViewModel,
    libraryViewModel: LibraryViewModel,
    previewViewModel: WallpaperPreviewViewModel,
    settings: AppSettings,
) {
    val exploreUi by discoveryViewModel.exploreUi.collectAsStateWithLifecycle()
    val favoriteIds by libraryViewModel.favoriteIds.collectAsStateWithLifecycle()
    ExploreScreen(
        query = exploreUi.query,
        results = exploreUi.results,
        isLoading = exploreUi.isLoading,
        hasMore = exploreUi.hasMore,
        issues = exploreUi.issues,
        gridDensity = settings.gridDensity,
        favoriteIds = favoriteIds,
        onQueryChange = discoveryViewModel::updateExploreQuery,
        onSearch = { discoveryViewModel.runExploreSearch(reset = true, forceRetry = true) },
        onLoadMore = { discoveryViewModel.runExploreSearch(reset = false, forceRetry = false) },
        onWallpaperClick = previewViewModel::openWallpaper,
        onToggleFavorite = libraryViewModel::toggleFavorite,
        showAmbientBackdrop = false,
        scrollResetToken = exploreUi.scrollResetToken,
        failedNextPage = exploreUi.failedNextPage != null,
        onRetryLoadMore = discoveryViewModel::retryExplorePage,
        amoledIds = exploreUi.amoledIds,
    )
}

@Composable
private fun StudioTabContent(
    libraryViewModel: LibraryViewModel,
    previewViewModel: WallpaperPreviewViewModel,
    settingsViewModel: SettingsViewModel,
    communityViewModel: CommunityViewModel,
    settings: AppSettings,
    nav: KromaNavState,
    isTabActive: Boolean,
) {
    val localMedia by libraryViewModel.localMedia.collectAsStateWithLifecycle()
    StudioScreen(
        localMedia = localMedia,
        parallaxIntensity = settings.parallaxIntensity,
        parallaxBatterySaver = settings.parallaxBatterySaver,
        parallaxEnabled = settings.parallaxEnabled,
        isCommunityEnabled = communityViewModel.isUploadsEnabled,
        onImportUris = { uris -> libraryViewModel.importLocalUris(uris, settingsViewModel::refreshStorageStats) },
        onOpenEditor = { item -> previewViewModel.openEditorForWallpaper(item.toWallpaper()) },
        onOpenCommunityUpload = nav::openCommunity,
        onApplyParallax = previewViewModel::prepareLiveWallpaper,
        onSetParallax = settingsViewModel::setParallax,
        onOpenProceduralStudio = nav::openProceduralStudio,
        showAmbientBackdrop = false,
        isTabActive = isTabActive,
    )
}

@Composable
private fun LibraryTabContent(
    libraryViewModel: LibraryViewModel,
    rotationViewModel: RotationViewModel,
    previewViewModel: WallpaperPreviewViewModel,
    settingsViewModel: SettingsViewModel,
    settings: AppSettings,
    nav: KromaNavState,
) {
    val favoriteIds by libraryViewModel.favoriteIds.collectAsStateWithLifecycle()
    val favorites by libraryViewModel.favoriteWallpapers.collectAsStateWithLifecycle()
    val localMedia by libraryViewModel.localMedia.collectAsStateWithLifecycle()
    val downloads by libraryViewModel.downloads.collectAsStateWithLifecycle()
    val collections by libraryViewModel.collections.collectAsStateWithLifecycle()
    val recentlyViewed by libraryViewModel.recentlyViewed.collectAsStateWithLifecycle()
    val recentlyApplied by libraryViewModel.recentlyApplied.collectAsStateWithLifecycle()

    LibraryScreen(
        favorites = favorites,
        downloads = downloads,
        localMedia = localMedia,
        collections = collections,
        recentlyViewed = recentlyViewed,
        recentlyApplied = recentlyApplied,
        favoriteIds = favoriteIds,
        onImportUris = { uris -> libraryViewModel.importLocalUris(uris, settingsViewModel::refreshStorageStats) },
        onWallpaperClick = previewViewModel::openWallpaper,
        onToggleFavorite = libraryViewModel::toggleFavorite,
        onRemoveDownload = { rec -> libraryViewModel.removeDownload(rec, settingsViewModel::refreshStorageStats) },
        onDeleteLocalMedia = { item -> libraryViewModel.deleteLocalMedia(item, settingsViewModel::refreshStorageStats) },
        onCreateCollection = libraryViewModel::createCollection,
        onDeleteCollection = { id ->
            libraryViewModel.deleteCollection(id, rotationViewModel::deletePlaylistIfExists)
        },
        onOpenCollection = { col -> libraryViewModel.openCollection(col.id) },
        onRotateCollection = { col ->
            rotationViewModel.prepareCollectionForRotation(col, settings)
            nav.openAutoRotation()
        },
        onExportCollectionsToUri = libraryViewModel::exportCollectionsToUri,
        onRestoreCollectionsFromUri = libraryViewModel::restoreCollectionsFromUri,
        onOpenAutoRotation = nav::openAutoRotation,
        initialTab = nav.libraryInitialTab,
        showAmbientBackdrop = false,
    )
}

@Composable
private fun SettingsTabContent(
    settingsViewModel: SettingsViewModel,
    rotationViewModel: RotationViewModel,
    discoveryViewModel: DiscoveryViewModel,
    communityViewModel: CommunityViewModel,
    settings: AppSettings,
    nav: KromaNavState,
) {
    val homeSchedule by rotationViewModel.homeSchedule.collectAsStateWithLifecycle()
    val lockSchedule by rotationViewModel.lockSchedule.collectAsStateWithLifecycle()
    val providerKeysStatus by settingsViewModel.providerKeysStatus.collectAsStateWithLifecycle()
    val cacheBytes by settingsViewModel.cacheBytes.collectAsStateWithLifecycle()
    val managedStorageBytes by settingsViewModel.managedStorageBytes.collectAsStateWithLifecycle()

    SettingsScreen(
        settings = settings,
        schedule = homeSchedule,
        lockSchedule = lockSchedule,
        cacheBytes = cacheBytes,
        managedStorageBytes = managedStorageBytes,
        communityConfigured = communityViewModel.isBackendConfigured,
        providerKeysStatus = providerKeysStatus,
        onSaveProviderApiKey = { provider, rawKey ->
            settingsViewModel.saveProviderApiKey(provider, rawKey) { p, removed ->
                discoveryViewModel.refreshAfterProviderKeyChange(p, removed)
            }
        },
        onRemoveProviderApiKey = { provider ->
            settingsViewModel.removeProviderApiKey(provider) { p, removed ->
                discoveryViewModel.refreshAfterProviderKeyChange(p, removed)
            }
        },
        onSetThemeMode = settingsViewModel::setThemeMode,
        onSetDynamicColor = settingsViewModel::setDynamicColor,
        onSetGridDensity = settingsViewModel::setGridDensity,
        onSetDownloadQuality = settingsViewModel::setDownloadQuality,
        onSetWifiOnly = settingsViewModel::setWifiOnly,
        onSetPreferredTarget = settingsViewModel::setPreferredTarget,
        onOpenAutoChanger = nav::openAutoRotation,
        onSetNotificationDownloads = settingsViewModel::setNotificationDownloads,
        onSetNotificationDaily = settingsViewModel::setNotificationDaily,
        onSetNotificationRotation = settingsViewModel::setNotificationRotation,
        onSetQuietHours = settingsViewModel::setQuietHours,
        onSetParallax = settingsViewModel::setParallax,
        onClearCache = settingsViewModel::clearCache,
        onOpenCommunity = nav::openCommunity,
        onSetLiveDoubleTapRotate = settingsViewModel::setLiveDoubleTapRotate,
        showAmbientBackdrop = false,
    )
}

@Composable
private fun CommunityModalHost(
    communityViewModel: CommunityViewModel,
    settings: AppSettings,
    onAcceptTerms: () -> Unit,
    onBack: () -> Unit,
) {
    val blockedUsers by communityViewModel.blockedUsers.collectAsStateWithLifecycle()
    val reports by communityViewModel.reports.collectAsStateWithLifecycle()
    val communityUi by communityViewModel.controller.ui.collectAsStateWithLifecycle()
    val communityAuth by communityViewModel.controller.authState.collectAsStateWithLifecycle()
    val communityQuota by communityViewModel.controller.quotaState.collectAsStateWithLifecycle()
    CommunityScreen(
        isBackendConfigured = communityViewModel.isBackendConfigured,
        authState = communityAuth,
        isAuthBusy = communityUi.isAuthBusy,
        quota = communityQuota,
        posts = communityUi.posts,
        myUploads = communityUi.myUploads,
        moderationQueue = communityUi.moderationQueue,
        uploadProgress = communityUi.uploadProgress,
        statusMessage = communityUi.statusMessage,
        blockedUsers = blockedUsers,
        reports = reports,
        termsAccepted = settings.termsAcceptedVersion == "1.0",
        onAcceptTerms = onAcceptTerms,
        onRefresh = communityViewModel.controller::refresh,
        onSignIn = communityViewModel.controller::signIn,
        onSignUp = communityViewModel.controller::signUp,
        onSignOut = communityViewModel.controller::signOut,
        onPublishUri = { uri, title, description, categoryId, rightsAccepted, termsAccepted ->
            communityViewModel.controller.publishUri(uri, title, description, categoryId, rightsAccepted, termsAccepted)
        },
        onToggleLike = communityViewModel.controller::toggleLike,
        onDeletePost = communityViewModel.controller::deletePost,
        onModeratePost = communityViewModel.controller::moderatePost,
        onSubmitReport = communityViewModel.controller::submitReport,
        onBlockUser = communityViewModel.controller::blockUser,
        onUnblockUser = communityViewModel.controller::unblockUser,
        onBack = onBack,
    )
}

@Composable
private fun AutoRotationModalHost(
    libraryViewModel: LibraryViewModel,
    rotationViewModel: RotationViewModel,
    settingsViewModel: SettingsViewModel,
    settings: AppSettings,
    onBack: () -> Unit,
) {
    val downloadedWallpapers by libraryViewModel.downloadedWallpapers.collectAsStateWithLifecycle()
    val localMedia by libraryViewModel.localMedia.collectAsStateWithLifecycle()
    val collections by libraryViewModel.collections.collectAsStateWithLifecycle()
    val allKnownWallpapers by libraryViewModel.allKnownWallpapers.collectAsStateWithLifecycle()
    val playlists by rotationViewModel.playlists.collectAsStateWithLifecycle()
    val homeSchedule by rotationViewModel.homeSchedule.collectAsStateWithLifecycle()
    val lockSchedule by rotationViewModel.lockSchedule.collectAsStateWithLifecycle()
    val homeWallpaperState by rotationViewModel.homeWallpaperState.collectAsStateWithLifecycle()
    val lockWallpaperState by rotationViewModel.lockWallpaperState.collectAsStateWithLifecycle()
    val appliedHistory by rotationViewModel.appliedHistory.collectAsStateWithLifecycle()
    val liveAutoRotateState by settingsViewModel.liveAutoRotateState.collectAsStateWithLifecycle()

    val localRotationPool = remember(downloadedWallpapers, localMedia) {
        (downloadedWallpapers + localMedia.filter {
            it.managedFilePath != null && it.mediaType == MediaType.IMAGE
        }.map { it.toWallpaper() }).distinctBy { it.id }
    }
    AutoRotationScreen(
        localItems = localRotationPool,
        playlists = playlists,
        schedule = homeSchedule,
        lockSchedule = lockSchedule,
        homeState = homeWallpaperState,
        lockState = lockWallpaperState,
        allWallpapers = allKnownWallpapers,
        amoledOnly = settings.rotationAmoledOnly,
        autoFetchAmoled = settings.rotationAutoFetchAmoled,
        onSetAmoledOnly = settingsViewModel::setRotationAmoledOnly,
        onSetAutoFetchAmoled = settingsViewModel::setRotationAutoFetchAmoled,
        onSave = rotationViewModel::savePlaylistAndSchedule,
        onSaveSlot = { slotId, pl, sch -> rotationViewModel.savePlaylistAndSchedule(pl, sch, slotId) },
        onDeletePlaylist = rotationViewModel::deletePlaylist,
        onAdvanceNow = { rotationViewModel.advanceRotationNow(onStorageChanged = settingsViewModel::refreshStorageStats) },
        onAdvanceSlotNow = { slotId ->
            rotationViewModel.advanceRotationNow(slotId, settingsViewModel::refreshStorageStats)
        },
        onTogglePause = { rotationViewModel.toggleRotationPause() },
        onToggleSlotPause = { slotId -> rotationViewModel.toggleRotationPause(slotId) },
        onBack = onBack,
        collections = collections,
        onUseCollectionForRotation = { col -> rotationViewModel.prepareCollectionForRotation(col, settings) },
        onUseCollectionForSlot = { col, slotId ->
            rotationViewModel.prepareCollectionForRotation(col, settings, slotId = slotId)
        },
        onDownloadCollectionOffline = { colId ->
            libraryViewModel.downloadCollectionForOffline(colId, settingsViewModel::refreshStorageStats)
        },
        triggerMode = settings.rotationTriggerMode,
        prefetchWifiCharging = settings.rotationPrefetchWifiCharging,
        onSelectTriggerMode = settingsViewModel::setRotationTriggerMode,
        onSetPrefetchWifiCharging = settingsViewModel::setRotationPrefetchWifiCharging,
        appliedHistory = appliedHistory,
        onUndoSlot = rotationViewModel::undoLastRotation,
        liveAutoRotateEnabled = liveAutoRotateState.first,
        liveAutoRotateIntervalMinutes = liveAutoRotateState.second,
        onSetLiveAutoRotate = settingsViewModel::setLiveAutoRotate,
    )
}

@Composable
private fun CollectionDetailModalHost(
    openCollectionId: String,
    libraryViewModel: LibraryViewModel,
    rotationViewModel: RotationViewModel,
    previewViewModel: WallpaperPreviewViewModel,
    settingsViewModel: SettingsViewModel,
    settings: AppSettings,
    onOpenAutoRotation: () -> Unit,
) {
    val collections by libraryViewModel.collections.collectAsStateWithLifecycle()
    val openCollectionMedia by libraryViewModel.openCollectionMedia.collectAsStateWithLifecycle()
    val isDownloadingCollection by libraryViewModel.isDownloadingCollection.collectAsStateWithLifecycle()
    val favorites by libraryViewModel.favoriteWallpapers.collectAsStateWithLifecycle()
    val downloadedWallpapers by libraryViewModel.downloadedWallpapers.collectAsStateWithLifecycle()
    val localMedia by libraryViewModel.localMedia.collectAsStateWithLifecycle()

    val activeCollection = collections.firstOrNull { it.id == openCollectionId } ?: return
    val addableCandidates = remember(favorites, downloadedWallpapers, localMedia) {
        (favorites + downloadedWallpapers + localMedia.map { it.toWallpaper() }).distinctBy { it.id }
    }
    CollectionDetailScreen(
        collection = activeCollection,
        items = openCollectionMedia,
        availableCandidates = addableCandidates,
        rotationAmoledOnly = settings.rotationAmoledOnly,
        isDownloadingAll = isDownloadingCollection,
        onBack = libraryViewModel::closeCollection,
        onWallpaperClick = previewViewModel::openWallpaper,
        onPreviewAndSet = { wp -> previewViewModel.openFitPreview(wp, settingsViewModel::refreshStorageStats) },
        onRemoveItem = { mediaId -> libraryViewModel.removeFromCollection(activeCollection.id, mediaId) },
        onAddItems = { chosen -> libraryViewModel.addWallpapersToCollection(activeCollection.id, chosen) },
        onDownloadAll = {
            libraryViewModel.downloadCollectionForOffline(activeCollection.id, settingsViewModel::refreshStorageStats)
        },
        onRotateCollection = {
            rotationViewModel.prepareCollectionForRotation(activeCollection, settings)
            onOpenAutoRotation()
        },
        onRotateCollectionDistinct = {
            rotationViewModel.prepareCollectionForRotation(activeCollection, settings, distinctHomeAndLock = true)
            onOpenAutoRotation()
        },
    )
}
