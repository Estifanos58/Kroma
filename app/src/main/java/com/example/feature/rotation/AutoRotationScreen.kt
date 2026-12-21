package com.example.feature.rotation

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SkipNext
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.RotationInterval
import com.example.domain.model.RotationPlaylist
import com.example.domain.model.RotationSchedule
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
    onSaveSlot: ((slotId: Int, playlist: RotationPlaylist, schedule: RotationSchedule) -> Unit)? = null,
    onAdvanceSlotNow: ((slotId: Int) -> Unit)? = null,
    onToggleSlotPause: ((slotId: Int) -> Unit)? = null,
    onUseCollectionForSlot: ((UserCollection, Int) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)

    val isDualSlotMode = onSaveSlot != null
    var activeSlotId by remember { mutableIntStateOf(RotationScheduler.SLOT_HOME) }
    val activeSchedule = if (isDualSlotMode && activeSlotId == RotationScheduler.SLOT_LOCK) lockSchedule else schedule
    val slotDefaultTarget = if (activeSlotId == RotationScheduler.SLOT_LOCK) WallpaperTarget.LOCK else WallpaperTarget.HOME
    val activeSlotLabel = if (activeSlotId == RotationScheduler.SLOT_LOCK) "Lock Screen" else "Home Screen"

    val schedulePlaylistMissing = activeSchedule != null &&
        activeSchedule.playlistId.isNotBlank() &&
        playlists.isNotEmpty() &&
        playlists.none { it.id == activeSchedule.playlistId }

    val activeIdInit = activeSchedule?.playlistId
        ?.takeIf { id -> playlists.any { it.id == id } }
        ?: playlists.firstOrNull()?.id
        ?: "default_rotation"

    var selectedPlaylistId by remember(activeSlotId, playlists.size, activeSchedule?.playlistId) { mutableStateOf(activeIdInit) }
    val currentPlaylist = playlists.firstOrNull { it.id == selectedPlaylistId } ?: playlists.firstOrNull()

    var playlistTitle by remember(activeSlotId, currentPlaylist?.id) {
        mutableStateOf(currentPlaylist?.title ?: if (amoledOnly) "AMOLED Rotation" else "My Rotation Playlist")
    }
    val isCollectionPlaylist = currentPlaylist?.id?.startsWith("col_") == true
    val linkedCollectionId = if (isCollectionPlaylist) currentPlaylist.id.removePrefix("col_") else null

    var orderedIds by remember(activeSlotId, currentPlaylist?.id, currentPlaylist?.itemIds, localItems.size) {
        val availableIds = localItems.map { it.id }.toSet()
        val existingOrdered = currentPlaylist?.itemIds?.filter { it in availableIds }.orEmpty()
        if (currentPlaylist?.id?.startsWith("col_") == true) {
            mutableStateOf(existingOrdered.distinct())
        } else {
            val missing = localItems.map { it.id }.filter { it !in existingOrdered }
            mutableStateOf((existingOrdered + missing).distinct())
        }
    }
    var excludedIds by remember(activeSlotId, currentPlaylist?.id) {
        mutableStateOf(currentPlaylist?.excludedIds ?: emptySet())
    }
    var shuffle by remember(activeSlotId, currentPlaylist?.id) { mutableStateOf(currentPlaylist?.isShuffle ?: true) }
    val pendingCollectionDownloadCount = remember(currentPlaylist, localItems) {
        if (!isCollectionPlaylist) 0
        else {
            val localIds = localItems.map { it.id }.toSet()
            currentPlaylist.itemIds.count { it !in localIds }
        }
    }

    var enabled by remember(activeSlotId, activeSchedule) { mutableStateOf(activeSchedule?.enabled ?: false) }
    var interval by remember(activeSlotId, activeSchedule) { mutableStateOf(activeSchedule?.interval ?: RotationInterval.DAILY) }
    var target by remember(activeSlotId, activeSchedule) {
        mutableStateOf(
            if (isDualSlotMode) slotDefaultTarget else (activeSchedule?.target ?: WallpaperTarget.BOTH),
        )
    }
    var distinctHomeAndLock by remember(activeSlotId, activeSchedule) {
        mutableStateOf(if (isDualSlotMode) false else (activeSchedule?.distinctHomeAndLock ?: false))
    }
    var avoidRecentCount by remember(activeSlotId, activeSchedule) {
        mutableIntStateOf((activeSchedule?.avoidRecentCount ?: 3).coerceIn(1, 20))
    }
    var chargingOnly by remember(activeSlotId, activeSchedule) { mutableStateOf(activeSchedule?.chargingOnly ?: false) }
    var batterySaving by remember(activeSlotId, activeSchedule) { mutableStateOf(activeSchedule?.batterySavingOnly ?: true) }
    var wifiOnly by remember(activeSlotId, activeSchedule) { mutableStateOf(activeSchedule?.wifiOnlyDownloads ?: true) }
    var windowStart by remember(activeSlotId, activeSchedule) { mutableIntStateOf(activeSchedule?.scheduleWindowStartHour ?: 0) }
    var windowEnd by remember(activeSlotId, activeSchedule) { mutableIntStateOf(activeSchedule?.scheduleWindowEndHour ?: 24) }

    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }

    val fmt = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }
    val itemsById = remember(localItems) { localItems.associateBy { it.id } }
    val amoledCount = remember(localItems) { localItems.count { RotationLogic.isAmoledCandidate(it) } }
    val isAllDay = windowStart <= 0 && windowEnd >= 24
    val isOvernightWindow = !isAllDay && windowStart > windowEnd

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
                            text = if (isDualSlotMode) {
                                "Separate timers for Home & Lock screens"
                            } else {
                                "Scheduled AMOLED & playlist cycling"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Dual-slot Home Screen | Lock Screen selector
            if (isDualSlotMode) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("rotation_slot_selector"),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SlotSelectorChip(
                            label = "Home Screen",
                            schedule = schedule,
                            selected = activeSlotId == RotationScheduler.SLOT_HOME,
                            testTag = "rotation_slot_home",
                            onClick = { activeSlotId = RotationScheduler.SLOT_HOME },
                            modifier = Modifier.weight(1f),
                        )
                        SlotSelectorChip(
                            label = "Lock Screen",
                            schedule = lockSchedule,
                            selected = activeSlotId == RotationScheduler.SLOT_LOCK,
                            testTag = "rotation_slot_lock",
                            onClick = { activeSlotId = RotationScheduler.SLOT_LOCK },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            // Live Status Summary
            item {
                val statusLabel = when {
                    activeSchedule?.paused == true -> "Paused"
                    activeSchedule?.enabled == true -> "Active · ${activeSchedule.interval.label}"
                    else -> "Disabled"
                }
                val statusColor = when {
                    activeSchedule?.paused == true -> MaterialTheme.colorScheme.tertiary
                    activeSchedule?.enabled == true -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                val previewNextRun = if (enabled && activeSchedule?.paused != true) {
                    activeSchedule?.nextApproximateRunAt
                        ?: RotationLogic.calculateNextRunAt(
                            System.currentTimeMillis(),
                            interval,
                            windowStart,
                            windowEnd,
                        )
                } else null

                KromaGlassCard(modifier = Modifier.testTag("auto_rotation_status_card")) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(statusColor.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoMode,
                                contentDescription = null,
                                tint = statusColor,
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = currentPlaylist?.title ?: playlistTitle,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(statusColor),
                                )
                                Text(
                                    text = statusLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = statusColor,
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        StatusMetric("Local pool", "${localItems.size}")
                        StatusMetric("AMOLED match", "$amoledCount", accent = true)
                        StatusMetric(
                            "Target",
                            when {
                                target == WallpaperTarget.BOTH && distinctHomeAndLock -> "Home ≠ Lock"
                                target == WallpaperTarget.BOTH -> "Both"
                                target == WallpaperTarget.HOME -> "Home"
                                else -> "Lock"
                            },
                        )
                    }

                    activeSchedule?.configuredAt?.let { setMs ->
                        Text(
                            text = "Counting from: ${fmt.format(Date(setMs))}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("auto_rotation_counting_from"),
                        )
                    }
                    activeSchedule?.lastAppliedAt?.let { lastMs ->
                        Text(
                            text = "Last rotated: ${fmt.format(Date(lastMs))}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (previewNextRun != null) {
                        Text(
                            text = "Next approx. run: ${fmt.format(Date(previewNextRun))}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    } else {
                        Text(
                            text = "Uses WorkManager (inexact timing, no exact-alarm permission).",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    // Quick action row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = { onAdvanceSlotNow?.invoke(activeSlotId) ?: onAdvanceNow() },
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("auto_rotation_rotate_now_button"),
                        ) {
                            Icon(Icons.Rounded.SkipNext, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (isDualSlotMode) "Rotate ${if (activeSlotId == RotationScheduler.SLOT_LOCK) "Lock" else "Home"}" else "Rotate Now")
                        }
                        if (activeSchedule?.enabled == true) {
                            OutlinedButton(
                                onClick = { onToggleSlotPause?.invoke(activeSlotId) ?: onTogglePause() },
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.18f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("auto_rotation_pause_button"),
                            ) {
                                Icon(
                                    imageVector = if (activeSchedule.paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(if (activeSchedule.paused) "Resume" else "Pause")
                            }
                        }
                    }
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
                                text = "The previously scheduled playlist was deleted. Save Schedule to link \"${currentPlaylist?.title ?: playlistTitle}\".",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }

            // Enable & Interval & Target
            item {
                KromaGlassCard {
                    RotationSwitchRow(
                        title = if (isDualSlotMode) "Enable $activeSlotLabel rotation" else "Enable auto-rotation",
                        subtitle = if (isDualSlotMode) {
                            "Counts independently from when $activeSlotLabel is saved"
                        } else {
                            "Automatically switch wallpaper on schedule"
                        },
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

                    if (!isDualSlotMode) {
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
                                    modifier = Modifier.testTag("auto_rotation_target_${t.name}"),
                                )
                            }
                        }

                        if (target == WallpaperTarget.BOTH) {
                            RotationSwitchRow(
                                title = "Different images on Home & Lock",
                                subtitle = "Picks two different images from the collection and avoids repeating the previous pair next interval.",
                                checked = distinctHomeAndLock,
                                testTag = "auto_rotation_distinct_home_lock_switch",
                                onChange = { distinctHomeAndLock = it },
                            )
                        }
                    } else {
                        Text(
                            text = "This timer rotates only the $activeSlotLabel. If both screens share the same collection, Kroma avoids picking the image currently shown on the other screen.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Active Time Window (supports overnight schedules)
            item {
                KromaGlassCard {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Rounded.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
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

            // Constraints & Avoid-Recent Stepper
            item {
                KromaGlassCard {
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

            // Playlist Management
            item {
                KromaGlassCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Playlists (${playlists.size.coerceAtLeast(1)})",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Row {
                            IconButton(onClick = { showRenameDialog = true }) {
                                Icon(Icons.Rounded.Edit, contentDescription = "Rename active playlist")
                            }
                            if (playlists.size > 1 && currentPlaylist != null) {
                                IconButton(
                                    onClick = {
                                        val nextId = playlists.firstOrNull { it.id != currentPlaylist.id }?.id ?: "default_rotation"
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

                    if (playlists.isNotEmpty()) {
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
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Use a Collection",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(collections, key = { "col_src_${it.id}" }) { col ->
                                val colPlaylistId = "col_${col.id}"
                                val selected = currentPlaylist?.id == colPlaylistId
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
                }
            }

            if (orderedIds.isNotEmpty()) {
                item {
                    Text(
                        "Queue Order & Exclusions (${orderedIds.count { it !in excludedIds }} active)",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }
                items(orderedIds.take(30), key = { "ar_q_$it" }) { itemId ->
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
            } else {
                item {
                    KromaGlassCard {
                        Text(
                            text = if (isCollectionPlaylist && pendingCollectionDownloadCount > 0) {
                                "All $pendingCollectionDownloadCount image(s) in this collection are online-only. Tap \"Download\" above so Kroma can rotate them offline."
                            } else {
                                "No downloaded or imported images yet. Download wallpapers or turn on \"Auto-download AMOLED if pool empty\" so Kroma can cycle offline-ready images."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Primary Save button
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
                        val pl = RotationPlaylist(
                            id = currentPlaylist?.id ?: selectedPlaylistId,
                            title = playlistTitle.ifBlank { "My Rotation Playlist" },
                            isShuffle = shuffle,
                            itemIds = finalItemIds,
                            excludedIds = excludedIds,
                            createdAt = currentPlaylist?.createdAt ?: System.currentTimeMillis(),
                        )
                        val saveTarget = if (isDualSlotMode) slotDefaultTarget else target
                        val effectiveDistinct = !isDualSlotMode && distinctHomeAndLock && saveTarget == WallpaperTarget.BOTH
                        val nowMs = System.currentTimeMillis()
                        val sch = RotationSchedule(
                            slotId = activeSlotId,
                            playlistId = pl.id,
                            enabled = enabled,
                            paused = false,
                            target = saveTarget,
                            interval = interval,
                            wifiOnlyDownloads = wifiOnly,
                            batterySavingOnly = batterySaving,
                            chargingOnly = chargingOnly,
                            avoidRecentCount = if (effectiveDistinct) avoidRecentCount.coerceIn(2, 20) else avoidRecentCount.coerceIn(1, 20),
                            recentAppliedIds = activeSchedule?.recentAppliedIds ?: emptyList(),
                            lastAppliedId = activeSchedule?.lastAppliedId,
                            lastAppliedAt = activeSchedule?.lastAppliedAt,
                            configuredAt = if (enabled) nowMs else activeSchedule?.configuredAt,
                            nextApproximateRunAt = if (enabled) {
                                RotationLogic.calculateNextRunAt(nowMs, interval, windowStart, windowEnd)
                            } else null,
                            scheduleWindowStartHour = windowStart,
                            scheduleWindowEndHour = windowEnd,
                            distinctHomeAndLock = effectiveDistinct,
                            lastHomeAppliedId = activeSchedule?.lastHomeAppliedId,
                            lastLockAppliedId = activeSchedule?.lastLockAppliedId,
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
                    Text(
                        if (isDualSlotMode) {
                            "Save ${if (activeSlotId == RotationScheduler.SLOT_LOCK) "Lock" else "Home"} Schedule"
                        } else {
                            "Save Schedule"
                        },
                    )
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
                    val sch = (activeSchedule ?: RotationSchedule(
                        slotId = activeSlotId,
                        playlistId = newId,
                        enabled = false,
                        paused = false,
                        target = if (isDualSlotMode) slotDefaultTarget else target,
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
                        target = if (isDualSlotMode) slotDefaultTarget else target,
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
private fun SlotSelectorChip(
    label: String,
    schedule: RotationSchedule?,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val statusDotColor = when {
        schedule?.paused == true -> MaterialTheme.colorScheme.tertiary
        schedule?.enabled == true -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
    }
    val subLabel = when {
        schedule?.paused == true -> "Paused"
        schedule?.enabled == true -> schedule.interval.label
        else -> "Off"
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
        } else {
            MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.85f)
        },
        border = BorderStroke(
            width = if (selected) 1.25.dp else 0.75.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.12f),
        ),
        modifier = modifier
            .height(58.dp)
            .testTag(testTag),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium),
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(statusDotColor),
                )
                Text(
                    text = subLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = statusDotColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun StatusMetric(label: String, value: String, accent: Boolean = false) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = if (accent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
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
