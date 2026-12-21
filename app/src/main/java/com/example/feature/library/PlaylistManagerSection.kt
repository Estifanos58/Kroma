package com.example.feature.library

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.RotationInterval
import com.example.domain.model.RotationPlaylist
import com.example.domain.model.RotationSchedule
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperTarget
import com.example.domain.policy.RotationLogic
import com.example.ui.components.KromaArtworkImage
import com.example.ui.components.KromaGlassCard
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AutoChangerSection(
    localItems: List<Wallpaper>,
    playlists: List<RotationPlaylist>,
    schedule: RotationSchedule?,
    amoledOnly: Boolean,
    autoFetchAmoled: Boolean,
    onSetAmoledOnly: (Boolean) -> Unit,
    onSetAutoFetchAmoled: (Boolean) -> Unit,
    onSave: (RotationPlaylist, RotationSchedule) -> Unit,
    onDeletePlaylist: (String) -> Unit,
    onAdvanceNow: () -> Unit,
    onTogglePause: () -> Unit,
) {
    val activeIdInit = schedule?.playlistId ?: playlists.firstOrNull()?.id ?: "default_rotation"
    var selectedPlaylistId by remember(playlists.size, schedule?.playlistId) { mutableStateOf(activeIdInit) }
    val currentPlaylist = playlists.firstOrNull { it.id == selectedPlaylistId }
        ?: playlists.firstOrNull()

    var playlistTitle by remember(currentPlaylist?.id) {
        mutableStateOf(currentPlaylist?.title ?: if (amoledOnly) "AMOLED Rotation" else "My Rotation Playlist")
    }
    var orderedIds by remember(currentPlaylist?.id, localItems.size) {
        val availableIds = localItems.map { it.id }.toSet()
        val existingOrdered = currentPlaylist?.itemIds?.filter { it in availableIds }.orEmpty()
        val missing = localItems.map { it.id }.filter { it !in existingOrdered }
        mutableStateOf((existingOrdered + missing).distinct())
    }
    var excludedIds by remember(currentPlaylist?.id) {
        mutableStateOf(currentPlaylist?.excludedIds ?: emptySet())
    }
    var shuffle by remember(currentPlaylist?.id) { mutableStateOf(currentPlaylist?.isShuffle ?: true) }

    var enabled by remember(schedule) { mutableStateOf(schedule?.enabled ?: false) }
    var interval by remember(schedule) { mutableStateOf(schedule?.interval ?: RotationInterval.DAILY) }
    var target by remember(schedule) { mutableStateOf(schedule?.target ?: WallpaperTarget.BOTH) }
    var chargingOnly by remember(schedule) { mutableStateOf(schedule?.chargingOnly ?: false) }
    var batterySaving by remember(schedule) { mutableStateOf(schedule?.batterySavingOnly ?: true) }
    var wifiOnly by remember(schedule) { mutableStateOf(schedule?.wifiOnlyDownloads ?: true) }
    var windowStart by remember(schedule) { mutableIntStateOf(schedule?.scheduleWindowStartHour ?: 0) }
    var windowEnd by remember(schedule) { mutableIntStateOf(schedule?.scheduleWindowEndHour ?: 24) }

    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }

    val fmt = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }
    val itemsById = remember(localItems) { localItems.associateBy { it.id } }
    val amoledCount = remember(localItems) { localItems.count { RotationLogic.isAmoledCandidate(it) } }

    fun moveItem(index: Int, delta: Int) {
        val nextIndex = index + delta
        if (nextIndex !in orderedIds.indices) return
        val mutable = orderedIds.toMutableList()
        val item = mutable.removeAt(index)
        mutable.add(nextIndex, item)
        orderedIds = mutable
    }

    LazyColumn(
        modifier = Modifier.testTag("auto_changer_list"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Status header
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
                    "Uses inexact WorkManager scheduling without exact-alarm permissions. Doze or force-stop may defer execution.",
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

        // Multiple playlists selector & CRUD
        item {
            KromaGlassCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Playlists (${playlists.size.coerceAtLeast(1)})", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    Row {
                        IconButton(onClick = { showRenameDialog = true }) {
                            Icon(Icons.Rounded.Edit, contentDescription = "Rename active playlist", modifier = Modifier.size(18.dp))
                        }
                        if (playlists.size > 1 && currentPlaylist != null) {
                            IconButton(onClick = {
                                val nextId = playlists.firstOrNull { it.id != currentPlaylist.id }?.id ?: "default_rotation"
                                onDeletePlaylist(currentPlaylist.id)
                                selectedPlaylistId = nextId
                            }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Delete active playlist", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                            }
                        }
                        IconButton(
                            onClick = { showCreatePlaylistDialog = true },
                            modifier = Modifier.testTag("playlist_create_button"),
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = "Create new playlist", tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(playlists, key = { it.id }) { pl ->
                        val selected = pl.id == (currentPlaylist?.id ?: selectedPlaylistId)
                        FilterChip(
                            selected = selected,
                            onClick = { selectedPlaylistId = pl.id },
                            label = { Text(pl.title) },
                            shape = RoundedCornerShape(999.dp),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.20f),
                                selectedLabelColor = MaterialTheme.colorScheme.primary,
                            ),
                            modifier = Modifier.testTag("playlist_chip_${pl.id}"),
                        )
                    }
                }

                // Playback Mode: Sequential vs Shuffle
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !shuffle,
                        onClick = { shuffle = false },
                        label = { Text("Sequential order") },
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.testTag("playlist_mode_sequential"),
                    )
                    FilterChip(
                        selected = shuffle,
                        onClick = { shuffle = true },
                        label = { Text("Shuffle (avoid repeats)") },
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.testTag("playlist_mode_shuffle"),
                    )
                }
            }
        }

        // Manual ordering & item exclusion list
        if (orderedIds.isNotEmpty()) {
            item {
                Text("Queue Order & Exclusions (${orderedIds.count { it !in excludedIds }} active)", style = MaterialTheme.typography.titleSmall)
            }
            items(orderedIds.take(25), key = { "q_$it" }) { itemId ->
                val wp = itemsById[itemId] ?: return@items
                val idx = orderedIds.indexOf(itemId)
                val included = itemId !in excludedIds
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = if (included) 0.92f else 0.45f),
                    border = BorderStroke(0.6.dp, Color.White.copy(alpha = 0.08f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = included,
                            onCheckedChange = { checked ->
                                excludedIds = if (checked) excludedIds - itemId else excludedIds + itemId
                            },
                        )
                        KromaArtworkImage(
                            model = wp.localFilePath?.takeIf { File(it).exists() }?.let { File(it) } ?: wp.thumbnailUri,
                            contentDescription = wp.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(wp.title, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                if (RotationLogic.isAmoledCandidate(wp)) "AMOLED match" else wp.providerId,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (RotationLogic.isAmoledCandidate(wp)) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(
                            onClick = { moveItem(idx, -1) },
                            enabled = idx > 0,
                            modifier = Modifier.testTag("playlist_move_up_$idx"),
                        ) {
                            Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move up", modifier = Modifier.size(18.dp))
                        }
                        IconButton(
                            onClick = { moveItem(idx, 1) },
                            enabled = idx < orderedIds.lastIndex,
                            modifier = Modifier.testTag("playlist_move_down_$idx"),
                        ) {
                            Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move down", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }

        // Rotation rules & schedule window
        item {
            KromaGlassCard {
                RotationToggleRow("Enable automatic rotation", "Runs without exact-alarm permission", enabled, "rotation_enabled_switch") { enabled = it }
                RotationToggleRow("AMOLED / Dark wallpapers only", "Filters pool to dark-toned images", amoledOnly, "rotation_amoled_switch", onSetAmoledOnly)
                RotationToggleRow("Auto-download AMOLED if empty", "Fetches open-media dark art", autoFetchAmoled, "rotation_autofetch_switch", onSetAutoFetchAmoled)
                RotationToggleRow("Wi-Fi only auto-downloads", "Avoids background cellular data", wifiOnly, "rotation_wifi_switch") { wifiOnly = it }
                RotationToggleRow("Battery-saving constraint", "Defers when battery is low", batterySaving, "rotation_battery_switch") { batterySaving = it }
                RotationToggleRow("Charging only", "Runs only while plugged in", chargingOnly, "rotation_charging_switch") { chargingOnly = it }

                Text("Active window", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        Triple(0, 24, "All day"),
                        Triple(6, 22, "Day (6–22)"),
                        Triple(20, 7, "Night (20–7)"),
                        Triple(8, 18, "Work (8–18)"),
                    ).forEach { (start, end, label) ->
                        FilterChip(
                            selected = windowStart == start && windowEnd == end,
                            onClick = {
                                windowStart = start
                                windowEnd = end
                            },
                            label = { Text(label) },
                            shape = RoundedCornerShape(999.dp),
                        )
                    }
                }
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
                        val effectiveIds = orderedIds.filter { itemId ->
                            val wp = itemsById[itemId] ?: return@filter false
                            !amoledOnly || RotationLogic.isAmoledCandidate(wp) || itemId in (currentPlaylist?.itemIds.orEmpty())
                        }
                        val pl = RotationPlaylist(
                            id = currentPlaylist?.id ?: selectedPlaylistId,
                            title = playlistTitle.ifBlank { "My Rotation Playlist" },
                            isShuffle = shuffle,
                            itemIds = effectiveIds.ifEmpty { orderedIds },
                            excludedIds = excludedIds,
                            createdAt = currentPlaylist?.createdAt ?: System.currentTimeMillis(),
                        )
                        val activeCount = pl.itemIds.count { it !in pl.excludedIds }
                        val sch = RotationSchedule(
                            playlistId = pl.id,
                            enabled = enabled,
                            paused = false,
                            target = target,
                            interval = interval,
                            wifiOnlyDownloads = wifiOnly,
                            batterySavingOnly = batterySaving,
                            chargingOnly = chargingOnly,
                            avoidRecentCount = (activeCount / 2).coerceIn(1, 5),
                            recentAppliedIds = schedule?.recentAppliedIds ?: emptyList(),
                            lastAppliedId = schedule?.lastAppliedId,
                            lastAppliedAt = schedule?.lastAppliedAt,
                            nextApproximateRunAt = if (enabled) {
                                RotationLogic.calculateNextRunAt(System.currentTimeMillis(), interval, windowStart, windowEnd)
                            } else null,
                            scheduleWindowStartHour = windowStart,
                            scheduleWindowEndHour = windowEnd,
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

    if (showCreatePlaylistDialog) {
        var newName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreatePlaylistDialog = false },
            title = { Text("New Rotation Playlist") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("Playlist name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("playlist_name_input"),
                )
            },
            confirmButton = {
                Button(onClick = {
                    val trimmed = newName.trim().ifBlank { "Playlist ${playlists.size + 1}" }
                    val newId = "pl_${UUID.randomUUID().toString().take(8)}"
                    val pl = RotationPlaylist(
                        id = newId,
                        title = trimmed,
                        isShuffle = shuffle,
                        itemIds = localItems.map { it.id },
                        excludedIds = emptySet(),
                        createdAt = System.currentTimeMillis(),
                    )
                    val sch = (schedule ?: RotationSchedule(
                        playlistId = newId,
                        enabled = false,
                        paused = false,
                        target = target,
                        interval = interval,
                        wifiOnlyDownloads = wifiOnly,
                        batterySavingOnly = batterySaving,
                        chargingOnly = chargingOnly,
                        avoidRecentCount = 2,
                        recentAppliedIds = emptyList(),
                        lastAppliedId = null,
                        lastAppliedAt = null,
                        nextApproximateRunAt = null,
                    )).copy(playlistId = newId)
                    onSave(pl, sch)
                    selectedPlaylistId = newId
                    playlistTitle = trimmed
                    showCreatePlaylistDialog = false
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showCreatePlaylistDialog = false }) { Text("Cancel") } },
        )
    }

    if (showRenameDialog) {
        var draft by remember(playlistTitle) { mutableStateOf(playlistTitle) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Rename Playlist") },
            text = {
                OutlinedTextField(value = draft, onValueChange = { draft = it }, label = { Text("Name") }, singleLine = true)
            },
            confirmButton = {
                Button(onClick = {
                    if (draft.isNotBlank()) playlistTitle = draft.trim()
                    showRenameDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showRenameDialog = false }) { Text("Cancel") } },
        )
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
