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
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.ViewQuilt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.domain.model.MediaType
import com.example.domain.model.ProviderIssue
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperCategories
import com.example.domain.model.WallpaperCategory
import com.example.ui.components.EmptyGalleryState
import com.example.ui.components.IssueBanner
import com.example.ui.components.KromaAmbientBackdrop
import com.example.ui.components.KromaGlassIconButton
import com.example.ui.components.KromaSectionHeader
import com.example.ui.components.LoadingSkeletonCard
import com.example.ui.components.SourcePill
import com.example.ui.components.WallpaperGridCard

private data class QuickMode(
    val label: String,
    val icon: ImageVector,
    val categoryId: String,
)

private val quickModes = listOf(
    QuickMode("AMOLED", Icons.Rounded.DarkMode, "amoled"),
    QuickMode("Space", Icons.Rounded.RocketLaunch, "space"),
    QuickMode("Minimal", Icons.Rounded.Spa, "minimal"),
    QuickMode("Architecture", Icons.Rounded.ViewQuilt, "architecture"),
)

@Composable
fun HomeScreen(
    dailyWallpaper: Wallpaper?,
    featured: List<Wallpaper>,
    latest: List<Wallpaper>,
    spaceFeed: List<Wallpaper>,
    isLoading: Boolean,
    issues: List<ProviderIssue>,
    favoriteIds: Set<String>,
    onRefresh: () -> Unit,
    onRandomClick: () -> Unit,
    onCommunityClick: () -> Unit,
    onCategoryClick: (WallpaperCategory) -> Unit,
    onWallpaperClick: (Wallpaper) -> Unit,
    onPreviewAndSet: (Wallpaper) -> Unit,
    onToggleFavorite: (Wallpaper) -> Unit,
    modifier: Modifier = Modifier,
) {
    KromaAmbientBackdrop(modifier = modifier) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            // Editorial Top Header
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(start = 20.dp, end = 12.dp, top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = "Kroma",
                            style = MaterialTheme.typography.displayMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                            )
                            Text(
                                text = "Openverse · Wikimedia · NASA",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        KromaGlassIconButton(
                            icon = Icons.Rounded.Shuffle,
                            contentDescription = "Random wallpaper",
                            onClick = onRandomClick,
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
                            modifier = Modifier.testTag("home_random_button"),
                        )
                        KromaGlassIconButton(
                            icon = Icons.Rounded.Groups,
                            contentDescription = "Community",
                            onClick = onCommunityClick,
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
                            modifier = Modifier.testTag("home_community_button"),
                        )
                        KromaGlassIconButton(
                            icon = Icons.Rounded.Refresh,
                            contentDescription = "Refresh feed",
                            onClick = onRefresh,
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
                            modifier = Modifier.testTag("home_refresh_button"),
                        )
                    }
                }
            }

            // Issues banner (offline / rate limited)
            if (issues.isNotEmpty()) {
                item {
                    IssueBanner(
                        message = issues.first().message,
                        onRetry = onRefresh,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }

            // Wallpaper of the Day Cinematic Hero
            item {
                if (isLoading && dailyWallpaper == null) {
                    LoadingSkeletonCard(
                        aspectRatio = 1.05f,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                } else if (dailyWallpaper != null) {
                    DailyWallpaperHero(
                        wallpaper = dailyWallpaper,
                        onClick = { onWallpaperClick(dailyWallpaper) },
                        onPreviewAndSet = { onPreviewAndSet(dailyWallpaper) },
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }

            // Quick Mode Strip
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(quickModes, key = { it.categoryId }) { mode ->
                        val cat = WallpaperCategories.all.firstOrNull { it.id == mode.categoryId }
                        Surface(
                            modifier = Modifier
                                .height(48.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { if (cat != null) onCategoryClick(cat) }
                                .testTag("quick_mode_${mode.categoryId}"),
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f),
                            border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.12f)),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = mode.icon,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = mode.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
            }

            // Categories Carousel
            item {
                KromaSectionHeader("Collections", "Rights-verified curated themes")
                Spacer(modifier = Modifier.height(10.dp))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(WallpaperCategories.all, key = { it.id }) { cat ->
                        val accent = Color(cat.accentHex)
                        Surface(
                            modifier = Modifier
                                .height(48.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { onCategoryClick(cat) }
                                .testTag("category_chip_${cat.id}"),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f),
                            border = BorderStroke(0.8.dp, accent.copy(alpha = 0.40f)),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(accent),
                                )
                                Text(
                                    text = cat.name,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
            }

            // Featured row
            item {
                KromaSectionHeader("Featured", "Curated across open sources")
                Spacer(modifier = Modifier.height(12.dp))
                if (isLoading && featured.isEmpty()) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(3) { LoadingSkeletonCard(Modifier.width(176.dp)) }
                    }
                } else if (featured.isNotEmpty()) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(featured, key = { "feat_${it.id}" }) { wp ->
                            WallpaperGridCard(
                                wallpaper = wp,
                                isFavorite = wp.id in favoriteIds,
                                onClick = { onWallpaperClick(wp) },
                                onToggleFavorite = { onToggleFavorite(wp) },
                                modifier = Modifier.width(180.dp),
                            )
                        }
                    }
                }
            }

            // Space & Science (NASA Live)
            if (spaceFeed.isNotEmpty()) {
                item {
                    KromaSectionHeader("NASA Space Archive", "Images & Video Library")
                    Spacer(modifier = Modifier.height(12.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(spaceFeed, key = { "nasa_${it.id}" }) { wp ->
                            WallpaperGridCard(
                                wallpaper = wp,
                                isFavorite = wp.id in favoriteIds,
                                onClick = { onWallpaperClick(wp) },
                                onToggleFavorite = { onToggleFavorite(wp) },
                                aspectRatio = 1.32f,
                                modifier = Modifier.width(252.dp),
                            )
                        }
                    }
                }
            }

            // Latest Discoveries 2-column rows
            if (latest.isNotEmpty()) {
                item {
                    KromaSectionHeader("Latest Open Media", "Source attribution & licenses included")
                }
                val rows = latest.chunked(2)
                items(rows.size) { rowIdx ->
                    val pair = rows[rowIdx]
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        pair.forEach { wp ->
                            WallpaperGridCard(
                                wallpaper = wp,
                                isFavorite = wp.id in favoriteIds,
                                onClick = { onWallpaperClick(wp) },
                                onToggleFavorite = { onToggleFavorite(wp) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }

            if (!isLoading && dailyWallpaper == null && featured.isEmpty() && latest.isEmpty()) {
                item {
                    EmptyGalleryState(
                        title = "You're offline or sources are resting",
                        subtitle = "Your private Library, imports, editor, and playlists still work completely offline.",
                        actionLabel = "Retry discovery",
                        onAction = onRefresh,
                    )
                }
            }
        }
    }
}

@Composable
private fun DailyWallpaperHero(
    wallpaper: Wallpaper,
    onClick: () -> Unit,
    onPreviewAndSet: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(28.dp)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(320.dp)
            .clip(shape)
            .clickable(onClick = onClick)
            .testTag("daily_wallpaper_hero"),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            0.9.dp,
            Brush.verticalGradient(
                listOf(
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                    Color.White.copy(alpha = 0.12f),
                ),
            ),
        ),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            AsyncImage(
                model = wallpaper.previewUri,
                contentDescription = wallpaper.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.18f),
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.55f),
                                Color.Black.copy(alpha = 0.94f),
                            ),
                        ),
                    ),
            )
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SourcePill("Wallpaper of the Day", accent = true)
                SourcePill(wallpaper.providerId.replaceFirstChar { it.uppercase() })
            }
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = wallpaper.title,
                    style = MaterialTheme.typography.displayMedium.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${wallpaper.creator} · ${wallpaper.license.licenseName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.80f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(end = 10.dp),
                    )
                    if (wallpaper.mediaType == MediaType.IMAGE) {
                        Button(
                            onClick = onPreviewAndSet,
                            shape = RoundedCornerShape(999.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("hero_preview_and_set_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CropFree,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Preview & Set",
                                style = MaterialTheme.typography.labelLarge,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
        }
    }
}
