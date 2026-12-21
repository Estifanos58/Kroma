package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Settings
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.app.KromaMainViewModel
import com.example.data.local.toWallpaper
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
import com.example.feature.studio.StudioScreen
import com.example.feature.studio.WallpaperEditorScreen
import com.example.ui.components.FloatingNavItem
import com.example.ui.components.KromaFloatingNavBar
import com.example.ui.theme.KromaTheme

private val kromaTabs = listOf(
    FloatingNavItem("Home", Icons.Filled.Home, Icons.Outlined.Home, "nav_home"),
    FloatingNavItem("Explore", Icons.Filled.Explore, Icons.Outlined.Explore, "nav_explore"),
    FloatingNavItem("Studio", Icons.Filled.Palette, Icons.Outlined.Palette, "nav_studio"),
    FloatingNavItem("Library", Icons.Filled.CollectionsBookmark, Icons.Outlined.CollectionsBookmark, "nav_library"),
    FloatingNavItem("Settings", Icons.Filled.Settings, Icons.Outlined.Settings, "nav_settings"),
)

class MainActivity : ComponentActivity() {
    private val viewModel: KromaMainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val shortcutTarget = intent?.getStringExtra("kroma_shortcut")
        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            KromaTheme(
                themeMode = settings.themeMode,
                dynamicColor = settings.dynamicColor,
            ) {
                KromaRootApp(viewModel = viewModel, shortcutTarget = shortcutTarget)
            }
        }
    }
}

@Composable
private fun KromaRootApp(
    viewModel: KromaMainViewModel,
    shortcutTarget: String?,
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val favoriteIds by viewModel.favoriteIds.collectAsStateWithLifecycle()
    val favorites by viewModel.favoriteWallpapers.collectAsStateWithLifecycle()
    val localMedia by viewModel.localMedia.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val downloadedWallpapers by viewModel.downloadedWallpapers.collectAsStateWithLifecycle()
    val collections by viewModel.collections.collectAsStateWithLifecycle()
    val openCollectionMedia by viewModel.openCollectionMedia.collectAsStateWithLifecycle()
    val recentlyViewed by viewModel.recentlyViewed.collectAsStateWithLifecycle()
    val recentlyApplied by viewModel.recentlyApplied.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val homeSchedule by viewModel.homeSchedule.collectAsStateWithLifecycle()
    val lockSchedule by viewModel.lockSchedule.collectAsStateWithLifecycle()
    val schedule = homeSchedule
    val blockedUsers by viewModel.blockedUsers.collectAsStateWithLifecycle()
    val reports by viewModel.reports.collectAsStateWithLifecycle()
    val communityUi by viewModel.community.ui.collectAsStateWithLifecycle()
    val communityAuth by viewModel.community.authState.collectAsStateWithLifecycle()
    val communityQuota by viewModel.community.quotaState.collectAsStateWithLifecycle()

    var currentTab by remember { mutableIntStateOf(0) }
    var libraryInitialTab by remember { mutableIntStateOf(0) }
    var showCommunity by remember { mutableStateOf(false) }
    var showAutoRotation by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(currentTab) {
        if (currentTab == 1) viewModel.ensureExploreLoaded()
    }

    LaunchedEffect(shortcutTarget) {
        when (shortcutTarget) {
            "favorites" -> { currentTab = 3; libraryInitialTab = 0 }
            "random" -> viewModel.openRandomWallpaper()
            "import" -> currentTab = 2
        }
    }

    LaunchedEffect(ui.activeToast) {
        ui.activeToast?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearToast()
        }
    }

    if (!settings.onboardingCompleted) {
        OnboardingScreen(onFinish = viewModel::completeOnboarding)
        return
    }

    // Full-screen exact WYSIWYG phone-aspect-ratio wallpaper fit preview (shown BEFORE setting any wallpaper)
    val fitWp = ui.fitPreviewWallpaper
    if (fitWp != null) {
        val (screenW, screenH) = remember { viewModel.getRealScreenSizePx() }
        WallpaperFitPreviewScreen(
            wallpaper = fitWp,
            screenWidthPx = screenW,
            screenHeightPx = screenH,
            isApplying = ui.isApplyingWallpaper,
            statusMessage = ui.statusMessage,
            onBack = viewModel::closeFitPreview,
            onConfirmApply = viewModel::applySelectedStatic,
            isDownloadingOriginal = ui.isDownloadingFitPreview,
            downloadError = ui.fitPreviewError,
            onRetryDownload = viewModel::retryFitPreviewDownload,
        )
        return
    }

    // Full-screen modals (Editor, Detail, Community)
    val editingTarget = ui.editingTarget
    if (editingTarget != null) {
        WallpaperEditorScreen(
            sourceFile = editingTarget.first,
            title = editingTarget.second.title,
            onBack = viewModel::closeEditor,
            onExport = viewModel::exportEdit,
        )
        return
    }

    val selectedWp = ui.selectedWallpaper
    if (selectedWp != null) {
        WallpaperDetailScreen(
            wallpaper = selectedWp,
            isFavorite = selectedWp.id in favoriteIds,
            downloadProgress = ui.downloadProgress,
            similarItems = viewModel.getSimilarWallpapers(selectedWp),
            collections = collections,
            statusMessage = ui.statusMessage,
            onBack = viewModel::closeDetail,
            onToggleFavorite = { viewModel.toggleFavorite(selectedWp) },
            onDownload = viewModel::downloadSelectedWallpaper,
            onSaveToGallery = viewModel::saveSelectedToGallery,
            onShare = viewModel::shareSelected,
            onEdit = { viewModel.openEditorForWallpaper(selectedWp) },
            onOpenFitPreview = { viewModel.openFitPreview(selectedWp) },
            onPrepareLiveWallpaper = viewModel::prepareLiveWallpaper,
            onAddToCollection = viewModel::addSelectedToCollection,
            onReport = { reason, details ->
                viewModel.submitReport(selectedWp.id, "wallpaper", reason, details)
            },
            onSelectSimilar = viewModel::openWallpaper,
        )
        return
    }

    if (showCommunity) {
        CommunityScreen(
            isBackendConfigured = viewModel.isBackendConfigured,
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
            onAcceptTerms = viewModel::acceptTerms,
            onRefresh = viewModel.community::refresh,
            onSignIn = viewModel.community::signIn,
            onSignUp = viewModel.community::signUp,
            onSignOut = viewModel.community::signOut,
            onPublishUri = { uri, title, description, categoryId, rightsAccepted, termsAccepted ->
                viewModel.community.publishUri(uri, title, description, categoryId, rightsAccepted, termsAccepted)
            },
            onToggleLike = viewModel.community::toggleLike,
            onDeletePost = viewModel.community::deletePost,
            onModeratePost = viewModel.community::moderatePost,
            onSubmitReport = viewModel.community::submitReport,
            onBlockUser = viewModel.community::blockUser,
            onUnblockUser = viewModel.community::unblockUser,
            onBack = { showCommunity = false },
        )
        return
    }

    if (showAutoRotation) {
        val localRotationPool = remember(downloadedWallpapers, localMedia) {
            (downloadedWallpapers + localMedia.filter {
                it.managedFilePath != null && it.mediaType == com.example.domain.model.MediaType.IMAGE
            }.map { it.toWallpaper() }).distinctBy { it.id }
        }
        AutoRotationScreen(
            localItems = localRotationPool,
            playlists = playlists,
            schedule = homeSchedule,
            lockSchedule = lockSchedule,
            amoledOnly = settings.rotationAmoledOnly,
            autoFetchAmoled = settings.rotationAutoFetchAmoled,
            onSetAmoledOnly = viewModel::setRotationAmoledOnly,
            onSetAutoFetchAmoled = viewModel::setRotationAutoFetchAmoled,
            onSave = viewModel::savePlaylistAndSchedule,
            onSaveSlot = { slotId, pl, sch -> viewModel.savePlaylistAndSchedule(pl, sch, slotId) },
            onDeletePlaylist = viewModel::deletePlaylist,
            onAdvanceNow = { viewModel.advanceRotationNow() },
            onAdvanceSlotNow = { slotId -> viewModel.advanceRotationNow(slotId) },
            onTogglePause = { viewModel.toggleRotationPause() },
            onToggleSlotPause = { slotId -> viewModel.toggleRotationPause(slotId) },
            onBack = { showAutoRotation = false },
            collections = collections,
            onUseCollectionForRotation = { col -> viewModel.prepareCollectionForRotation(col) },
            onUseCollectionForSlot = { col, slotId -> viewModel.prepareCollectionForRotation(col, slotId = slotId) },
            onDownloadCollectionOffline = viewModel::downloadCollectionForOffline,
        )
        return
    }

    val activeCollection = ui.openCollectionId?.let { id -> collections.firstOrNull { it.id == id } }
    if (activeCollection != null) {
        val addableCandidates = remember(favorites, downloadedWallpapers, localMedia) {
            (favorites + downloadedWallpapers + localMedia.map { it.toWallpaper() }).distinctBy { it.id }
        }
        CollectionDetailScreen(
            collection = activeCollection,
            items = openCollectionMedia,
            availableCandidates = addableCandidates,
            rotationAmoledOnly = settings.rotationAmoledOnly,
            isDownloadingAll = ui.isDownloadingCollection,
            onBack = viewModel::closeCollection,
            onWallpaperClick = viewModel::openWallpaper,
            onPreviewAndSet = viewModel::openFitPreview,
            onRemoveItem = { mediaId -> viewModel.removeFromCollection(activeCollection.id, mediaId) },
            onAddItems = { chosen -> viewModel.addWallpapersToCollection(activeCollection.id, chosen) },
            onDownloadAll = { viewModel.downloadCollectionForOffline(activeCollection.id) },
            onRotateCollection = {
                viewModel.prepareCollectionForRotation(activeCollection)
                showAutoRotation = true
            },
            onRotateCollectionDistinct = {
                viewModel.prepareCollectionForRotation(activeCollection, distinctHomeAndLock = true)
                showAutoRotation = true
            },
        )
        return
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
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
                            val selected = currentTab == idx
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = idx },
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
                    AnimatedContent(
                        targetState = currentTab,
                        transitionSpec = {
                            (fadeIn(animationSpec = tween(210)) + scaleIn(initialScale = 0.985f, animationSpec = tween(210)))
                                .togetherWith(fadeOut(animationSpec = tween(130)))
                        },
                        label = "kroma_tab_transition",
                    ) { tabIndex ->
                        when (tabIndex) {
                            0 -> HomeScreen(
                                dailyWallpaper = ui.dailyWallpaper,
                                featured = ui.featured,
                                latest = ui.latest,
                                spaceFeed = ui.spaceFeed,
                                isLoading = ui.isHomeLoading,
                                issues = ui.homeIssues,
                                isShowingCached = ui.isShowingCachedHome,
                                favoriteIds = favoriteIds,
                                onRefresh = { viewModel.retryHomeFeed(null) },
                                onRetryProvider = { providerId -> viewModel.retryHomeFeed(providerId) },
                                onRandomClick = viewModel::openRandomWallpaper,
                                onCommunityClick = { showCommunity = true },
                                onOpenAutoRotation = { showAutoRotation = true },
                                onCategoryClick = { cat ->
                                    viewModel.selectCategoryForExplore(cat)
                                    currentTab = 1
                                },
                                onColorClick = { bucket ->
                                    viewModel.selectColorForExplore(bucket)
                                    currentTab = 1
                                },
                                onWallpaperClick = viewModel::openWallpaper,
                                onPreviewAndSet = viewModel::openFitPreview,
                                onToggleFavorite = viewModel::toggleFavorite,
                            )
                            1 -> ExploreScreen(
                            query = ui.exploreQuery,
                            results = ui.exploreResults,
                            isLoading = ui.isExploreLoading,
                            hasMore = ui.exploreHasMore,
                            issues = ui.exploreIssues,
                            gridDensity = settings.gridDensity,
                            favoriteIds = favoriteIds,
                            onQueryChange = viewModel::updateExploreQuery,
                            onSearch = { viewModel.runExploreSearch(reset = true, forceRetry = true) },
                            onLoadMore = { viewModel.runExploreSearch(reset = false, forceRetry = false) },
                            onWallpaperClick = viewModel::openWallpaper,
                            onToggleFavorite = viewModel::toggleFavorite,
                        )
                        2 -> StudioScreen(
                            localMedia = localMedia,
                            parallaxIntensity = settings.parallaxIntensity,
                            parallaxBatterySaver = settings.parallaxBatterySaver,
                            parallaxEnabled = settings.parallaxEnabled,
                            isCommunityEnabled = viewModel.isCommunityUploadsEnabled,
                            onImportUris = viewModel::importLocalUris,
                            onOpenEditor = { item -> viewModel.openEditorForWallpaper(item.toWallpaper()) },
                            onOpenCommunityUpload = { showCommunity = true },
                            onApplyParallax = viewModel::prepareLiveWallpaper,
                            onSetParallax = viewModel::setParallax,
                        )
                        3 -> LibraryScreen(
                            favorites = favorites,
                            downloads = downloads,
                            downloadedWallpapers = downloadedWallpapers,
                            localMedia = localMedia,
                            collections = collections,
                            recentlyViewed = recentlyViewed,
                            recentlyApplied = recentlyApplied,
                            playlists = playlists,
                            schedule = schedule,
                            rotationAmoledOnly = settings.rotationAmoledOnly,
                            rotationAutoFetchAmoled = settings.rotationAutoFetchAmoled,
                            favoriteIds = favoriteIds,
                            onImportUris = viewModel::importLocalUris,
                            onWallpaperClick = viewModel::openWallpaper,
                            onToggleFavorite = viewModel::toggleFavorite,
                            onRemoveDownload = viewModel::removeDownload,
                            onDeleteLocalMedia = viewModel::deleteLocalMedia,
                            onCreateCollection = viewModel::createCollection,
                            onDeleteCollection = viewModel::deleteCollection,
                            onOpenCollection = { col -> viewModel.openCollection(col.id) },
                            onRotateCollection = { col ->
                                viewModel.prepareCollectionForRotation(col)
                                showAutoRotation = true
                            },
                            onExportCollectionsToUri = viewModel::exportCollectionsToUri,
                            onRestoreCollectionsFromUri = viewModel::restoreCollectionsFromUri,
                            onSavePlaylistAndSchedule = viewModel::savePlaylistAndSchedule,
                            onDeletePlaylist = viewModel::deletePlaylist,
                            onSetRotationAmoledOnly = viewModel::setRotationAmoledOnly,
                            onSetRotationAutoFetchAmoled = viewModel::setRotationAutoFetchAmoled,
                            onAdvanceRotationNow = viewModel::advanceRotationNow,
                            onToggleRotationPause = viewModel::toggleRotationPause,
                            initialTab = libraryInitialTab,
                        )
                        4 -> SettingsScreen(
                            settings = settings,
                            schedule = schedule,
                            cacheBytes = ui.cacheBytes,
                            managedStorageBytes = ui.managedStorageBytes,
                            communityConfigured = viewModel.isBackendConfigured,
                            onSetThemeMode = viewModel::setThemeMode,
                            onSetDynamicColor = viewModel::setDynamicColor,
                            onSetGridDensity = viewModel::setGridDensity,
                            onSetDownloadQuality = viewModel::setDownloadQuality,
                            onSetWifiOnly = viewModel::setWifiOnly,
                            onSetPreferredTarget = viewModel::setPreferredTarget,
                            onQuickSetAmoledRotation = viewModel::quickSetAmoledRotation,
                            onSetRotationAmoledOnly = viewModel::setRotationAmoledOnly,
                            onSetRotationAutoFetchAmoled = viewModel::setRotationAutoFetchAmoled,
                            onOpenAutoChanger = { showAutoRotation = true },
                            onSetNotificationDownloads = viewModel::setNotificationDownloads,
                            onSetNotificationDaily = viewModel::setNotificationDaily,
                            onSetNotificationRotation = viewModel::setNotificationRotation,
                            onSetQuietHours = viewModel::setQuietHours,
                            onSetParallax = viewModel::setParallax,
                            onClearCache = viewModel::clearCache,
                            onOpenCommunity = { showCommunity = true },
                        )
                        }
                    }

                    // Snackbar positioned cleanly above floating pill nav bar
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = if (useRail) 16.dp else 84.dp, start = 16.dp, end = 16.dp),
                    )

                    // Floating obsidian pill bottom navigation bar on handheld screens
                    if (!useRail) {
                        KromaFloatingNavBar(
                            items = kromaTabs,
                            selectedIndex = currentTab,
                            onSelect = { currentTab = it },
                            modifier = Modifier.align(Alignment.BottomCenter),
                        )
                    }
                }
            }
        }
    }
}
