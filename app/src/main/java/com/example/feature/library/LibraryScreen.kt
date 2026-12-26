package com.example.feature.library

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.semantics.Role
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

private val RowThumbShape = RoundedCornerShape(10.dp)
private val CollectionThumbShape = RoundedCornerShape(12.dp)
private val SubtleDividerColor = Color.White.copy(alpha = 0.06f)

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
            // Minimal header keeping existing primary/onBackground colors
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Library",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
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
                            modifier = Modifier.size(21.dp),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .height(48.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable {
                                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                            }
                            .testTag("library_import_button"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.primary,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.Add,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(15.dp),
                                )
                                Text(
                                    text = "Import",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                            }
                        }
                    }
                }
            }

            // Borderless quiet tab bar with subtle primary indicator (keeps 48dp touch targets)
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                itemsIndexed(tabs, key = { _, label -> label }, contentType = { _, _ -> "library_tab" }) { idx, label ->
                    val selected = tab == idx
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .height(48.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(role = Role.Tab) { tab = idx }
                            .testTag("library_tab_$idx"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier.padding(horizontal = 11.dp),
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                softWrap = false,
                            )
                            Spacer(Modifier.height(4.dp))
                            Box(
                                modifier = Modifier
                                    .width(if (selected) 18.dp else 0.dp)
                                    .height(2.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(
                                        if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                    ),
                            )
                        }
                    }
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = SubtleDividerColor)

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
                                contentPadding = PaddingValues(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 112.dp),
                            ) {
                                itemsIndexed(localMedia, key = { _, it -> it.id }, contentType = { _, _ -> "local_media_row" }) { index, item ->
                                    val model = rememberResolvedArtworkModel(item.managedFilePath, item.sourceUri)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable { onWallpaperClick(item.toWallpaper()) }
                                            .padding(vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        KromaArtworkImage(
                                            model = model,
                                            contentDescription = item.title,
                                            contentScale = ContentScale.Crop,
                                            targetSizePx = 144,
                                            modifier = Modifier
                                                .size(48.dp)
                                                .clip(RowThumbShape),
                                        )
                                        Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                text = item.title,
                                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                                color = MaterialTheme.colorScheme.onBackground,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = "${item.mediaType.name} · ${item.width}×${item.height} · ${formatBytes(item.sizeBytes)}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        IconButton(onClick = { showDeleteConfirm = item }) {
                                            Icon(
                                                Icons.Rounded.Delete,
                                                contentDescription = "Remove managed copy",
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(19.dp),
                                            )
                                        }
                                    }
                                    if (index < localMedia.lastIndex) {
                                        HorizontalDivider(
                                            thickness = 0.5.dp,
                                            color = SubtleDividerColor,
                                            modifier = Modifier.padding(start = 60.dp, end = 8.dp),
                                        )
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
                                contentPadding = PaddingValues(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 112.dp),
                            ) {
                                itemsIndexed(downloads, key = { _, it -> it.id }, contentType = { _, _ -> "download_row" }) { index, dl ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        KromaArtworkImage(
                                            model = dl.thumbnailUri,
                                            contentDescription = dl.title,
                                            contentScale = ContentScale.Crop,
                                            targetSizePx = 144,
                                            modifier = Modifier
                                                .size(48.dp)
                                                .clip(RowThumbShape),
                                        )
                                        Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                text = dl.title,
                                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                                color = MaterialTheme.colorScheme.onBackground,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = "${dl.state.name} · ${formatBytes(dl.downloadedBytes)}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            if (dl.state.name == "DOWNLOADING") {
                                                Spacer(Modifier.height(4.dp))
                                                LinearProgressIndicator(
                                                    progress = { dl.progress / 100f },
                                                    modifier = Modifier.fillMaxWidth(),
                                                )
                                            }
                                        }
                                        IconButton(onClick = { onRemoveDownload(dl) }) {
                                            Icon(
                                                Icons.Rounded.Delete,
                                                contentDescription = "Delete download",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(19.dp),
                                            )
                                        }
                                    }
                                    if (index < downloads.lastIndex) {
                                        HorizontalDivider(
                                            thickness = 0.5.dp,
                                            color = SubtleDividerColor,
                                            modifier = Modifier.padding(start = 60.dp, end = 8.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    3 -> {
                        LazyColumn(
                            contentPadding = PaddingValues(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 112.dp),
                        ) {
                            // Compact single-row actions: New Album + Backup & Restore icon buttons
                            item(key = "col_actions_row", contentType = "action") {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .clip(RoundedCornerShape(999.dp))
                                                .clickable { showCreateColDialog = true }
                                                .testTag("create_collection_button"),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Surface(
                                                shape = RoundedCornerShape(999.dp),
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(36.dp),
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.Center,
                                                    modifier = Modifier.padding(horizontal = 12.dp),
                                                ) {
                                                    Icon(
                                                        Icons.Rounded.Add,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.onPrimary,
                                                        modifier = Modifier.size(16.dp),
                                                    )
                                                    Spacer(Modifier.width(5.dp))
                                                    Text(
                                                        text = "New Album",
                                                        style = MaterialTheme.typography.labelLarge,
                                                        color = MaterialTheme.colorScheme.onPrimary,
                                                        maxLines = 1,
                                                    )
                                                }
                                            }
                                        }
                                        IconButton(
                                            onClick = { backupExportLauncher.launch("kroma_collections_backup.json") },
                                            modifier = Modifier.testTag("export_backup_button"),
                                        ) {
                                            Icon(
                                                Icons.Rounded.FileDownload,
                                                contentDescription = "Backup collections as JSON",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                        IconButton(
                                            onClick = { backupRestoreLauncher.launch(arrayOf("application/json", "*/*")) },
                                            modifier = Modifier.testTag("restore_backup_button"),
                                        ) {
                                            Icon(
                                                Icons.Rounded.FileUpload,
                                                contentDescription = "Restore collections from JSON",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                    }
                                    Text(
                                        text = "JSON backup saves albums & order only; media stays on device.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(start = 4.dp, end = 8.dp, bottom = 6.dp),
                                    )
                                }
                            }

                            if (collections.isEmpty()) {
                                item(key = "col_empty_state", contentType = "empty_state") {
                                    EmptyGalleryState(
                                        title = "No private collections",
                                        subtitle = "Organize wallpapers into albums. Restoring a JSON backup merges safely without touching media files.",
                                    )
                                }
                            } else {
                                itemsIndexed(collections, key = { _, it -> it.id }, contentType = { _, _ -> "collection_row" }) { index, col ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable { onOpenCollection(col) }
                                            .padding(vertical = 8.dp)
                                            .testTag("collection_card_${col.id}"),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        if (!col.coverUri.isNullOrBlank()) {
                                            KromaArtworkImage(
                                                model = col.coverUri,
                                                contentDescription = col.name,
                                                contentScale = ContentScale.Crop,
                                                targetSizePx = 144,
                                                modifier = Modifier
                                                    .size(48.dp)
                                                    .clip(CollectionThumbShape),
                                            )
                                        } else {
                                            Box(
                                                modifier = Modifier
                                                    .size(48.dp)
                                                    .clip(CollectionThumbShape)
                                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.CollectionsBookmark,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(20.dp),
                                                )
                                            }
                                        }
                                        Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                text = col.name,
                                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                                color = MaterialTheme.colorScheme.onBackground,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            val meta = buildString {
                                                append("${col.itemCount} item${if (col.itemCount == 1) "" else "s"}")
                                                if (col.description.isNotBlank()) append(" · ${col.description}")
                                            }
                                            Text(
                                                text = meta,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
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
                                                modifier = Modifier.size(19.dp),
                                            )
                                        }
                                        IconButton(
                                            onClick = { onDeleteCollection(col.id) },
                                            modifier = Modifier.testTag("collection_delete_${col.id}"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Delete,
                                                contentDescription = "Delete collection",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(19.dp),
                                            )
                                        }
                                    }
                                    if (index < collections.lastIndex) {
                                        HorizontalDivider(
                                            thickness = 0.5.dp,
                                            color = SubtleDividerColor,
                                            modifier = Modifier.padding(start = 60.dp, end = 8.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    4 -> {
                        LazyColumn(
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 112.dp),
                        ) {
                            item(key = "history_applied_header", contentType = "section_header") {
                                Text(
                                    text = "Recently Applied",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(bottom = 6.dp),
                                )
                            }
                            if (recentlyApplied.isEmpty()) {
                                item(key = "history_applied_empty", contentType = "empty_note") {
                                    Text(
                                        text = "Wallpapers you apply will appear here.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(bottom = 16.dp),
                                    )
                                }
                            } else {
                                val appliedSlice = recentlyApplied.take(10)
                                itemsIndexed(appliedSlice, key = { _, it -> "app_${it.id}" }, contentType = { _, _ -> "history_row" }) { idx, wp ->
                                    HistoryRow(wp) { onWallpaperClick(wp) }
                                    if (idx < appliedSlice.lastIndex) {
                                        HorizontalDivider(
                                            thickness = 0.5.dp,
                                            color = SubtleDividerColor,
                                            modifier = Modifier.padding(start = 56.dp),
                                        )
                                    }
                                }
                            }
                            item(key = "history_viewed_header", contentType = "section_header") {
                                Text(
                                    text = "Recently Viewed",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 18.dp, bottom = 6.dp),
                                )
                            }
                            if (recentlyViewed.isEmpty()) {
                                item(key = "history_viewed_empty", contentType = "empty_note") {
                                    Text(
                                        text = "Browsed wallpapers appear here for quick offline lookup.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            } else {
                                val viewedSlice = recentlyViewed.take(15)
                                itemsIndexed(viewedSlice, key = { _, it -> "view_${it.id}" }, contentType = { _, _ -> "history_row" }) { idx, wp ->
                                    HistoryRow(wp) { onWallpaperClick(wp) }
                                    if (idx < viewedSlice.lastIndex) {
                                        HorizontalDivider(
                                            thickness = 0.5.dp,
                                            color = SubtleDividerColor,
                                            modifier = Modifier.padding(start = 56.dp),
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
            columns = GridCells.Adaptive(148.dp),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 112.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KromaArtworkImage(
            model = model,
            contentDescription = wp.title,
            contentScale = ContentScale.Crop,
            targetSizePx = 132,
            modifier = Modifier
                .size(44.dp)
                .clip(RowThumbShape),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = wp.title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${wp.providerId} · ${wp.license.licenseName}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
