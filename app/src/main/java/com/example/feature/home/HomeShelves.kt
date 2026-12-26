package com.example.feature.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ViewQuilt
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Forest
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.example.domain.model.MediaType
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperCategories
import com.example.domain.model.WallpaperCategory
import com.example.domain.policy.DominantColorBucket
import com.example.ui.components.KromaArtworkImage
import com.example.ui.components.SourcePill
import kotlin.math.absoluteValue

@Immutable
data class MoodShelfItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val categoryId: String,
    val icon: ImageVector,
    val startColor: Long,
    val endColor: Long,
    val accentColor: Long,
)

val kromaMoodShelves = listOf(
    MoodShelfItem(
        id = "midnight",
        title = "Midnight OLED",
        subtitle = "True black & contrast",
        categoryId = "dark_amoled",
        icon = Icons.Rounded.DarkMode,
        startColor = 0xFF06080B,
        endColor = 0xFF0D2322,
        accentColor = 0xFF7DF9C6,
    ),
    MoodShelfItem(
        id = "cosmic",
        title = "Cosmic Silence",
        subtitle = "Nebulas & orbit",
        categoryId = "space",
        icon = Icons.Rounded.RocketLaunch,
        startColor = 0xFF0C0F24,
        endColor = 0xFF21143E,
        accentColor = 0xFF7C8CFF,
    ),
    MoodShelfItem(
        id = "minimal",
        title = "Calm Minimal",
        subtitle = "Clean negative space",
        categoryId = "minimalist",
        icon = Icons.Rounded.Spa,
        startColor = 0xFF101318,
        endColor = 0xFF1D2733,
        accentColor = 0xFFE2E8F0,
    ),
    MoodShelfItem(
        id = "architecture",
        title = "Brutalist Forms",
        subtitle = "Light & geometry",
        categoryId = "architecture",
        icon = Icons.AutoMirrored.Rounded.ViewQuilt,
        startColor = 0xFF15121F,
        endColor = 0xFF2B2142,
        accentColor = 0xFFB39DFF,
    ),
    MoodShelfItem(
        id = "nature",
        title = "Living Nature",
        subtitle = "Valleys & peaks",
        categoryId = "nature",
        icon = Icons.Rounded.Forest,
        startColor = 0xFF0A1713,
        endColor = 0xFF133329,
        accentColor = 0xFF6EE7B7,
    ),
    MoodShelfItem(
        id = "abstract",
        title = "Chromatic Art",
        subtitle = "Fluid color studies",
        categoryId = "abstract",
        icon = Icons.Rounded.AutoAwesome,
        startColor = 0xFF1B0F26,
        endColor = 0xFF331838,
        accentColor = 0xFFC084FC,
    ),
)

private val heroSlideBadges = listOf(
    "Wallpaper of the Day",
    "Editor's Pick",
    "Deep Space",
    "AMOLED Study",
    "Open Archive",
)

@Composable
internal fun EditorialHeroCarousel(
    slides: List<Wallpaper>,
    onWallpaperClick: (Wallpaper) -> Unit,
    onPreviewAndSet: (Wallpaper) -> Unit,
    onActiveSlideChanged: (Wallpaper) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (slides.isEmpty()) return
    val pagerState = rememberPagerState(pageCount = { slides.size })

    val activePage by remember(pagerState) {
        derivedStateOf { pagerState.currentPage }
    }

    LaunchedEffect(pagerState, slides) {
        snapshotFlow { pagerState.currentPage }
            .distinctUntilChanged()
            .collect { page ->
                slides.getOrNull(page)?.let(onActiveSlideChanged)
            }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        HorizontalPager(
            state = pagerState,
            contentPadding = PaddingValues(horizontal = 12.dp),
            pageSpacing = 10.dp,
            beyondViewportPageCount = 1,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("home_hero_carousel"),
        ) { page ->
            val wallpaper = slides[page]
            val badgeLabel = heroSlideBadges.getOrElse(page) { "Featured" }

            HeroCarouselSlide(
                wallpaper = wallpaper,
                badgeLabel = badgeLabel,
                isPrimaryDaily = page == 0,
                onClick = { onWallpaperClick(wallpaper) },
                onPreviewAndSet = { onPreviewAndSet(wallpaper) },
                modifier = Modifier.graphicsLayer {
                    val pageOffset = ((pagerState.currentPage - page) + pagerState.currentPageOffsetFraction)
                        .absoluteValue
                        .coerceIn(0f, 1f)
                    val scale = lerp(1f, 0.95f, pageOffset)
                    scaleX = scale
                    scaleY = scale
                    alpha = lerp(1f, 0.80f, pageOffset)
                },
            )
        }

        if (slides.size > 1) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(slides.size) { idx ->
                    val active = activePage == idx
                    val width by animateDpAsState(
                        targetValue = if (active) 22.dp else 6.dp,
                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                        label = "hero_dot_w_$idx",
                    )
                    val color by animateColorAsState(
                        targetValue = if (active) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                        },
                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                        label = "hero_dot_c_$idx",
                    )
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 3.dp)
                            .height(6.dp)
                            .width(width)
                            .clip(CircleShape)
                            .background(color),
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroCarouselSlide(
    wallpaper: Wallpaper,
    badgeLabel: String,
    isPrimaryDaily: Boolean,
    onClick: () -> Unit,
    onPreviewAndSet: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = remember { RoundedCornerShape(22.dp) }
    val primaryColor = MaterialTheme.colorScheme.primary
    val borderBrush = remember(primaryColor, isPrimaryDaily) {
        Brush.verticalGradient(
            listOf(
                primaryColor.copy(alpha = if (isPrimaryDaily) 0.42f else 0.20f),
                Color.White.copy(alpha = 0.08f),
            ),
        )
    }
    val heroScrimBrush = remember {
        Brush.verticalGradient(
            colors = listOf(
                Color.Black.copy(alpha = 0.14f),
                Color.Transparent,
                Color.Black.copy(alpha = 0.42f),
                Color.Black.copy(alpha = 0.88f),
            ),
        )
    }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(276.dp)
            .clip(shape)
            .clickable(onClick = onClick)
            .testTag(if (isPrimaryDaily) "daily_wallpaper_hero" else "hero_slide_${wallpaper.id}"),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(0.6.dp, borderBrush),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            KromaArtworkImage(
                model = wallpaper.previewUri,
                contentDescription = wallpaper.title,
                contentScale = ContentScale.Crop,
                crossfadeMs = 0,
                targetSizePx = 1080,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(heroScrimBrush),
            )
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SourcePill(badgeLabel, accent = isPrimaryDaily)
            }
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 10.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = wallpaper.title,
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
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
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                    )
                    if (wallpaper.mediaType == MediaType.IMAGE) {
                        Box(
                            modifier = Modifier
                                .height(48.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .clickable(onClick = onPreviewAndSet)
                                .testTag(
                                    if (isPrimaryDaily) "hero_preview_and_set_button"
                                    else "hero_preview_button_${wallpaper.providerId}",
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.primary,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CropFree,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = "Preview",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun MoodShelfRow(
    onMoodClick: (WallpaperCategory) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        modifier = modifier.testTag("home_mood_shelf"),
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(kromaMoodShelves, key = { it.id }, contentType = { "mood_card" }) { mood ->
            val accent = Color(mood.accentColor)
            val shape = remember { RoundedCornerShape(16.dp) }
            val gradientBrush = remember(mood.id) {
                Brush.linearGradient(
                    colors = listOf(Color(mood.startColor), Color(mood.endColor)),
                )
            }
            Surface(
                modifier = Modifier
                    .width(138.dp)
                    .height(82.dp)
                    .clip(shape)
                    .clickable {
                        WallpaperCategories.findById(mood.categoryId)?.let(onMoodClick)
                    }
                    .testTag("mood_card_${mood.id}"),
                shape = shape,
                color = Color(mood.startColor),
                border = BorderStroke(0.5.dp, accent.copy(alpha = 0.28f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(gradientBrush)
                        .padding(11.dp),
                ) {
                    Icon(
                        imageVector = mood.icon,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .size(17.dp),
                    )
                    Column(
                        modifier = Modifier.align(Alignment.BottomStart),
                        verticalArrangement = Arrangement.spacedBy(1.dp),
                    ) {
                        Text(
                            text = mood.title,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = mood.subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.68f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ColorPaletteShelfRow(
    onColorClick: (DominantColorBucket) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        modifier = modifier.testTag("home_color_shelf"),
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(DominantColorBucket.entries, key = { it.key }, contentType = { "color_card" }) { bucket ->
            val swatch = Color(bucket.swatchHex)
            val shape = remember { RoundedCornerShape(999.dp) }
            Box(
                modifier = Modifier
                    .height(48.dp)
                    .clip(shape)
                    .clickable { onColorClick(bucket) }
                    .testTag("color_shelf_${bucket.key}"),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    shape = shape,
                    color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.72f),
                    border = BorderStroke(0.5.dp, swatch.copy(alpha = 0.32f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(swatch)
                                .border(0.6.dp, Color.White.copy(alpha = 0.25f), CircleShape),
                        )
                        Text(
                            text = bucket.label.substringBefore(" /"),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
