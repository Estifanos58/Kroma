package com.example.feature.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.MediaType
import com.example.domain.model.UserCollection
import com.example.domain.model.Wallpaper
import com.example.domain.policy.RotationLogic
import com.example.ui.components.EmptyGalleryState
import com.example.ui.components.KromaAmbientBackdrop
import com.example.ui.components.KromaArtworkImage
import com.example.ui.components.rememberResolvedArtworkModel
import java.io.File

@Composable
fun CollectionDetailScreen(
    collection: UserCollection,
    items: List<Wallpaper>,
    availableCandidates: List<Wallpaper>,
    rotationAmoledOnly: Boolean,
    isDownloadingAll: Boolean,
    onBack: () -> Unit,
    onWallpaperClick: (Wallpaper) -> Unit,
    onPreviewAndSet: (Wallpaper) -> Unit,
    onRemoveItem: (String) -> Unit,
    onAddItems: (List<Wallpaper>) -> Unit,
    onDownloadAll: () -> Unit,
    onRotateCollection: () -> Unit,
    onRotateCollectionDistinct: () -> Unit = onRotateCollection,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)

    var showAddDialog by remember { mutableStateOf(false) }

    val imageItems = remember(items) { items.filter { it.mediaType == MediaType.IMAGE } }
    val offlineReadyIds = remember(imageItems) {
        imageItems.mapNotNull { wp ->
            val p = wp.localFilePath
            if (!p.isNullOrBlank() && File(p).exists()) wp.id else null
        }.toSet()
    }
    val offlineReadyCount = offlineReadyIds.size
    val onlineOnlyCount = (imageItems.size - offlineReadyCount).coerceAtLeast(0)
    val hasNonAmoled = remember(imageItems) {
        imageItems.any { !RotationLogic.isAmoledCandidate(it) }
    }
    val existingIds = remember(items) { items.map { it.id }.toSet() }
    val addableItems = remember(availableCandidates, existingIds) {
        availableCandidates.distinctBy { it.id }.filter { it.id !in existingIds }
    }

    val summaryText = remember(items.size, imageItems.size, offlineReadyCount, onlineOnlyCount) {
        buildList {
            add("${items.size} item${if (items.size == 1) "" else "s"}")
            if (imageItems.isNotEmpty() && offlineReadyCount > 0) add("$offlineReadyCount offline")
            if (onlineOnlyCount > 0) add("$onlineOnlyCount online")
        }.joinToString(" · ")
    }

    KromaAmbientBackdrop(modifier = modifier) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(148.dp),
            modifier = Modifier
                .fillMaxSize()
                .testTag("collection_detail_screen"),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Compact minimalist header + single-row actions
            item(key = "collection_detail_header", span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(top = 4.dp, bottom = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("collection_detail_back_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back to collections",
                                tint = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = collection.name,
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = summaryText,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(
                            onClick = { showAddDialog = true },
                            modifier = Modifier.testTag("collection_add_items_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = "Add images to collection",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }

                    // Compact action row keeping existing theme colors
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .clickable(onClick = onRotateCollection)
                                .testTag("collection_rotate_button"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(38.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                    modifier = Modifier.padding(horizontal = 12.dp),
                                ) {
                                    Icon(
                                        Icons.Rounded.AutoMode,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "Rotate",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }

                        if (imageItems.size >= 2) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable(onClick = onRotateCollectionDistinct)
                                    .testTag("collection_rotate_distinct_button"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = Color.Transparent,
                                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(38.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center,
                                        modifier = Modifier.padding(horizontal = 10.dp),
                                    ) {
                                        Icon(
                                            Icons.Rounded.AutoMode,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(15.dp),
                                        )
                                        Spacer(Modifier.width(5.dp))
                                        Text(
                                            text = "Home ≠ Lock",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Slim inline offline download strip instead of a bulky multi-line card
                    if (onlineOnlyCount > 0) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f))
                                .padding(start = 12.dp, end = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CloudDownload,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "$onlineOnlyCount online-only",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Box(
                                modifier = Modifier
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable(enabled = !isDownloadingAll, onClick = onDownloadAll)
                                    .testTag("collection_download_all_button"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = if (isDownloadingAll) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        if (isDownloadingAll) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(13.dp),
                                                strokeWidth = 2.dp,
                                                color = MaterialTheme.colorScheme.onPrimary,
                                            )
                                            Text(
                                                text = "Saving…",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onPrimary,
                                            )
                                        } else {
                                            Text(
                                                text = "Download ($onlineOnlyCount)",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                                color = MaterialTheme.colorScheme.onPrimary,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (rotationAmoledOnly && hasNonAmoled) {
                        Text(
                            text = "Rotating turns off the AMOLED-only filter automatically.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 8.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (items.isEmpty()) {
                item(key = "collection_detail_empty", span = { GridItemSpan(maxLineSpan) }, contentType = "empty_state") {
                    EmptyGalleryState(
                        title = "This collection is empty",
                        subtitle = "Add images from Explore, Favorites, or your local imports to preview, set as wallpaper, or rotate automatically.",
                        actionLabel = "Add Images",
                        onAction = { showAddDialog = true },
                    )
                }
            } else {
                items(items, key = { it.id }, contentType = { "collection_item" }) { wp ->
                    val isOfflineReady = wp.id in offlineReadyIds
                    CollectionMediaCard(
                        wallpaper = wp,
                        isOfflineReady = isOfflineReady,
                        onOpenDetail = { onWallpaperClick(wp) },
                        onPreviewAndSet = { onPreviewAndSet(wp) },
                        onRemove = { onRemoveItem(wp.id) },
                    )
                }
            }
        }
    }

    if (showAddDialog) {
        AddItemsToCollectionDialog(
            candidates = addableItems,
            onDismiss = { showAddDialog = false },
            onConfirm = { chosen ->
                onAddItems(chosen)
                showAddDialog = false
            },
        )
    }
}

@Composable
private fun CollectionMediaCard(
    wallpaper: Wallpaper,
    isOfflineReady: Boolean,
    onOpenDetail: () -> Unit,
    onPreviewAndSet: () -> Unit,
    onRemove: () -> Unit,
) {
    val model = rememberResolvedArtworkModel(
        localFilePath = wallpaper.localFilePath,
        fallbackUri = wallpaper.thumbnailUri,
    )

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.10f)),
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(0.72f)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onOpenDetail)
            .testTag("collection_item_card_${wallpaper.id}"),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            KromaArtworkImage(
                model = model,
                contentDescription = wallpaper.title,
                contentScale = ContentScale.Crop,
                targetSizePx = 512,
                modifier = Modifier.fillMaxSize(),
            )

            // Compact bottom legibility scrim
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(68.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.45f),
                                Color.Black.copy(alpha = 0.86f),
                            ),
                        ),
                    ),
            )

            // Subtle top-left status pill
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color.Black.copy(alpha = 0.52f),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(7.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(
                        imageVector = if (isOfflineReady) Icons.Rounded.CheckCircle else Icons.Rounded.CloudOff,
                        contentDescription = null,
                        tint = if (isOfflineReady) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.82f),
                        modifier = Modifier.size(10.dp),
                    )
                    Text(
                        text = when {
                            wallpaper.mediaType == MediaType.VIDEO -> "Video"
                            isOfflineReady -> "Ready"
                            else -> "Online"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                    )
                }
            }

            // Minimal top-right remove button (48.dp touch target)
            IconButton(
                onClick = onRemove,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .testTag("collection_item_remove_${wallpaper.id}"),
            ) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.54f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Remove ${wallpaper.title} from collection",
                        tint = Color.White,
                        modifier = Modifier.size(13.dp),
                    )
                }
            }

            // Compact inline title + subtle Set pill (keeps primary/onPrimary colors)
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 4.dp, bottom = 0.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = wallpaper.title,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (wallpaper.mediaType == MediaType.IMAGE) {
                    Box(
                        modifier = Modifier
                            .height(48.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(onClick = onPreviewAndSet)
                            .testTag("collection_item_set_${wallpaper.id}"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.92f),
                        ) {
                            Text(
                                text = "Set",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AddItemsToCollectionDialog(
    candidates: List<Wallpaper>,
    onDismiss: () -> Unit,
    onConfirm: (List<Wallpaper>) -> Unit,
) {
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Images to Collection") },
        text = {
            if (candidates.isEmpty()) {
                Text(
                    text = "All your saved favorites, downloads, and imports are already in this collection. Save more wallpapers from Home or Explore first.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(320.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(candidates, key = { it.id }, contentType = { "candidate_row" }) { wp ->
                        val checked = wp.id in selectedIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    selectedIds = if (checked) selectedIds - wp.id else selectedIds + wp.id
                                }
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { isNowChecked ->
                                    selectedIds = if (isNowChecked) selectedIds + wp.id else selectedIds - wp.id
                                },
                            )
                            val candidateLocalFile = remember(wp.localFilePath) {
                                wp.localFilePath?.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.exists() }
                            }
                            KromaArtworkImage(
                                model = candidateLocalFile ?: wp.thumbnailUri,
                                contentDescription = wp.title,
                                contentScale = ContentScale.Crop,
                                targetSizePx = 160,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(8.dp)),
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(wp.title, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val ready = candidateLocalFile != null
                                Text(
                                    text = if (ready) "Offline ready" else wp.providerId,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (ready) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(candidates.filter { it.id in selectedIds }) },
                enabled = selectedIds.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                modifier = Modifier.testTag("collection_add_confirm_button"),
            ) {
                Text(if (selectedIds.isEmpty()) "Add" else "Add (${selectedIds.size})")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
