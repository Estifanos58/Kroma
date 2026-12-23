package com.example.feature.library

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.CollectionsBookmark
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.toWallpaper
import com.example.domain.model.DownloadRecord
import com.example.domain.model.LocalMedia
import com.example.domain.model.UserCollection
import com.example.domain.model.Wallpaper
import com.example.domain.model.formatBytes
import com.example.domain.policy.RotationLogic
import com.example.ui.components.EmptyGalleryState
import com.example.ui.components.KromaAmbientBackdrop
import com.example.ui.components.KromaArtworkImage
import com.example.ui.components.WallpaperGridCard
import com.example.ui.components.rememberResolvedArtworkModel
import androidx.compose.foundation.background

private val LibraryRowShape = RoundedCornerShape(20.dp)
private val LibraryRowBorder = BorderStroke(0.65.dp, Color.White.copy(alpha = 0.10f))
private val HistoryRowShape = RoundedCornerShape(16.dp)
private val HistoryRowBorder = BorderStroke(0.6.dp, Color.White.copy(alpha = 0.08f))
private val RowThumbShape14 = RoundedCornerShape(14.dp)
private val RowThumbShape12 = RoundedCornerShape(12.dp)
private val RowThumbShape10 = RoundedCornerShape(10.dp)

@Composable
fun LibraryScreen(
    favorites: List<Wallpaper>,
    downloads: List<DownloadRecord>,
    localMedia: List<LocalMedia>,
    collections: List<UserCollection>,
    recentlyViewed: List<Wallpaper>,
    recentlyApplied: List<Wallpaper>,
    favoriteIds: Set<String>,
    onImportUris: (List<Uri>) -> Unit,
    onWallpaperClick: (Wallpaper) -> Unit,
    onToggleFavorite: (Wallpaper) -> Unit,
    onRemoveDownload: (DownloadRecord) -> Unit,
    onDeleteLocalMedia: (LocalMedia) -> Unit,
    onCreateCollection: (String, String) -> Unit,
    onDeleteCollection: (String) -> Unit,
    onOpenCollection: (UserCollection) -> Unit = {},
    onRotateCollection: (UserCollection) -> Unit = {},
    onExportCollectionsToUri: (Uri) -> Unit,
    onRestoreCollectionsFromUri: (Uri) -> Unit,
    onOpenAutoRotation: () -> Unit = {},
    initialTab: Int = 0,
    showAmbientBackdrop: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val tabs = listOf("Favorites", "Imports", "Downloads", "Collections", "History")
    var tab by rememberSaveable(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, tabs.lastIndex)) }
    val subTabStateHolder = rememberSaveableStateHolder()
    var showCreateColDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf<LocalMedia?>(null) }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(10),
        onResult = { uris -> if (uris.isNotEmpty()) onImportUris(uris) },
    )
    val backupExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
        onResult = { uri -> if (uri != null) onExportCollectionsToUri(uri) },
    )
    val backupRestoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri -> if (uri != null) onRestoreCollectionsFromUri(uri) },
    )

    KromaAmbientBackdrop(modifier = modifier, enabled = showAmbientBackdrop) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "Library",
                        style = MaterialTheme.typography.displayMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "Private & offline · No account required",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onOpenAutoRotation,
                        modifier = Modifier.testTag("library_open_auto_rotation_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoMode,
                            contentDescription = "Open Auto-Rotation",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Button(
                        onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        modifier = Modifier.height(48.dp).testTag("library_import_button"),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Import", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(tabs, key = { _, label -> label }, contentType = { _, _ -> "library_tab" }) { idx, label ->
                    val selected = tab == idx
                    Surface(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .height(48.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable { tab = idx }
                            .testTag("library_tab_$idx"),
                        shape = RoundedCornerShape(999.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.20f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.85f)
                        },
                        border = BorderStroke(
                            0.7.dp,
                            if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.10f),
                        ),
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 16.dp)) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                softWrap = false,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(6.dp))

            subTabStateHolder.SaveableStateProvider(key = tab) {
                when (tab) {
                0 -> WallpaperGridTab(
                    items = favorites,
                    favoriteIds = favoriteIds,
                    emptyTitle = "No favorites yet",
                    emptySubtitle = "Tap the heart on any wallpaper to keep it here offline.",
                    onClick = onWallpaperClick,
                    onToggleFavorite = onToggleFavorite,
                )

                1 -> {
                    if (localMedia.isEmpty()) {
                        EmptyGalleryState(
                            title = "No personal imports yet",
                            subtitle = "Import photos or looping videos privately using Android Photo Picker.",
                            actionLabel = "Import from device",
                            onAction = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
                        )
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 112.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(localMedia, key = { it.id }, contentType = { "local_media_row" }) { item ->
                                val model = rememberResolvedArtworkModel(item.managedFilePath, item.sourceUri)
                                Surface(
                                    shape = LibraryRowShape,
                                    color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f),
                                    border = LibraryRowBorder,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(LibraryRowShape)
                                        .clickable { onWallpaperClick(item.toWallpaper()) },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        KromaArtworkImage(
                                            model = model,
                                            contentDescription = item.title,
                                            contentScale = ContentScale.Crop,
                                            targetSizePx = 192,
                                            modifier = Modifier.size(64.dp).clip(RowThumbShape14),
                                        )
                                        Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(
                                                "${item.mediaType.name} · ${item.width}×${item.height} · ${formatBytes(item.sizeBytes)}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        IconButton(onClick = { showDeleteConfirm = item }) {
                                            Icon(Icons.Rounded.Delete, contentDescription = "Remove managed copy", tint = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                2 -> {
                    if (downloads.isEmpty()) {
                        EmptyGalleryState(
                            title = "No downloads yet",
                            subtitle = "Download rights-verified images or videos from Explore for offline viewing and auto-rotation.",
                        )
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 112.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(downloads, key = { it.id }, contentType = { "download_row" }) { dl ->
                                Surface(
                                    shape = LibraryRowShape,
                                    color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f),
                                    border = LibraryRowBorder,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                        KromaArtworkImage(
                                            model = dl.thumbnailUri,
                                            contentDescription = dl.title,
                                            contentScale = ContentScale.Crop,
                                            targetSizePx = 168,
                                            modifier = Modifier.size(56.dp).clip(RowThumbShape12),
                                        )
                                        Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(dl.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(
                                                "${dl.state.name} · ${formatBytes(dl.downloadedBytes)}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            if (dl.state.name == "DOWNLOADING") {
                                                Spacer(Modifier.height(4.dp))
                                                LinearProgressIndicator(progress = { dl.progress / 100f }, modifier = Modifier.fillMaxWidth())
                                            }
                                        }
                                        IconButton(onClick = { onRemoveDownload(dl) }) {
                                            Icon(Icons.Rounded.Delete, contentDescription = "Delete download")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                3 -> {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 112.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        item(key = "col_create_button", contentType = "action") {
                            Button(
                                onClick = { showCreateColDialog = true },
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("create_collection_button"),
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("New Private Album")
                            }
                        }
                        item(key = "col_backup_actions", contentType = "action") {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(
                                    onClick = { backupExportLauncher.launch("kroma_collections_backup.json") },
                                    shape = RoundedCornerShape(999.dp),
                                    border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.16f)),
                                    modifier = Modifier.weight(1f).height(48.dp).testTag("export_backup_button"),
                                ) {
                                    Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Backup JSON")
                                }
                                OutlinedButton(
                                    onClick = { backupRestoreLauncher.launch(arrayOf("application/json", "*/*")) },
                                    shape = RoundedCornerShape(999.dp),
                                    border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.16f)),
                                    modifier = Modifier.weight(1f).height(48.dp).testTag("restore_backup_button"),
                                ) {
                                    Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Restore JSON")
                                }
                            }
                        }
                        item(key = "col_backup_note", contentType = "note") {
                            Text(
                                text = "Metadata-only backup: exports album names, item order, and favorites. Image/video files stay on device and are not embedded.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                        }
                        if (collections.isEmpty()) {
                            item(key = "col_empty_state", contentType = "empty_state") {
                                EmptyGalleryState(
                                    title = "No private collections",
                                    subtitle = "Organize wallpapers into albums. Restoring a metadata-only JSON backup merges existing data safely and skips missing media references.",
                                )
                            }
                        } else {
                            items(collections, key = { it.id }, contentType = { "collection_row" }) { col ->
                                Surface(
                                    shape = LibraryRowShape,
                                    color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f),
                                    border = LibraryRowBorder,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(LibraryRowShape)
                                        .clickable { onOpenCollection(col) }
                                        .testTag("collection_card_${col.id}"),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        if (!col.coverUri.isNullOrBlank()) {
                                            KromaArtworkImage(
                                                model = col.coverUri,
                                                contentDescription = col.name,
                                                contentScale = ContentScale.Crop,
                                                targetSizePx = 168,
                                                modifier = Modifier
                                                    .size(56.dp)
                                                    .clip(RowThumbShape14),
                                            )
                                        } else {
                                            Box(
                                                modifier = Modifier
                                                    .size(56.dp)
                                                    .clip(RowThumbShape14)
                                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.CollectionsBookmark,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                )
                                            }
                                        }
                                        Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                text = col.name,
                                                style = MaterialTheme.typography.titleMedium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = "${col.itemCount} item${if (col.itemCount == 1) "" else "s"} · ${col.description.ifBlank { "Private album" }}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = if (col.itemCount > 0) "Tap to view, set, or rotate" else "Tap to add images",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                        IconButton(
                                            onClick = { onRotateCollection(col) },
                                            modifier = Modifier.testTag("collection_rotate_${col.id}"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.AutoMode,
                                                contentDescription = "Configure rotation for ${col.name}",
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                        IconButton(
                                            onClick = { onDeleteCollection(col.id) },
                                            modifier = Modifier.testTag("collection_delete_${col.id}"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Delete,
                                                contentDescription = "Delete collection",
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                4 -> {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 112.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        item(key = "history_applied_header", contentType = "section_header") {
                            Text("Recently Applied", style = MaterialTheme.typography.titleMedium)
                        }
                        if (recentlyApplied.isEmpty()) {
                            item(key = "history_applied_empty", contentType = "empty_note") {
                                Text("Wallpapers you apply will appear here.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        } else {
                            items(recentlyApplied.take(10), key = { "app_${it.id}" }, contentType = { "history_row" }) { wp ->
                                HistoryRow(wp) { onWallpaperClick(wp) }
                            }
                        }
                        item(key = "history_viewed_header", contentType = "section_header") {
                            Text("Recently Viewed", style = MaterialTheme.typography.titleMedium)
                        }
                        if (recentlyViewed.isEmpty()) {
                            item(key = "history_viewed_empty", contentType = "empty_note") {
                                Text("Browsed wallpapers appear here for quick offline lookup.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        } else {
                            items(recentlyViewed.take(15), key = { "view_${it.id}" }, contentType = { "history_row" }) { wp ->
                                HistoryRow(wp) { onWallpaperClick(wp) }
                            }
                        }
                    }
                }
            }
            }
        }
    }

    if (showCreateColDialog) {
        var name by remember { mutableStateOf("") }
        var desc by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateColDialog = false },
            title = { Text("New Private Collection") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Album name") }, singleLine = true)
                    OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Description (optional)") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (name.isNotBlank()) onCreateCollection(name, desc)
                    showCreateColDialog = false
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showCreateColDialog = false }) { Text("Cancel") } },
        )
    }

    showDeleteConfirm?.let { item ->
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = null },
            title = { Text("Remove App Copy?") },
            text = { Text("This deletes Kroma's private copy of \"${item.title}\". Your original gallery photo/video is never touched.") },
            confirmButton = {
                Button(onClick = {
                    onDeleteLocalMedia(item)
                    showDeleteConfirm = null
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { showDeleteConfirm = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun WallpaperGridTab(
    items: List<Wallpaper>,
    favoriteIds: Set<String>,
    emptyTitle: String,
    emptySubtitle: String,
    onClick: (Wallpaper) -> Unit,
    onToggleFavorite: (Wallpaper) -> Unit,
) {
    if (items.isEmpty()) {
        EmptyGalleryState(title = emptyTitle, subtitle = emptySubtitle)
    } else {
        val amoledIds = remember(items) {
            items.filterTo(mutableListOf()) { RotationLogic.isAmoledCandidate(it) }.mapTo(HashSet()) { it.id }
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(160.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 112.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(items, key = { it.id }, contentType = { "wallpaper_card" }) { wp ->
                WallpaperGridCard(
                    wallpaper = wp,
                    isFavorite = wp.id in favoriteIds,
                    onClick = { onClick(wp) },
                    onToggleFavorite = { onToggleFavorite(wp) },
                    thumbnailSizePx = 384,
                    isAmoled = wp.id in amoledIds,
                )
            }
        }
    }
}

@Composable
private fun HistoryRow(wp: Wallpaper, onClick: () -> Unit) {
    val model = rememberResolvedArtworkModel(wp.localFilePath, wp.thumbnailUri)
    Surface(
        shape = HistoryRowShape,
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f),
        border = HistoryRowBorder,
        modifier = Modifier
            .fillMaxWidth()
            .clip(HistoryRowShape)
            .clickable(onClick = onClick),
    ) {
        Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            KromaArtworkImage(
                model = model,
                contentDescription = wp.title,
                contentScale = ContentScale.Crop,
                targetSizePx = 160,
                modifier = Modifier.size(50.dp).clip(RowThumbShape10),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(wp.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${wp.providerId} · ${wp.license.licenseName}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
