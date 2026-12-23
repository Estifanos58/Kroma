package com.example.feature.explore

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.example.domain.model.GridDensity
import com.example.domain.model.MediaType
import com.example.domain.model.ProviderIssue
import com.example.domain.model.SortOption
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperCategories
import com.example.domain.model.WallpaperOrientation
import com.example.domain.model.WallpaperQuery
import com.example.domain.policy.DominantColorBucket
import com.example.domain.policy.RotationLogic
import com.example.ui.components.EmptyGalleryState
import com.example.ui.components.IssueBanner
import com.example.ui.components.KromaAmbientBackdrop
import com.example.ui.components.KromaGlassIconButton
import com.example.ui.components.LoadingSkeletonCard
import com.example.ui.components.WallpaperGridCard

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ExploreScreen(
    query: WallpaperQuery,
    results: List<Wallpaper>,
    isLoading: Boolean,
    hasMore: Boolean,
    issues: List<ProviderIssue>,
    gridDensity: GridDensity,
    favoriteIds: Set<String>,
    onQueryChange: (WallpaperQuery) -> Unit,
    onSearch: () -> Unit,
    onLoadMore: () -> Unit,
    onWallpaperClick: (Wallpaper) -> Unit,
    onToggleFavorite: (Wallpaper) -> Unit,
    showAmbientBackdrop: Boolean = true,
    scrollResetToken: Int = 0,
    failedNextPage: Boolean = false,
    onRetryLoadMore: () -> Unit = onLoadMore,
    amoledIds: Set<String> = remember(results) {
        results.filterTo(mutableListOf()) { RotationLogic.isAmoledCandidate(it) }.mapTo(HashSet()) { it.id }
    },
    modifier: Modifier = Modifier,
) {
    var showFilterSheet by remember { mutableStateOf(false) }
    val gridState = rememberLazyGridState()
    LaunchedEffect(scrollResetToken) {
        if (scrollResetToken > 0) {
            gridState.scrollToItem(0)
        }
    }
    LaunchedEffect(gridState, hasMore, isLoading, results.size, failedNextPage) {
        if (!hasMore || isLoading || results.isEmpty() || failedNextPage) return@LaunchedEffect
        snapshotFlow {
            val info = gridState.layoutInfo
            val total = info.totalItemsCount
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            total > 0 && lastVisible >= (total - 6)
        }
            .distinctUntilChanged()
            .filter { it }
            .collect {
                onLoadMore()
            }
    }

    val activeFilterCount = remember(query) {
        var count = 0
        if (query.orientation != null) count++
        if (query.providerFilter != null) count++
        if (query.categoryId != null) count++
        if (query.dominantColor != null) count++
        if (query.sort != SortOption.RELEVANCE) count++
        count
    }

    KromaAmbientBackdrop(modifier = modifier, enabled = showAmbientBackdrop) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Editorial Header & Pill Search Bar
            Column(
                modifier = Modifier
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Text(
                    text = "Explore",
                    style = MaterialTheme.typography.displayMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = "Search free, attribution-ready photography & video",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = query.text,
                        onValueChange = { onQueryChange(query.copy(text = it, page = 1)) },
                        placeholder = {
                            Text(
                                "Search title, creator, NASA…",
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                            )
                        },
                        leadingIcon = {
                            Icon(
                                Icons.Rounded.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        },
                        trailingIcon = {
                            if (query.text.isNotEmpty()) {
                                IconButton(onClick = {
                                    onQueryChange(query.copy(text = "", page = 1))
                                    onSearch()
                                }) {
                                    Icon(Icons.Rounded.Clear, contentDescription = "Clear search")
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(999.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.88f),
                            focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
                            unfocusedBorderColor = Color.White.copy(alpha = 0.12f),
                        ),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("explore_search_input"),
                    )
                    Box(contentAlignment = Alignment.Center) {
                        KromaGlassIconButton(
                            icon = Icons.Rounded.Tune,
                            contentDescription = "Filters and sorting",
                            tint = MaterialTheme.colorScheme.primary,
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
                            circleSize = 44.dp,
                            onClick = { showFilterSheet = true },
                            modifier = Modifier.testTag("explore_filter_button"),
                        )
                        if (activeFilterCount > 0) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .offset(x = (-4).dp, y = 4.dp)
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item(key = "filter_all", contentType = "filter_pill") {
                        KromaFilterPill("All", query.mediaType == null) {
                            onQueryChange(query.copy(mediaType = null, page = 1))
                            onSearch()
                        }
                    }
                    item(key = "filter_images", contentType = "filter_pill") {
                        KromaFilterPill("Images", query.mediaType == MediaType.IMAGE) {
                            onQueryChange(query.copy(mediaType = MediaType.IMAGE, page = 1))
                            onSearch()
                        }
                    }
                    item(key = "filter_video", contentType = "filter_pill") {
                        KromaFilterPill("Video", query.mediaType == MediaType.VIDEO) {
                            onQueryChange(query.copy(mediaType = MediaType.VIDEO, page = 1))
                            onSearch()
                        }
                    }
                    if (query.providerFilter != null) {
                        item(key = "filter_provider_${query.providerFilter}", contentType = "filter_pill") {
                            KromaFilterPill(
                                label = query.providerFilter.replaceFirstChar { it.uppercase() } + " ×",
                                selected = true,
                            ) {
                                onQueryChange(query.copy(providerFilter = null, page = 1))
                                onSearch()
                            }
                        }
                    }
                    items(
                        items = DominantColorBucket.entries,
                        key = { it.key },
                        contentType = { "color_chip" },
                    ) { bucket ->
                        val selected = query.dominantColor.equals(bucket.key, ignoreCase = true)
                        FilterChip(
                            selected = selected,
                            onClick = {
                                onQueryChange(
                                    query.copy(
                                        dominantColor = if (selected) null else bucket.key,
                                        page = 1,
                                    ),
                                )
                                onSearch()
                            },
                            leadingIcon = {
                                Box(
                                    modifier = Modifier
                                        .size(12.dp)
                                        .clip(CircleShape)
                                        .background(Color(bucket.swatchHex)),
                                )
                            },
                            label = { Text(bucket.label.substringBefore(" /")) },
                            shape = RoundedCornerShape(999.dp),
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.86f),
                                selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.20f),
                                selectedLabelColor = MaterialTheme.colorScheme.primary,
                            ),
                            modifier = Modifier.testTag("explore_color_${bucket.key}"),
                        )
                    }
                }
            }

            if (issues.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    issues.forEach { issue ->
                        IssueBanner(
                            message = issue.message,
                            onRetry = if (failedNextPage && results.isNotEmpty()) onRetryLoadMore else onSearch,
                            modifier = Modifier.testTag("explore_issue_${issue.providerId}"),
                        )
                    }
                }
            }

            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Adaptive(minSize = if (gridDensity == GridDensity.COMPACT) 115.dp else 160.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 112.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("explore_grid"),
            ) {
                if (isLoading && results.isEmpty()) {
                    items(8, key = { "explore_skel_$it" }, contentType = { "skeleton" }) { LoadingSkeletonCard() }
                } else if (results.isEmpty()) {
                    val hasIssues = issues.isNotEmpty()
                    item(key = "explore_empty", span = { GridItemSpan(maxLineSpan) }, contentType = "empty_state") {
                        EmptyGalleryState(
                            title = when {
                                hasIssues && issues.all { it.isNotConfigured } -> "API key required"
                                hasIssues && issues.all { it.isOffline } -> "No internet connection"
                                hasIssues && issues.any { it.isRateLimited } -> "Sources are resting"
                                hasIssues -> "Search temporarily unavailable"
                                else -> "No matching wallpapers"
                            },
                            subtitle = when {
                                hasIssues -> issues.joinToString(" ") { it.message }
                                else -> "Try broadening your search terms, clearing filters, or switching providers."
                            },
                            actionLabel = if (hasIssues) "Retry search" else "Reset filters",
                            onAction = {
                                if (!hasIssues) onQueryChange(WallpaperQuery())
                                onSearch()
                            },
                        )
                    }
                } else {
                    val cardThumbSizePx = if (gridDensity == GridDensity.COMPACT) 280 else 384
                    items(results, key = { it.id }, contentType = { "wallpaper_card" }) { wp ->
                        WallpaperGridCard(
                            wallpaper = wp,
                            isFavorite = wp.id in favoriteIds,
                            onClick = { onWallpaperClick(wp) },
                            onToggleFavorite = { onToggleFavorite(wp) },
                            thumbnailSizePx = cardThumbSizePx,
                            isAmoled = wp.id in amoledIds,
                        )
                    }
                    if (hasMore) {
                        item(key = "explore_load_more_item", span = { GridItemSpan(maxLineSpan) }, contentType = "load_more") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp),
                            ) {
                                OutlinedButton(
                                    onClick = if (failedNextPage) onRetryLoadMore else onLoadMore,
                                    enabled = !isLoading,
                                    shape = RoundedCornerShape(999.dp),
                                    border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.16f)),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("explore_load_more"),
                                ) {
                                    Text(
                                        when {
                                            isLoading -> "Loading more…"
                                            failedNextPage -> "Retry loading more"
                                            else -> "Load more results"
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showFilterSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showFilterSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Filter & Sort", style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = { onQueryChange(WallpaperQuery()) }) { Text("Reset") }
                }

                Text("Sort by", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SortOption.entries.forEach { sort ->
                        FilterChip(
                            selected = query.sort == sort,
                            onClick = { onQueryChange(query.copy(sort = sort)) },
                            label = { Text(sort.label) },
                        )
                    }
                }

                Text("Orientation", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        null to "Any",
                        WallpaperOrientation.PORTRAIT to "Portrait",
                        WallpaperOrientation.LANDSCAPE to "Landscape",
                        WallpaperOrientation.SQUARE to "Square",
                    ).forEach { (ori, label) ->
                        FilterChip(
                            selected = query.orientation == ori,
                            onClick = { onQueryChange(query.copy(orientation = ori)) },
                            label = { Text(label) },
                        )
                    }
                }

                Text("Source provider", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        null to "All live sources",
                        "openverse" to "Openverse",
                        "wikimedia" to "Wikimedia",
                        "nasa" to "NASA",
                        "smithsonian" to "Smithsonian",
                        "europeana" to "Europeana",
                    ).forEach { (pid, label) ->
                        FilterChip(
                            selected = query.providerFilter == pid,
                            onClick = { onQueryChange(query.copy(providerFilter = pid, page = 1)) },
                            label = { Text(label) },
                            modifier = Modifier.testTag("explore_provider_${pid ?: "all"}"),
                        )
                    }
                }

                Text("License allow-list", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("cc0" to "CC0", "pdm" to "Public Domain", "by" to "CC BY", "by-sa" to "CC BY-SA").forEach { (slug, label) ->
                        val selected = slug in query.licenseAllowList
                        FilterChip(
                            selected = selected,
                            onClick = {
                                val next = query.licenseAllowList.toMutableSet()
                                if (!next.add(slug)) next.remove(slug)
                                onQueryChange(query.copy(licenseAllowList = next))
                            },
                            label = { Text(label) },
                        )
                    }
                }

                Text("Dominant color", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = query.dominantColor == null,
                        onClick = { onQueryChange(query.copy(dominantColor = null, page = 1)) },
                        label = { Text("Any color") },
                    )
                    DominantColorBucket.entries.forEach { bucket ->
                        val selected = query.dominantColor.equals(bucket.key, ignoreCase = true)
                        FilterChip(
                            selected = selected,
                            onClick = { onQueryChange(query.copy(dominantColor = if (selected) null else bucket.key, page = 1)) },
                            leadingIcon = {
                                Box(
                                    modifier = Modifier
                                        .size(12.dp)
                                        .clip(CircleShape)
                                        .background(Color(bucket.swatchHex)),
                                )
                            },
                            label = { Text(bucket.label) },
                        )
                    }
                }

                Text("Category shortcut", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WallpaperCategories.all.take(8).forEach { cat ->
                        FilterChip(
                            selected = query.categoryId == cat.id,
                            onClick = {
                                onQueryChange(query.copy(categoryId = cat.id, text = cat.query, page = 1))
                            },
                            label = { Text(cat.name) },
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = {
                        showFilterSheet = false
                        onSearch()
                    },
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                ) {
                    Text("Apply filters")
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun KromaFilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        shape = RoundedCornerShape(999.dp),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.86f),
            selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.20f),
            selectedLabelColor = MaterialTheme.colorScheme.primary,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = Color.White.copy(alpha = 0.12f),
            selectedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
        ),
    )
}
