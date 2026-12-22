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
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.example.ui.components.KromaGlassCard
import com.example.ui.components.KromaGlassIconButton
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

    KromaAmbientBackdrop(modifier = modifier) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(160.dp),
            modifier = Modifier
                .fillMaxSize()
                .testTag("collection_detail_screen"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 36.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Top bar & title
            item(key = "collection_detail_header", span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        KromaGlassIconButton(
                            icon = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back to collections",
                            onClick = onBack,
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f),
                            modifier = Modifier.testTag("collection_detail_back_button"),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = collection.name,
                                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = collection.description.ifBlank { "Private collection" },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    // Summary chips
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CollectionStatPill("${items.size} item${if (items.size == 1) "" else "s"}")
                        if (imageItems.isNotEmpty()) {
                            CollectionStatPill(
                                text = "$offlineReadyCount ready offline",
                                accent = offlineReadyCount > 0,
                            )
                        }
                        if (onlineOnlyCount > 0) {
                            CollectionStatPill(
                                text = "$onlineOnlyCount online-only",
                                accent = false,
                            )
                        }
                    }

                    // Primary actions: Rotate & Add Images
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = onRotateCollection,
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("collection_rotate_button"),
                        ) {
                            Icon(Icons.Rounded.AutoMode, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Rotate Collection", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = { showAddDialog = true },
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.20f)),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("collection_add_items_button"),
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Add")
                        }
                    }

                    if (imageItems.size >= 2) {
                        OutlinedButton(
                            onClick = onRotateCollectionDistinct,
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("collection_rotate_distinct_button"),
                        ) {
                            Icon(Icons.Rounded.AutoMode, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Rotate Different (Home ≠ Lock)", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    if (onlineOnlyCount > 0) {
                        KromaGlassCard(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CloudDownload,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "$onlineOnlyCount image${if (onlineOnlyCount == 1) " needs" else "s need"} download for auto-rotation",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = "Tap Set on any image to preview & apply immediately, or download all for offline rotation.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Button(
                                onClick = onDownloadAll,
                                enabled = !isDownloadingAll,
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("collection_download_all_button"),
                            ) {
                                if (isDownloadingAll) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text("Downloading…")
                                } else {
                                    Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Download All ($onlineOnlyCount)")
                                }
                            }
                        }
                    }

                    if (rotationAmoledOnly && hasNonAmoled) {
                        Text(
                            text = "Tip: Rotating this collection will automatically turn off the AMOLED-only filter so all selected images are included.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 4.dp),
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
private fun CollectionStatPill(text: String, accent: Boolean = false) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (accent) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f)
        },
        border = BorderStroke(
            0.6.dp,
            if (accent) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.12f),
        ),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = if (accent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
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
    val model = com.example.ui.components.rememberResolvedArtworkModel(
        localFilePath = wallpaper.localFilePath,
        fallbackUri = wallpaper.thumbnailUri,
    )

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.12f)),
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(0.68f)
            .clip(RoundedCornerShape(22.dp))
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

            // Bottom legibility scrim
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(120.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.55f),
                                Color.Black.copy(alpha = 0.92f),
                            ),
                        ),
                    ),
            )

            // Top-left offline/online status badge
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color.Black.copy(alpha = 0.62f),
                border = BorderStroke(0.6.dp, Color.White.copy(alpha = 0.18f)),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = if (isOfflineReady) Icons.Rounded.CheckCircle else Icons.Rounded.CloudOff,
                        contentDescription = null,
                        tint = if (isOfflineReady) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(12.dp),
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

            // Top-right remove button (48.dp touch target)
            IconButton(
                onClick = onRemove,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(2.dp)
                    .testTag("collection_item_remove_${wallpaper.id}"),
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.60f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Remove ${wallpaper.title} from collection",
                        tint = Color.White,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            // Bottom title and quick Set button
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = wallpaper.title,
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (wallpaper.mediaType == MediaType.IMAGE) {
                    Button(
                        onClick = onPreviewAndSet,
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.92f),
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("collection_item_set_${wallpaper.id}"),
                    ) {
                        Icon(Icons.Rounded.Wallpaper, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Set", style = MaterialTheme.typography.labelLarge)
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
