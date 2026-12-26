package com.example.feature.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ViewQuilt
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.model.ProviderIssue
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperCategories
import com.example.domain.model.WallpaperCategory
import com.example.domain.policy.DominantColorBucket
import com.example.domain.policy.DominantColorHelper
import com.example.domain.policy.RotationLogic
import com.example.ui.components.EmptyGalleryState
import com.example.ui.components.IssueBanner
import com.example.ui.components.KromaAmbientBackdrop
import com.example.ui.components.KromaSectionHeader
import com.example.ui.components.LoadingSkeletonCard
import com.example.ui.components.WallpaperGridCard

private data class QuickMode(
    val label: String,
    val icon: ImageVector,
    val categoryId: String,
)

private val quickModes = listOf(
    QuickMode("AMOLED", Icons.Rounded.DarkMode, "dark_amoled"),
    QuickMode("Space", Icons.Rounded.RocketLaunch, "space"),
    QuickMode("Minimal", Icons.Rounded.Spa, "minimalist"),
    QuickMode("Architecture", Icons.AutoMirrored.Rounded.ViewQuilt, "architecture"),
)

private val QuickModePillShape = RoundedCornerShape(999.dp)
private val CollectionChipShape = RoundedCornerShape(999.dp)

@Composable
fun HomeScreen(
    dailyWallpaper: Wallpaper?,
    featured: List<Wallpaper>,
    latest: List<Wallpaper>,
    spaceFeed: List<Wallpaper>,
    isLoading: Boolean,
    issues: List<ProviderIssue>,
    isShowingCached: Boolean = false,
    favoriteIds: Set<String>,
    onRefresh: () -> Unit,
    onRetryProvider: (String) -> Unit = { onRefresh() },
    onRandomClick: () -> Unit,
    onCommunityClick: () -> Unit,
    onOpenAutoRotation: () -> Unit = {},
    onCategoryClick: (WallpaperCategory) -> Unit,
    onColorClick: (DominantColorBucket) -> Unit = {},
    onWallpaperClick: (Wallpaper) -> Unit,
    onPreviewAndSet: (Wallpaper) -> Unit,
    onToggleFavorite: (Wallpaper) -> Unit,
    showAmbientBackdrop: Boolean = true,
    amoledIds: Set<String> = remember(featured, latest, spaceFeed) {
        buildSet {
            featured.forEach { if (RotationLogic.isAmoledCandidate(it)) add(it.id) }
            latest.forEach { if (RotationLogic.isAmoledCandidate(it)) add(it.id) }
            spaceFeed.forEach { if (RotationLogic.isAmoledCandidate(it)) add(it.id) }
        }
    },
    modifier: Modifier = Modifier,
) {
    val heroSlides = remember(dailyWallpaper, featured, spaceFeed) {
        buildList {
            if (dailyWallpaper != null) add(dailyWallpaper)
            addAll(featured.take(3))
            addAll(spaceFeed.take(2))
        }.distinctBy { it.id }.take(5)
    }
    val latestRows = remember(latest) { latest.chunked(2) }

    val activeHeroState = remember { mutableStateOf(heroSlides.firstOrNull()) }
    LaunchedEffect(heroSlides) {
        val currentId = activeHeroState.value?.id
        if (currentId == null || heroSlides.none { it.id == currentId }) {
            activeHeroState.value = heroSlides.firstOrNull()
        }
    }
    val primaryFallback = MaterialTheme.colorScheme.primary
    val ambientAccentState = remember(primaryFallback) {
        derivedStateOf {
            val hero = activeHeroState.value
            val parsed = DominantColorHelper.parseRgb(hero?.dominantColor)
            when {
                parsed != null -> Color(parsed.first, parsed.second, parsed.third)
                else -> hero?.categoryIds?.firstNotNullOfOrNull { id ->
                    WallpaperCategories.findById(id)?.accentHex?.let { Color(it) }
                } ?: primaryFallback
            }
        }
    }

    HomeBackdropContainer(
        modifier = modifier,
        accentState = ambientAccentState,
        enabled = showAmbientBackdrop,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("home_feed_list"),
            contentPadding = PaddingValues(bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            // Minimal editorial top header (keeps all theme colors & 48dp touch targets)
            item(key = "home_header", contentType = "header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(start = 16.dp, end = 6.dp, top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        HomeHeaderAccentDot(accentState = ambientAccentState)
                        Text(
                            text = "Kroma",
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onRandomClick,
                            modifier = Modifier.testTag("home_random_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shuffle,
                                contentDescription = "Random wallpaper",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        IconButton(
                            onClick = onCommunityClick,
                            modifier = Modifier.testTag("home_community_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Groups,
                                contentDescription = "Community",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        IconButton(
                            onClick = onOpenAutoRotation,
                            modifier = Modifier.testTag("home_auto_rotation_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoMode,
                                contentDescription = "Auto-Rotation",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        IconButton(
                            onClick = onRefresh,
                            modifier = Modifier.testTag("home_refresh_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Refresh feed",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }

            // Cached fallback notice
            if (isShowingCached && (heroSlides.isNotEmpty() || featured.isNotEmpty() || latest.isNotEmpty())) {
                item(key = "home_cached_banner", contentType = "banner") {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .testTag("home_cached_banner"),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CloudOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "Showing saved wallpapers offline.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = onRefresh) {
                                Text("Retry", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }

            // Per-source issues
            if (issues.isNotEmpty()) {
                item(key = "home_provider_issues", contentType = "issues") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .testTag("home_provider_issues"),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        issues.forEach { issue ->
                            IssueBanner(
                                message = issue.message,
                                onRetry = { onRetryProvider(issue.providerId) },
                                modifier = Modifier.testTag("home_issue_${issue.providerId}"),
                            )
                        }
                        if (issues.size > 1) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                TextButton(
                                    onClick = onRefresh,
                                    modifier = Modifier.testTag("home_retry_all_button"),
                                ) {
                                    Text("Retry all sources", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            }

            // Sleek Editorial Hero Carousel
            item(key = "home_hero_carousel", contentType = "hero") {
                if (isLoading && heroSlides.isEmpty()) {
                    LoadingSkeletonCard(
                        aspectRatio = 1.15f,
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                } else if (heroSlides.isNotEmpty()) {
                    EditorialHeroCarousel(
                        slides = heroSlides,
                        onWallpaperClick = onWallpaperClick,
                        onPreviewAndSet = onPreviewAndSet,
                        onActiveSlideChanged = { activeHeroState.value = it },
                    )
                }
            }

            // Minimal borderless Quick Mode Strip (48dp touch target, sleek 36dp visual pill)
            item(key = "home_quick_modes", contentType = "quick_modes") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(quickModes, key = { it.categoryId }, contentType = { "quick_mode" }) { mode ->
                        val cat = WallpaperCategories.findById(mode.categoryId)
                        Box(
                            modifier = Modifier
                                .height(48.dp)
                                .clip(QuickModePillShape)
                                .clickable { if (cat != null) onCategoryClick(cat) }
                                .testTag("quick_mode_${mode.categoryId}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Surface(
                                shape = QuickModePillShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = mode.icon,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = mode.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Curated Mood Shelves
            item(key = "home_mood_shelf_section", contentType = "shelf") {
                KromaSectionHeader("Moods", "Atmospheres built for AMOLED screens")
                Spacer(modifier = Modifier.height(8.dp))
                MoodShelfRow(onMoodClick = onCategoryClick)
            }

            // Color Palette Discovery Shelf
            item(key = "home_color_shelf_section", contentType = "shelf") {
                KromaSectionHeader("By Palette", "Browse wallpapers by visual tone")
                Spacer(modifier = Modifier.height(8.dp))
                ColorPaletteShelfRow(onColorClick = onColorClick)
            }

            // Featured row
            item(key = "home_featured_section", contentType = "shelf") {
                KromaSectionHeader("Featured", "Curated across open sources")
                Spacer(modifier = Modifier.height(8.dp))
                if (isLoading && featured.isEmpty()) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(3, key = { "feat_skel_$it" }, contentType = { "skeleton" }) {
                            LoadingSkeletonCard(Modifier.width(160.dp))
                        }
                    }
                } else if (featured.isNotEmpty()) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(featured, key = { "feat_${it.id}" }, contentType = { "wallpaper_card" }) { wp ->
                            WallpaperGridCard(
                                wallpaper = wp,
                                isFavorite = wp.id in favoriteIds,
                                onClick = { onWallpaperClick(wp) },
                                onToggleFavorite = { onToggleFavorite(wp) },
                                thumbnailSizePx = 384,
                                isAmoled = wp.id in amoledIds,
                                modifier = Modifier.width(162.dp),
                            )
                        }
                    }
                }
            }

            // Space & Science (NASA Live)
            if (spaceFeed.isNotEmpty()) {
                item(key = "home_space_section", contentType = "shelf") {
                    KromaSectionHeader("NASA Space Archive", "Images & Video Library")
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(spaceFeed, key = { "nasa_${it.id}" }, contentType = { "space_card" }) { wp ->
                            WallpaperGridCard(
                                wallpaper = wp,
                                isFavorite = wp.id in favoriteIds,
                                onClick = { onWallpaperClick(wp) },
                                onToggleFavorite = { onToggleFavorite(wp) },
                                aspectRatio = 1.38f,
                                thumbnailSizePx = 480,
                                isAmoled = wp.id in amoledIds,
                                modifier = Modifier.width(236.dp),
                            )
                        }
                    }
                }
            }

            // Minimal borderless Collections Strip
            item(key = "home_collections_strip", contentType = "categories") {
                KromaSectionHeader("Collections", "Curated open-source themes")
                Spacer(modifier = Modifier.height(6.dp))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(WallpaperCategories.all, key = { it.id }, contentType = { "category_chip" }) { cat ->
                        val accent = remember(cat.accentHex) { Color(cat.accentHex) }
                        Box(
                            modifier = Modifier
                                .height(48.dp)
                                .clip(CollectionChipShape)
                                .clickable { onCategoryClick(cat) }
                                .testTag("category_chip_${cat.id}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Surface(
                                shape = CollectionChipShape,
                                color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.72f),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(accent),
                                    )
                                    Text(
                                        text = cat.name,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Latest Discoveries 2-column rows
            if (latestRows.isNotEmpty()) {
                item(key = "home_latest_header", contentType = "section_header") {
                    KromaSectionHeader("Latest Open Media", "Source attribution & licenses included")
                }
                items(
                    count = latestRows.size,
                    key = { rowIdx ->
                        val pair = latestRows[rowIdx]
                        "latest_${pair[0].id}_${pair.getOrNull(1)?.id ?: ""}"
                    },
                    contentType = { "latest_row" },
                ) { rowIdx ->
                    val pair = latestRows[rowIdx]
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        pair.forEach { wp ->
                            WallpaperGridCard(
                                wallpaper = wp,
                                isFavorite = wp.id in favoriteIds,
                                onClick = { onWallpaperClick(wp) },
                                onToggleFavorite = { onToggleFavorite(wp) },
                                thumbnailSizePx = 384,
                                isAmoled = wp.id in amoledIds,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }

            if (!isLoading && heroSlides.isEmpty() && featured.isEmpty() && latest.isEmpty()) {
                val allOffline = issues.isNotEmpty() && issues.all { it.isOffline }
                val hasRateLimit = issues.any { it.isRateLimited }
                val emptyTitle = when {
                    allOffline -> "No internet connection"
                    hasRateLimit -> "Open sources are resting"
                    issues.isNotEmpty() -> "Sources temporarily unavailable"
                    else -> "No wallpapers loaded yet"
                }
                val emptySubtitle = when {
                    allOffline -> "Live discovery couldn't reach open-media sources. Your private Library, imports, editor, and playlists still work offline."
                    hasRateLimit -> "Providers hit a temporary rate limit or cooldown. Tap Retry to probe them again."
                    else -> "Tap Retry to refresh Openverse, Wikimedia Commons, and NASA."
                }
                item(key = "home_empty_state", contentType = "empty_state") {
                    EmptyGalleryState(
                        title = emptyTitle,
                        subtitle = emptySubtitle,
                        actionLabel = "Retry discovery",
                        onAction = onRefresh,
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeBackdropContainer(
    accentState: State<Color>,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (enabled) {
        KromaAmbientBackdrop(modifier = modifier, accentColor = accentState.value, enabled = true, content = content)
    } else {
        Box(modifier = modifier.fillMaxSize()) { content() }
    }
}

@Composable
private fun HomeHeaderAccentDot(accentState: State<Color>) {
    Box(
        modifier = Modifier
            .size(7.dp)
            .drawBehind {
                drawCircle(color = accentState.value)
            },
    )
}
