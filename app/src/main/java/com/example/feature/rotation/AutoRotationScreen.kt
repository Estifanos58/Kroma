package com.example.feature.rotation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material.icons.rounded.WarningAmber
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.RotationInterval
import com.example.domain.model.RotationPlaylist
import com.example.domain.model.RotationSchedule
import com.example.domain.model.ScreenWallpaperState
import com.example.domain.model.UserCollection
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperTarget
import com.example.domain.policy.RotationLogic
import com.example.platform.scheduling.RotationScheduler
import com.example.ui.components.KromaAmbientBackdrop
import com.example.ui.components.KromaArtworkImage
import com.example.ui.components.KromaGlassCard
import com.example.ui.components.KromaGlassIconButton
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AutoRotationScreen(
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
    onBack: () -> Unit,
    collections: List<UserCollection> = emptyList(),
    onUseCollectionForRotation: (UserCollection) -> Unit = {},
    onDownloadCollectionOffline: (String) -> Unit = {},
    lockSchedule: RotationSchedule? = null,
    homeState: ScreenWallpaperState? = null,
    lockState: ScreenWallpaperState? = null,
    allWallpapers: List<Wallpaper> = localItems,
    nowMsProvider: () -> Long = { System.currentTimeMillis() },
    onSaveSlot: ((slotId: Int, playlist: RotationPlaylist, schedule: RotationSchedule) -> Unit)? = null,
    onAdvanceSlotNow: ((slotId: Int) -> Unit)? = null,
    onToggleSlotPause: ((slotId: Int) -> Unit)? = null,
    onUseCollectionForSlot: ((UserCollection, Int) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)

    var activeSlotId by remember { mutableIntStateOf(RotationScheduler.SLOT_HOME) }
    val isLockActive = activeSlotId == RotationScheduler.SLOT_LOCK
    val activeSchedule = if (isLockActive) lockSchedule else schedule
    val slotDefaultTarget = if (isLockActive) WallpaperTarget.LOCK else WallpaperTarget.HOME
    val activeSlotLabel = if (isLockActive) "Lock Screen" else "Home Screen"
    val activeSlotShort = if (isLockActive) "Lock" else "Home"

    val otherSlotId = if (isLockActive) RotationScheduler.SLOT_HOME else RotationScheduler.SLOT_LOCK
    val otherSchedule = if (isLockActive) schedule else lockSchedule
    val visiblePlaylists = remember(playlists, activeSlotId, activeSchedule?.playlistId) {
        playlists.filter { pl ->
            val owner = RotationScheduler.ownerSlotForPlaylistId(pl.id)
            owner == null || owner == activeSlotId || pl.id == activeSchedule?.playlistId
        }
    }

    val schedulePlaylistMissing = activeSchedule != null &&
        activeSchedule.playlistId.isNotBlank() &&
        playlists.isNotEmpty() &&
        playlists.none { it.id == activeSchedule.playlistId }

    val activeIdInit = activeSchedule?.playlistId
        ?.takeIf { id -> playlists.any { it.id == id } }
        ?: visiblePlaylists.firstOrNull()?.id
        ?: RotationScheduler.slotPlaylistId("default_rotation", activeSlotId)

    var selectedPlaylistId by remember(activeSlotId, playlists.size, activeSchedule?.playlistId) {
        mutableStateOf(activeIdInit)
    }
    val currentPlaylist = playlists.firstOrNull { it.id == selectedPlaylistId }
        ?: visiblePlaylists.firstOrNull()
        ?: playlists.firstOrNull()

    var playlistTitle by remember(activeSlotId, currentPlaylist?.id) {
        mutableStateOf(currentPlaylist?.title ?: if (amoledOnly) "AMOLED Rotation" else "My Rotation Playlist")
    }
    val linkedCollectionId = currentPlaylist?.id?.let { RotationScheduler.collectionIdFromPlaylistId(it) }
    val isCollectionPlaylist = linkedCollectionId != null

    var orderedIds by remember(activeSlotId, currentPlaylist?.id, currentPlaylist?.itemIds, localItems.size) {
        val availableIds = localItems.map { it.id }.toSet()
        val existingOrdered = currentPlaylist?.itemIds?.filter { it in availableIds }.orEmpty()
        if (isCollectionPlaylist) {
            mutableStateOf(existingOrdered.distinct())
        } else {
            val missing = localItems.map { it.id }.filter { it !in existingOrdered }
            mutableStateOf((existingOrdered + missing).distinct())
        }
    }
    var excludedIds by remember(activeSlotId, currentPlaylist?.id) {
        mutableStateOf(currentPlaylist?.excludedIds ?: emptySet())
    }
    var shuffle by remember(activeSlotId, currentPlaylist?.id) {
        mutableStateOf(currentPlaylist?.isShuffle ?: true)
    }
    val pendingCollectionDownloadCount = remember(currentPlaylist, localItems) {
        if (!isCollectionPlaylist) 0
        else {
            val localIds = localItems.map { it.id }.toSet()
            currentPlaylist.itemIds.count { it !in localIds }
        }
    }

    var enabled by remember(activeSlotId, activeSchedule) { mutableStateOf(activeSchedule?.enabled ?: false) }
    var interval by remember(activeSlotId, activeSchedule) { mutableStateOf(activeSchedule?.interval ?: RotationInterval.DAILY) }
    var avoidRecentCount by remember(activeSlotId, activeSchedule) {
        mutableIntStateOf((activeSchedule?.avoidRecentCount ?: 3).coerceIn(1, 20))
    }
    var chargingOnly by remember(activeSlotId, activeSchedule) { mutableStateOf(activeSchedule?.chargingOnly ?: false) }
    var batterySaving by remember(activeSlotId, activeSchedule) { mutableStateOf(activeSchedule?.batterySavingOnly ?: true) }
    var wifiOnly by remember(activeSlotId, activeSchedule) { mutableStateOf(activeSchedule?.wifiOnlyDownloads ?: true) }
    var windowStart by remember(activeSlotId, activeSchedule) { mutableIntStateOf(activeSchedule?.scheduleWindowStartHour ?: 0) }
    var windowEnd by remember(activeSlotId, activeSchedule) { mutableIntStateOf(activeSchedule?.scheduleWindowEndHour ?: 24) }

    var showQueueItems by remember(activeSlotId, currentPlaylist?.id) { mutableStateOf(false) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }

    val fmt = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }
    val itemsById = remember(localItems) { localItems.associateBy { it.id } }
    val allById = remember(allWallpapers, localItems) {
        (allWallpapers + localItems).associateBy { it.id }
    }
    val playlistsById = remember(playlists) { playlists.associateBy { it.id } }
    val amoledCount = remember(localItems) { localItems.count { RotationLogic.isAmoledCandidate(it) } }
    val isAllDay = windowStart <= 0 && windowEnd >= 24
    val isOvernightWindow = !isAllDay && windowStart > windowEnd
    val nowMs = remember(homeState, lockState, schedule, lockSchedule, activeSlotId) { nowMsProvider() }

    val homeWallpaperId = homeState?.currentWallpaperId ?: schedule?.lastHomeAppliedId ?: schedule?.lastAppliedId
    val lockWallpaperId = lockState?.currentWallpaperId ?: lockSchedule?.lastLockAppliedId ?: lockSchedule?.lastAppliedId
    val homeWallpaper = homeWallpaperId?.let { allById[it] }
    val lockWallpaper = lockWallpaperId?.let { allById[it] }
    val homeLastSetAt = homeState?.lastSetAt ?: schedule?.lastAppliedAt
    val lockLastSetAt = lockState?.lastSetAt ?: lockSchedule?.lastAppliedAt

    fun moveItem(index: Int, delta: Int) {
        val nextIndex = index + delta
        if (nextIndex !in orderedIds.indices) return
        val mutable = orderedIds.toMutableList()
        val item = mutable.removeAt(index)
        mutable.add(nextIndex, item)
        orderedIds = mutable
    }

    fun formatHour(h: Int): String = String.format(Locale.US, "%02d:00", h.coerceIn(0, 24))

    KromaAmbientBackdrop(modifier = modifier) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val sideBySide = maxWidth >= 600.dp
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("auto_rotation_screen"),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 36.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
            // Top App Bar
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    KromaGlassIconButton(
                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        onClick = onBack,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f),
                        modifier = Modifier.testTag("auto_rotation_back_button"),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Auto-Rotation",
                            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = "Independent timers & previews for Home and Lock",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Separate Screen Status Cards (Home & Lock)
            if (sideBySide) {
                item(key = "dual_status_cards") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("auto_rotation_status_card"),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ScreenStatusCard(
                            prefix = "home",
                            title = "Home Screen",
                            icon = Icons.Rounded.Smartphone,
                            selected = activeSlotId == RotationScheduler.SLOT_HOME,
                            schedule = schedule,
                            currentWallpaper = homeWallpaper,
                            currentWallpaperId = homeWallpaperId,
                            lastSetAtMs = homeLastSetAt,
                            playlistTitle = schedule?.playlistId?.let { playlistsById[it]?.title },
                            nowMs = nowMs,
                            fmt = fmt,
                            cardTestTag = "rotation_slot_home",
                            onSelect = { activeSlotId = RotationScheduler.SLOT_HOME },
                            onRotateNow = {
                                onAdvanceSlotNow?.invoke(RotationScheduler.SLOT_HOME) ?: onAdvanceNow()
                            },
                            onTogglePause = {
                                onToggleSlotPause?.invoke(RotationScheduler.SLOT_HOME) ?: onTogglePause()
                            },
                            modifier = Modifier.weight(1f),
                        )
                        ScreenStatusCard(
                            prefix = "lock",
                            title = "Lock Screen",
                            icon = Icons.Rounded.Lock,
                            selected = activeSlotId == RotationScheduler.SLOT_LOCK,
                            schedule = lockSchedule,
                            currentWallpaper = lockWallpaper,
                            currentWallpaperId = lockWallpaperId,
                            lastSetAtMs = lockLastSetAt,
                            playlistTitle = lockSchedule?.playlistId?.let { playlistsById[it]?.title },
                            nowMs = nowMs,
                            fmt = fmt,
                            cardTestTag = "rotation_slot_lock",
                            onSelect = { activeSlotId = RotationScheduler.SLOT_LOCK },
                            onRotateNow = {
                                onAdvanceSlotNow?.invoke(RotationScheduler.SLOT_LOCK) ?: onAdvanceNow()
                            },
                            onTogglePause = {
                                onToggleSlotPause?.invoke(RotationScheduler.SLOT_LOCK) ?: onTogglePause()
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            } else {
                item(key = "home_status_card") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("auto_rotation_status_card"),
                    ) {
                        ScreenStatusCard(
                            prefix = "home",
                            title = "Home Screen",
                            icon = Icons.Rounded.Smartphone,
                            selected = activeSlotId == RotationScheduler.SLOT_HOME,
                            schedule = schedule,
                            currentWallpaper = homeWallpaper,
                            currentWallpaperId = homeWallpaperId,
                            lastSetAtMs = homeLastSetAt,
                            playlistTitle = schedule?.playlistId?.let { playlistsById[it]?.title },
                            nowMs = nowMs,
                            fmt = fmt,
                            cardTestTag = "rotation_slot_home",
                            onSelect = { activeSlotId = RotationScheduler.SLOT_HOME },
                            onRotateNow = {
                                onAdvanceSlotNow?.invoke(RotationScheduler.SLOT_HOME) ?: onAdvanceNow()
                            },
                            onTogglePause = {
                                onToggleSlotPause?.invoke(RotationScheduler.SLOT_HOME) ?: onTogglePause()
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                item(key = "lock_status_card") {
                    ScreenStatusCard(
                        prefix = "lock",
                        title = "Lock Screen",
                        icon = Icons.Rounded.Lock,
                        selected = activeSlotId == RotationScheduler.SLOT_LOCK,
                        schedule = lockSchedule,
                        currentWallpaper = lockWallpaper,
                        currentWallpaperId = lockWallpaperId,
                        lastSetAtMs = lockLastSetAt,
                        playlistTitle = lockSchedule?.playlistId?.let { playlistsById[it]?.title },
                        nowMs = nowMs,
                        fmt = fmt,
                        cardTestTag = "rotation_slot_lock",
                        onSelect = { activeSlotId = RotationScheduler.SLOT_LOCK },
                        onRotateNow = {
                            onAdvanceSlotNow?.invoke(RotationScheduler.SLOT_LOCK) ?: onAdvanceNow()
                        },
                        onTogglePause = {
                            onToggleSlotPause?.invoke(RotationScheduler.SLOT_LOCK) ?: onTogglePause()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // Missing playlist warning
            if (schedulePlaylistMissing) {
                item {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("auto_rotation_missing_playlist_warning"),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f),
                        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.55f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                            )
                            Text(
                                text = "The playlist previously assigned to $activeSlotLabel was deleted. Save to link \"${currentPlaylist?.title ?: playlistTitle}\".",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }

            // Card 1: Simplified Schedule & Timing for Selected Screen
            item {
                KromaGlassCard {
                    Text(
                        text = "$activeSlotLabel Schedule",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    RotationSwitchRow(
                        title = "Enable $activeSlotLabel rotation",
                        subtitle = "Runs independently using inexact WorkManager scheduling",
                        checked = enabled,
                        testTag = "auto_rotation_enable_switch",
                        onChange = { enabled = it },
                    )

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
                                modifier = Modifier.testTag("auto_rotation_interval_${iv.name}"),
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Schedule,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text("Active Time Window", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                    }
                    Text(
                        text = when {
                            isAllDay -> "Runs all day (00:00 – 24:00)."
                            isOvernightWindow -> "Overnight window: ${formatHour(windowStart)} → ${formatHour(windowEnd)} next morning."
                            else -> "Active window: ${formatHour(windowStart)} – ${formatHour(windowEnd)}."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            Triple(0, 24, "All day"),
                            Triple(6, 22, "Day (6–22)"),
                            Triple(20, 7, "Night (20–7)"),
                            Triple(22, 7, "Overnight (22–7)"),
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
                                modifier = Modifier.testTag("auto_rotation_window_${start}_${end}"),
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        HourStepper(
                            label = "Start",
                            valueText = formatHour(windowStart),
                            onDecrement = { windowStart = if (windowStart <= 0) 23 else windowStart - 1 },
                            onIncrement = { windowStart = (windowStart + 1) % 24 },
                            decTag = "window_start_dec",
                            incTag = "window_start_inc",
                        )
                        HourStepper(
                            label = "End",
                            valueText = formatHour(windowEnd),
                            onDecrement = { windowEnd = if (windowEnd <= 1) 24 else windowEnd - 1 },
                            onIncrement = { windowEnd = if (windowEnd >= 24) 1 else windowEnd + 1 },
                            decTag = "window_end_dec",
                            incTag = "window_end_inc",
                        )
                    }
                }
            }

            // Card 2: Source Playlist & Collection
            item {
                KromaGlassCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "$activeSlotShort Source (${visiblePlaylists.size.coerceAtLeast(1)})",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "${localItems.size} offline · $amoledCount AMOLED",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Row {
                            IconButton(onClick = { showRenameDialog = true }) {
                                Icon(Icons.Rounded.Edit, contentDescription = "Rename active playlist")
                            }
                            if (visiblePlaylists.size > 1 && currentPlaylist != null) {
                                IconButton(
                                    onClick = {
                                        val nextId = visiblePlaylists.firstOrNull { it.id != currentPlaylist.id }?.id
                                            ?: RotationScheduler.slotPlaylistId("default_rotation", activeSlotId)
                                        onDeletePlaylist(currentPlaylist.id)
                                        selectedPlaylistId = nextId
                                    },
                                ) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Delete active playlist", tint = MaterialTheme.colorScheme.error)
                                }
                            }
                            IconButton(
                                onClick = { showCreatePlaylistDialog = true },
                                modifier = Modifier.testTag("auto_rotation_create_playlist_button"),
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = "Create new playlist", tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }

                    if (visiblePlaylists.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(visiblePlaylists, key = { it.id }) { pl ->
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
                                    modifier = Modifier.testTag("auto_rotation_playlist_${pl.id}"),
                                )
                            }
                        }
                    }

                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !shuffle,
                            onClick = { shuffle = false },
                            label = { Text("Sequential order") },
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.testTag("auto_rotation_mode_sequential"),
                        )
                        FilterChip(
                            selected = shuffle,
                            onClick = { shuffle = true },
                            label = { Text("Shuffle (avoid repeats)") },
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.testTag("auto_rotation_mode_shuffle"),
                        )
                    }

                    if (collections.isNotEmpty()) {
                        Text(
                            text = "Use a Collection",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(collections, key = { "col_src_${it.id}" }) { col ->
                                val colPlaylistId = RotationScheduler.slotPlaylistId("col_${col.id}", activeSlotId)
                                val selected = linkedCollectionId == col.id
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        if (onUseCollectionForSlot != null) {
                                            onUseCollectionForSlot(col, activeSlotId)
                                        } else {
                                            onUseCollectionForRotation(col)
                                        }
                                        selectedPlaylistId = colPlaylistId
                                    },
                                    label = { Text("${col.name} (${col.itemCount})") },
                                    shape = RoundedCornerShape(999.dp),
                                    modifier = Modifier.testTag("auto_rotation_use_collection_${col.id}"),
                                )
                            }
                        }
                    }

                    if (linkedCollectionId != null && pendingCollectionDownloadCount > 0) {
                        OutlinedButton(
                            onClick = { onDownloadCollectionOffline(linkedCollectionId) },
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("auto_rotation_download_collection_button"),
                        ) {
                            Text("Download $pendingCollectionDownloadCount online-only image(s) for rotation")
                        }
                    }

                    if (orderedIds.isNotEmpty()) {
                        Surface(
                            onClick = { showQueueItems = !showQueueItems },
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f),
                            border = BorderStroke(0.6.dp, Color.White.copy(alpha = 0.08f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("auto_rotation_queue_toggle"),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "Queue Order & Exclusions (${orderedIds.count { it !in excludedIds }} active)",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Icon(
                                    imageVector = if (showQueueItems) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = if (showQueueItems) "Collapse queue" else "Expand queue",
                                )
                            }
                        }

                        AnimatedVisibility(visible = showQueueItems) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                orderedIds.take(30).forEachIndexed { idx, itemId ->
                                    val wp = itemsById[itemId] ?: return@forEachIndexed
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
                                            val thumbModel = com.example.ui.components.rememberResolvedArtworkModel(
                                                localFilePath = wp.localFilePath,
                                                fallbackUri = wp.thumbnailUri,
                                            )
                                            KromaArtworkImage(
                                                model = thumbModel,
                                                contentDescription = wp.title,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier
                                                    .size(42.dp)
                                                    .clip(RoundedCornerShape(8.dp)),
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
                                            ) {
                                                Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move up", modifier = Modifier.size(18.dp))
                                            }
                                            IconButton(
                                                onClick = { moveItem(idx, 1) },
                                                enabled = idx < orderedIds.lastIndex,
                                            ) {
                                                Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move down", modifier = Modifier.size(18.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        Text(
                            text = if (isCollectionPlaylist && pendingCollectionDownloadCount > 0) {
                                "All $pendingCollectionDownloadCount image(s) in this collection are online-only. Tap \"Download\" above so Kroma can rotate them offline."
                            } else {
                                "No downloaded or imported images yet. Download wallpapers or turn on \"Auto-download AMOLED if pool empty\" below."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Card 3: Filters & Device Constraints
            item {
                KromaGlassCard {
                    Text(
                        text = "Filters & Conditions",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    RotationSwitchRow(
                        title = "AMOLED / Dark wallpapers only",
                        subtitle = "Filters rotation pool to true-black and low-luminance art",
                        checked = amoledOnly,
                        testTag = "auto_rotation_amoled_switch",
                        onChange = onSetAmoledOnly,
                    )
                    RotationSwitchRow(
                        title = "Auto-download AMOLED if pool empty",
                        subtitle = "Fetches rights-checked open-media dark wallpapers",
                        checked = autoFetchAmoled,
                        testTag = "auto_rotation_autofetch_switch",
                        onChange = onSetAutoFetchAmoled,
                    )
                    RotationSwitchRow(
                        title = "Wi-Fi only downloads",
                        subtitle = "Prevents background cellular data usage",
                        checked = wifiOnly,
                        testTag = "auto_rotation_wifi_switch",
                        onChange = { wifiOnly = it },
                    )
                    RotationSwitchRow(
                        title = "Battery-saving constraint",
                        subtitle = "Defers rotation when battery is low",
                        checked = batterySaving,
                        testTag = "auto_rotation_battery_switch",
                        onChange = { batterySaving = it },
                    )
                    RotationSwitchRow(
                        title = "Charging only",
                        subtitle = "Rotate only while plugged into power",
                        checked = chargingOnly,
                        testTag = "auto_rotation_charging_switch",
                        onChange = { chargingOnly = it },
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Avoid recent repeats", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Skip the last $avoidRecentCount applied wallpaper(s)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { avoidRecentCount = (avoidRecentCount - 1).coerceAtLeast(1) },
                                enabled = avoidRecentCount > 1,
                                modifier = Modifier.testTag("avoid_recent_dec"),
                            ) {
                                Icon(Icons.Rounded.Remove, contentDescription = "Decrease avoid recent count")
                            }
                            Text(
                                text = "$avoidRecentCount",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 6.dp).testTag("avoid_recent_value"),
                            )
                            IconButton(
                                onClick = { avoidRecentCount = (avoidRecentCount + 1).coerceAtMost(20) },
                                enabled = avoidRecentCount < 20,
                                modifier = Modifier.testTag("avoid_recent_inc"),
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = "Increase avoid recent count")
                            }
                        }
                    }
                }
            }

            // Primary Save Button
            item {
                Button(
                    onClick = {
                        val effectiveIds = orderedIds.filter { itemId ->
                            val wp = itemsById[itemId] ?: return@filter false
                            !amoledOnly || RotationLogic.isAmoledCandidate(wp) || itemId in (currentPlaylist?.itemIds.orEmpty())
                        }
                        val preservedPendingIds = if (isCollectionPlaylist) {
                            currentPlaylist.itemIds.filter { it !in itemsById }
                        } else {
                            emptyList()
                        }
                        val finalItemIds = (effectiveIds.ifEmpty { orderedIds } + preservedPendingIds).distinct()
                        val rawPlaylistId = currentPlaylist?.id ?: selectedPlaylistId
                        val shouldForkForSlot = otherSchedule?.playlistId == rawPlaylistId ||
                            RotationScheduler.ownerSlotForPlaylistId(rawPlaylistId) == otherSlotId
                        val finalPlaylistId = if (shouldForkForSlot) {
                            RotationScheduler.slotPlaylistId(rawPlaylistId, activeSlotId)
                        } else {
                            rawPlaylistId
                        }
                        val pl = RotationPlaylist(
                            id = finalPlaylistId,
                            title = playlistTitle.ifBlank { "My Rotation Playlist" },
                            isShuffle = shuffle,
                            itemIds = finalItemIds,
                            excludedIds = excludedIds,
                            createdAt = currentPlaylist?.createdAt ?: System.currentTimeMillis(),
                        )
                        val draft = RotationSchedule(
                            slotId = activeSlotId,
                            playlistId = pl.id,
                            enabled = enabled,
                            paused = false,
                            target = slotDefaultTarget,
                            interval = interval,
                            wifiOnlyDownloads = wifiOnly,
                            batterySavingOnly = batterySaving,
                            chargingOnly = chargingOnly,
                            avoidRecentCount = avoidRecentCount.coerceIn(1, 20),
                            recentAppliedIds = activeSchedule?.recentAppliedIds ?: emptyList(),
                            lastAppliedId = activeSchedule?.lastAppliedId,
                            lastAppliedAt = activeSchedule?.lastAppliedAt,
                            configuredAt = activeSchedule?.configuredAt,
                            nextApproximateRunAt = activeSchedule?.nextApproximateRunAt,
                            scheduleWindowStartHour = windowStart,
                            scheduleWindowEndHour = windowEnd,
                            distinctHomeAndLock = false,
                            lastHomeAppliedId = activeSchedule?.lastHomeAppliedId,
                            lastLockAppliedId = activeSchedule?.lastLockAppliedId,
                        )
                        val sch = RotationLogic.resolveScheduleForSave(
                            previous = activeSchedule,
                            incoming = draft,
                            nowMs = nowMsProvider(),
                        )
                        if (onSaveSlot != null) {
                            onSaveSlot(activeSlotId, pl, sch)
                        } else {
                            onSave(pl, sch)
                        }
                    },
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("auto_rotation_save_button"),
                ) {
                    Text("Save $activeSlotShort Schedule")
                }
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
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(onClick = {
                    val trimmed = newName.trim().ifBlank { "Playlist ${visiblePlaylists.size + 1}" }
                    val newId = RotationScheduler.slotPlaylistId("pl_${UUID.randomUUID().toString().take(8)}", activeSlotId)
                    val pl = RotationPlaylist(
                        id = newId,
                        title = trimmed,
                        isShuffle = shuffle,
                        itemIds = localItems.map { it.id },
                        excludedIds = emptySet(),
                        createdAt = System.currentTimeMillis(),
                    )
                    val draft = (activeSchedule ?: RotationSchedule(
                        slotId = activeSlotId,
                        playlistId = newId,
                        enabled = false,
                        paused = false,
                        target = slotDefaultTarget,
                        interval = interval,
                        wifiOnlyDownloads = wifiOnly,
                        batterySavingOnly = batterySaving,
                        chargingOnly = chargingOnly,
                        avoidRecentCount = avoidRecentCount,
                        recentAppliedIds = emptyList(),
                        lastAppliedId = null,
                        lastAppliedAt = null,
                        nextApproximateRunAt = null,
                    )).copy(
                        slotId = activeSlotId,
                        playlistId = newId,
                        target = slotDefaultTarget,
                        distinctHomeAndLock = false,
                    )
                    val sch = RotationLogic.resolveScheduleForSave(
                        previous = activeSchedule,
                        incoming = draft,
                        nowMs = nowMsProvider(),
                    )
                    if (onSaveSlot != null) {
                        onSaveSlot(activeSlotId, pl, sch)
                    } else {
                        onSave(pl, sch)
                    }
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
private fun ScreenStatusCard(
    prefix: String,
    title: String,
    icon: ImageVector,
    selected: Boolean,
    schedule: RotationSchedule?,
    currentWallpaper: Wallpaper?,
    currentWallpaperId: String?,
    lastSetAtMs: Long?,
    playlistTitle: String?,
    nowMs: Long,
    fmt: SimpleDateFormat,
    cardTestTag: String,
    onSelect: () -> Unit,
    onRotateNow: () -> Unit,
    onTogglePause: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isActive = schedule != null && schedule.enabled && !schedule.paused
    val isPaused = schedule != null && schedule.enabled && schedule.paused
    val statusLabel = when {
        isPaused -> "Paused"
        isActive -> "Active · ${schedule.interval.label}"
        else -> "Off"
    }
    val statusColor = when {
        isPaused -> MaterialTheme.colorScheme.tertiary
        isActive -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val nextRunMs = if (isActive) {
        schedule.nextApproximateRunAt
            ?: RotationLogic.calculateNextRunAt(
                nowMs = nowMs,
                interval = schedule.interval,
                windowStartHour = schedule.scheduleWindowStartHour,
                windowEndHour = schedule.scheduleWindowEndHour,
            )
    } else null

    val elapsedText = RotationLogic.formatElapsedDuration(lastSetAtMs, nowMs)
    val nextRotationText = when {
        isPaused -> "Paused"
        nextRunMs != null -> "${RotationLogic.formatRemainingDuration(nextRunMs, nowMs)} (${fmt.format(Date(nextRunMs))})"
        else -> "Rotation off"
    }
    val wallpaperName = currentWallpaper?.title
        ?: currentWallpaperId?.let { "Saved wallpaper" }
        ?: "No wallpaper tracked yet"

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.24f)
        } else {
            MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.88f)
        },
        border = BorderStroke(
            width = if (selected) 1.4.dp else 0.75.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.12f),
        ),
        modifier = modifier.testTag("${prefix}_status_card"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Clickable Card Header to select screen for configuration
            Surface(
                onClick = onSelect,
                shape = RoundedCornerShape(14.dp),
                color = if (selected) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                } else {
                    Color.Transparent
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(cardTestTag),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(statusColor.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = statusColor,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Column {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(statusColor),
                                )
                                Text(
                                    text = statusLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = statusColor,
                                )
                            }
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                    ) {
                        Text(
                            text = if (selected) "Editing" else "Edit",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            // Current Wallpaper Preview + Metadata
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val previewModel = remember(currentWallpaper?.id, currentWallpaper?.localFilePath, currentWallpaper?.thumbnailUri, currentWallpaper?.previewUri) {
                    currentWallpaper?.let { wp ->
                        wp.localFilePath?.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.exists() }
                            ?: wp.thumbnailUri.takeIf { it.isNotBlank() }
                            ?: wp.previewUri.takeIf { it.isNotBlank() }
                    }
                }
                if (previewModel != null) {
                    KromaArtworkImage(
                        model = previewModel,
                        contentDescription = "$title current wallpaper: $wallpaperName",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(width = 52.dp, height = 74.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .testTag("${prefix}_wallpaper_preview"),
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(width = 52.dp, height = 74.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.85f))
                            .testTag("${prefix}_wallpaper_preview"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Wallpaper,
                            contentDescription = "$title has no tracked wallpaper yet",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = wallpaperName,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("${prefix}_wallpaper_title"),
                    )
                    if (!playlistTitle.isNullOrBlank()) {
                        Text(
                            text = "Playlist: $playlistTitle",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = "Last set: $elapsedText",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("${prefix}_elapsed_time"),
                    )
                    Text(
                        text = "Next: $nextRotationText",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("${prefix}_next_rotation"),
                    )
                    schedule?.configuredAt?.takeIf { schedule.enabled }?.let { setMs ->
                        Text(
                            text = "Counting from: ${fmt.format(Date(setMs))}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("${prefix}_counting_from"),
                        )
                    }
                }
            }

            // Quick Actions per Screen
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onRotateNow,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("${prefix}_rotate_now_button"),
                ) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Rotate ${if (prefix == "lock") "Lock" else "Home"}", maxLines = 1)
                }
                if (schedule?.enabled == true) {
                    OutlinedButton(
                        onClick = onTogglePause,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.18f)),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("${prefix}_pause_button"),
                    ) {
                        Icon(
                            imageVector = if (schedule.paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(if (schedule.paused) "Resume" else "Pause", maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun HourStepper(
    label: String,
    valueText: String,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    decTag: String,
    incTag: String,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onDecrement, modifier = Modifier.testTag(decTag)) {
                Icon(Icons.Rounded.Remove, contentDescription = "Decrease $label hour")
            }
            Text(valueText, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            IconButton(onClick = onIncrement, modifier = Modifier.testTag(incTag)) {
                Icon(Icons.Rounded.Add, contentDescription = "Increase $label hour")
            }
        }
    }
}

@Composable
private fun RotationSwitchRow(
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
