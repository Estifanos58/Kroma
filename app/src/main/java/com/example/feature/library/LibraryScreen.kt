package com.example.feature.library

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import coil.compose.AsyncImage
import com.example.data.local.toWallpaper
import com.example.domain.model.DownloadRecord
import com.example.domain.model.LocalMedia
import com.example.domain.model.RotationInterval
import com.example.domain.model.RotationPlaylist
import com.example.domain.model.RotationSchedule
import com.example.domain.model.UserCollection
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperTarget
import com.example.domain.model.formatBytes
import com.example.domain.policy.RotationLogic
import com.example.ui.components.EmptyGalleryState
import com.example.ui.components.KromaAmbientBackdrop
import com.example.ui.components.KromaGlassCard
import com.example.ui.components.WallpaperGridCard
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LibraryScreen(
    favorites: List<Wallpaper>,
    downloads: List<DownloadRecord>,
    downloadedWallpapers: List<Wallpaper>,
    localMedia: List<LocalMedia>,
    collections: List<UserCollection>,
    recentlyViewed: List<Wallpaper>,
    recentlyApplied: List<Wallpaper>,
    playlists: List<RotationPlaylist>,
    schedule: RotationSchedule?,
    rotationAmoledOnly: Boolean,
    rotationAutoFetchAmoled: Boolean,
    favoriteIds: Set<String>,
    onImportUris: (List<Uri>) -> Unit,
    onWallpaperClick: (Wallpaper) -> Unit,
    onToggleFavorite: (Wallpaper) -> Unit,
    onRemoveDownload: (DownloadRecord) -> Unit,
    onDeleteLocalMedia: (LocalMedia) -> Unit,
    onCreateCollection: (String, String) -> Unit,
    onDeleteCollection: (String) -> Unit,
    onExportCollectionsJson: () -> Unit,
    onSavePlaylistAndSchedule: (RotationPlaylist, RotationSchedule) -> Unit,
    onSetRotationAmoledOnly: (Boolean) -> Unit,
    onSetRotationAutoFetchAmoled: (Boolean) -> Unit,
    onAdvanceRotationNow: () -> Unit,
    onToggleRotationPause: () -> Unit,
    initialTab: Int = 0,
    modifier: Modifier = Modifier,
) {
    var tab by remember(initialTab) { mutableIntStateOf(initialTab) }
    var showCreateColDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf<LocalMedia?>(null) }
    val tabs = listOf("Favorites", "Imports", "Downloads", "Collections", "History", "Auto Changer")

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(10),
        onResult = { uris -> if (uris.isNotEmpty()) onImportUris(uris) },
    )

    KromaAmbientBackdrop(modifier = modifier) {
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

            // Sleek pill tab bar
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(tabs) { idx, label ->
                    val selected = tab == idx
                    Surface(
                        modifier = Modifier
                            .height(40.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable { tab = idx },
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
                            items(localMedia, key = { it.id }) { item ->
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f),
                                    border = BorderStroke(0.65.dp, Color.White.copy(alpha = 0.10f)),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(20.dp))
                                        .clickable { onWallpaperClick(item.toWallpaper()) },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        AsyncImage(
                                            model = item.managedFilePath?.let { File(it) } ?: item.sourceUri,
                                            contentDescription = item.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.size(64.dp).clip(RoundedCornerShape(14.dp)),
                                        )
                                        Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(
                                                "${item.mediaType.name} · ${formatBytes(item.sizeBytes)} · ${if (item.isManagedCopy) "Private copy" else "URI link"}",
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
                            items(downloads, key = { it.id }) { dl ->
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f),
                                    border = BorderStroke(0.65.dp, Color.White.copy(alpha = 0.10f)),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                        AsyncImage(
                                            model = dl.thumbnailUri,
                                            contentDescription = dl.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)),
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
                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                Button(
                                    onClick = { showCreateColDialog = true },
                                    shape = RoundedCornerShape(999.dp),
                                    modifier = Modifier.weight(1f).height(48.dp).testTag("create_collection_button"),
                                ) {
                                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("New Album")
                                }
                                OutlinedButton(
                                    onClick = onExportCollectionsJson,
                                    shape = RoundedCornerShape(999.dp),
                                    border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.16f)),
                                    modifier = Modifier.weight(1f).height(48.dp),
                                ) {
                                    Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Export JSON")
                                }
                            }
                        }
                        if (collections.isEmpty()) {
                            item {
                                EmptyGalleryState(
                                    title = "No private collections",
                                    subtitle = "Organize wallpapers into albums. Metadata can be backed up locally as JSON.",
                                )
                            }
                        } else {
                            items(collections, key = { it.id }) { col ->
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f),
                                    border = BorderStroke(0.65.dp, Color.White.copy(alpha = 0.10f)),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(col.name, style = MaterialTheme.typography.titleMedium)
                                            Text("${col.itemCount} items · ${col.description.ifBlank { "Private album" }}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        IconButton(onClick = { onDeleteCollection(col.id) }) {
                                            Icon(Icons.Rounded.Delete, contentDescription = "Delete collection")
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
                        item { Text("Recently Applied", style = MaterialTheme.typography.titleMedium) }
                        if (recentlyApplied.isEmpty()) {
                            item { Text("Wallpapers you apply will appear here.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        } else {
                            items(recentlyApplied.take(10), key = { "app_${it.id}" }) { wp ->
                                HistoryRow(wp) { onWallpaperClick(wp) }
                            }
                        }
                        item { Text("Recently Viewed", style = MaterialTheme.typography.titleMedium) }
                        if (recentlyViewed.isEmpty()) {
                            item { Text("Browsed wallpapers appear here for quick offline lookup.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        } else {
                            items(recentlyViewed.take(15), key = { "view_${it.id}" }) { wp ->
                                HistoryRow(wp) { onWallpaperClick(wp) }
                            }
                        }
                    }
                }

                5 -> {
                    val localCandidates = remember(localMedia, downloadedWallpapers) {
                        (localMedia
                            .filter { !it.managedFilePath.isNullOrBlank() && it.mediaType.name == "IMAGE" }
                            .map { it.toWallpaper() } + downloadedWallpapers)
                            .distinctBy { it.id }
                    }
                    AutoChangerSection(
                        localItems = localCandidates,
                        existingPlaylist = playlists.firstOrNull(),
                        schedule = schedule,
                        amoledOnly = rotationAmoledOnly,
                        autoFetchAmoled = rotationAutoFetchAmoled,
                        onSetAmoledOnly = onSetRotationAmoledOnly,
                        onSetAutoFetchAmoled = onSetRotationAutoFetchAmoled,
                        onSave = onSavePlaylistAndSchedule,
                        onAdvanceNow = onAdvanceRotationNow,
                        onTogglePause = onToggleRotationPause,
                    )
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
        LazyVerticalGrid(
            columns = GridCells.Adaptive(160.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 112.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(items, key = { it.id }) { wp ->
                WallpaperGridCard(
                    wallpaper = wp,
                    isFavorite = wp.id in favoriteIds,
                    onClick = { onClick(wp) },
                    onToggleFavorite = { onToggleFavorite(wp) },
                )
            }
        }
    }
}

@Composable
private fun HistoryRow(wp: Wallpaper, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f),
        border = BorderStroke(0.6.dp, Color.White.copy(alpha = 0.08f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
    ) {
        Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(
                model = wp.localFilePath?.let { File(it) } ?: wp.thumbnailUri,
                contentDescription = wp.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(50.dp).clip(RoundedCornerShape(10.dp)),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(wp.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${wp.providerId} · ${wp.license.licenseName}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AutoChangerSection(
    localItems: List<Wallpaper>,
    existingPlaylist: RotationPlaylist?,
    schedule: RotationSchedule?,
    amoledOnly: Boolean,
    autoFetchAmoled: Boolean,
    onSetAmoledOnly: (Boolean) -> Unit,
    onSetAutoFetchAmoled: (Boolean) -> Unit,
    onSave: (RotationPlaylist, RotationSchedule) -> Unit,
    onAdvanceNow: () -> Unit,
    onTogglePause: () -> Unit,
) {
    var enabled by remember(schedule) { mutableStateOf(schedule?.enabled ?: false) }
    var shuffle by remember(existingPlaylist) { mutableStateOf(existingPlaylist?.isShuffle ?: true) }
    var interval by remember(schedule) { mutableStateOf(schedule?.interval ?: RotationInterval.DAILY) }
    var target by remember(schedule) { mutableStateOf(schedule?.target ?: WallpaperTarget.BOTH) }
    var chargingOnly by remember(schedule) { mutableStateOf(schedule?.chargingOnly ?: false) }
    var batterySaving by remember(schedule) { mutableStateOf(schedule?.batterySavingOnly ?: true) }
    var wifiOnly by remember(schedule) { mutableStateOf(schedule?.wifiOnlyDownloads ?: true) }
    val fmt = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }

    val amoledCount = remember(localItems) { localItems.count { RotationLogic.isAmoledCandidate(it) } }
    val eligibleIds = remember(localItems, amoledOnly) {
        localItems
            .filter { !amoledOnly || RotationLogic.isAmoledCandidate(it) }
            .map { it.id }
            .distinct()
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            KromaGlassCard {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.AutoMode, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    }
                    Column(Modifier.weight(1f)) {
                        Text("AMOLED Auto Changer", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                        val statusText = when {
                            schedule?.paused == true -> "Paused"
                            schedule?.enabled == true -> "Active · ${schedule.interval.label}"
                            else -> "Disabled"
                        }
                        val statusColor = when {
                            schedule?.paused == true -> MaterialTheme.colorScheme.tertiary
                            schedule?.enabled == true -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(statusColor))
                            Text(statusText, style = MaterialTheme.typography.labelSmall, color = statusColor)
                        }
                    }
                }
                Text(
                    "Automatically switches wallpapers daily or hourly using inexact WorkManager scheduling. Doze, battery saver, or force-stop may defer execution.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Pool: ${localItems.size}", style = MaterialTheme.typography.labelMedium)
                    Text("AMOLED matched: $amoledCount", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
                schedule?.lastAppliedAt?.let {
                    Text("Last changed: ${fmt.format(Date(it))}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                schedule?.nextApproximateRunAt?.let {
                    Text("Next approx.: ${fmt.format(Date(it))}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        item {
            KromaGlassCard {
                RotationToggleRow(
                    title = "Enable automatic rotation",
                    subtitle = "Runs in the background without exact-alarm permission",
                    checked = enabled,
                    testTag = "rotation_enabled_switch",
                    onChange = { enabled = it },
                )
                RotationToggleRow(
                    title = "AMOLED / Dark wallpapers only",
                    subtitle = "Filters rotation pool to true-black & dark-toned images",
                    checked = amoledOnly,
                    testTag = "rotation_amoled_switch",
                    onChange = onSetAmoledOnly,
                )
                RotationToggleRow(
                    title = "Auto-download AMOLED if pool is empty",
                    subtitle = "Fetches rights-verified dark images via open-media APIs",
                    checked = autoFetchAmoled,
                    testTag = "rotation_autofetch_switch",
                    onChange = onSetAutoFetchAmoled,
                )
                RotationToggleRow(
                    title = "Wi-Fi only auto-downloads",
                    subtitle = "Prevents background cellular usage when fetching AMOLED art",
                    checked = wifiOnly,
                    testTag = "rotation_wifi_switch",
                    onChange = { wifiOnly = it },
                )
                RotationToggleRow(
                    title = "Shuffle with repeat avoidance",
                    subtitle = "Avoids repeating recently applied wallpapers",
                    checked = shuffle,
                    testTag = "rotation_shuffle_switch",
                    onChange = { shuffle = it },
                )
                RotationToggleRow(
                    title = "Battery-saving constraint",
                    subtitle = "Defers rotation when battery is low",
                    checked = batterySaving,
                    testTag = "rotation_battery_switch",
                    onChange = { batterySaving = it },
                )
                RotationToggleRow(
                    title = "Charging only",
                    subtitle = "Runs only while plugged into power",
                    checked = chargingOnly,
                    testTag = "rotation_charging_switch",
                    onChange = { chargingOnly = it },
                )
            }
        }

        item {
            KromaGlassCard {
                Text("Interval (approximate)", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RotationInterval.entries.forEach { iv ->
                        FilterChip(
                            selected = interval == iv,
                            onClick = { interval = iv },
                            label = { Text(iv.label) },
                            shape = RoundedCornerShape(999.dp),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.20f),
                                selectedLabelColor = MaterialTheme.colorScheme.primary,
                            ),
                            modifier = Modifier.testTag("rotation_interval_${iv.name}"),
                        )
                    }
                }
                Text("Target screen", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WallpaperTarget.entries.forEach { t ->
                        FilterChip(
                            selected = target == t,
                            onClick = { target = t },
                            label = { Text(t.name.lowercase().replaceFirstChar { it.uppercase() }) },
                            shape = RoundedCornerShape(999.dp),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.20f),
                                selectedLabelColor = MaterialTheme.colorScheme.primary,
                            ),
                            modifier = Modifier.testTag("rotation_target_${t.name}"),
                        )
                    }
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        val pl = RotationPlaylist(
                            id = existingPlaylist?.id ?: "default_rotation",
                            title = if (amoledOnly) "AMOLED Rotation" else "My Rotation Playlist",
                            isShuffle = shuffle,
                            itemIds = eligibleIds,
                            excludedIds = existingPlaylist?.excludedIds ?: emptySet(),
                            createdAt = existingPlaylist?.createdAt ?: System.currentTimeMillis(),
                        )
                        val sch = RotationSchedule(
                            playlistId = pl.id,
                            enabled = enabled,
                            paused = false,
                            target = target,
                            interval = interval,
                            wifiOnlyDownloads = wifiOnly,
                            batterySavingOnly = batterySaving,
                            chargingOnly = chargingOnly,
                            avoidRecentCount = (eligibleIds.size / 2).coerceIn(1, 5),
                            recentAppliedIds = schedule?.recentAppliedIds ?: emptyList(),
                            lastAppliedId = schedule?.lastAppliedId,
                            lastAppliedAt = schedule?.lastAppliedAt,
                            nextApproximateRunAt = if (enabled) {
                                RotationLogic.calculateNextRunAt(System.currentTimeMillis(), interval)
                            } else null,
                        )
                        onSave(pl, sch)
                    },
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.weight(1f).height(50.dp).testTag("save_schedule_button"),
                ) {
                    Text("Save Schedule")
                }
                OutlinedButton(
                    onClick = onTogglePause,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.18f)),
                    modifier = Modifier.height(50.dp).testTag("pause_rotation_button"),
                ) {
                    Icon(if (schedule?.paused == true) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, contentDescription = "Pause or resume")
                }
                OutlinedButton(
                    onClick = onAdvanceNow,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.18f)),
                    modifier = Modifier.height(50.dp).testTag("rotate_now_button"),
                ) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = "Next wallpaper now")
                }
            }
        }
    }
}

@Composable
private fun RotationToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .padding(vertical = 3.dp)
            .testTag(testTag),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
