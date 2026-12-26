package com.example.feature.rotation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.NightlightRound
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.AppliedHistoryEntry
import com.example.domain.model.RotationTriggerMode
import com.example.domain.model.Wallpaper
import com.example.platform.scheduling.RotationTriggerEvaluator
import com.example.ui.components.KromaGlassCard
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SmartRotationTriggersCard(
    triggerMode: RotationTriggerMode,
    prefetchWifiCharging: Boolean,
    onSelectTriggerMode: (RotationTriggerMode) -> Unit,
    onSetPrefetchWifiCharging: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    KromaGlassCard(modifier = modifier.testTag("smart_rotation_triggers_card")) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.NightlightRound,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = "Smart Triggers & Pre-Fetch",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Text(
            text = triggerMode.subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RotationTriggerMode.entries.forEach { mode ->
                FilterChip(
                    selected = triggerMode == mode,
                    onClick = { onSelectTriggerMode(mode) },
                    label = { Text(mode.label) },
                    shape = RoundedCornerShape(999.dp),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.20f),
                        selectedLabelColor = MaterialTheme.colorScheme.primary,
                    ),
                    modifier = Modifier.testTag("rotation_trigger_${mode.name}"),
                )
            }
        }
        RotationSwitchRow(
            title = "Pre-fetch on Wi-Fi & charging",
            subtitle = "Caches upcoming online-only items overnight for zero-lag offline rotation",
            checked = prefetchWifiCharging,
            testTag = "rotation_prefetch_switch",
            onChange = onSetPrefetchWifiCharging,
        )
    }
}

@Composable
fun RotationHistoryUndoCard(
    history: List<AppliedHistoryEntry>,
    wallpapersById: Map<String, Wallpaper>,
    activeSlotLabel: String,
    canUndo: Boolean,
    onUndo: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val fmt = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }
    KromaGlassCard(modifier = modifier.testTag("rotation_history_card")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = Icons.Rounded.History,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Recent History",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            OutlinedButton(
                onClick = onUndo,
                enabled = canUndo,
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(
                    0.75.dp,
                    if (canUndo) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.14f),
                ),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("rotation_undo_button"),
            ) {
                Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Undo $activeSlotLabel", style = MaterialTheme.typography.labelMedium)
            }
        }

        if (history.isEmpty()) {
            Text(
                text = "Applied wallpapers will appear here so you can roll back with one tap.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                history.take(5).forEach { entry ->
                    val title = wallpapersById[entry.mediaId]?.title ?: entry.mediaId
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f),
                        border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.08f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${entry.target.name} · ${fmt.format(Date(entry.timestamp))}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun BatteryHealthCard(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var health by androidx.compose.runtime.remember(context) {
        androidx.compose.runtime.mutableStateOf(RotationTriggerEvaluator.evaluateBatteryHealth(context))
    }

    androidx.compose.runtime.DisposableEffect(lifecycleOwner, context) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                health = RotationTriggerEvaluator.evaluateBatteryHealth(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    KromaGlassCard(modifier = modifier.testTag("battery_health_card")) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = if (health.isIgnoringBatteryOptimizations && !health.isAggressiveOem) {
                    Icons.Rounded.CheckCircle
                } else {
                    Icons.Rounded.WarningAmber
                },
                contentDescription = null,
                tint = if (health.isIgnoringBatteryOptimizations) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.secondary
                },
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = "Background Reliability (${health.oemDisplayName})",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Text(
            text = health.recommendation,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (health.steps.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                health.steps.forEachIndexed { idx, step ->
                    Text(
                        text = "${idx + 1}. $step",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (!health.isIgnoringBatteryOptimizations || health.isAggressiveOem) {
            OutlinedButton(
                onClick = {
                    RotationTriggerEvaluator.launchBatterySettings(context)
                },
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("battery_health_settings_button"),
            ) {
                Icon(Icons.Rounded.BatterySaver, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    if (RotationTriggerEvaluator.isTranssionOem(health.manufacturer, health.brand)) {
                        "Open Auto-start / Battery Settings"
                    } else {
                        "Open Battery Optimization Settings"
                    },
                )
            }
            if (!health.isIgnoringBatteryOptimizations || RotationTriggerEvaluator.isTranssionOem(health.manufacturer, health.brand)) {
                OutlinedButton(
                    onClick = {
                        RotationTriggerEvaluator.launchBatterySettings(context, preferAppDetails = true)
                    },
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("battery_health_app_info_button"),
                ) {
                    Text("Open Kroma App Info")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LiveWallpaperRotationCard(
    enabled: Boolean,
    intervalMinutes: Long,
    onSetEnabledAndInterval: (Boolean, Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val intervals = remember {
        listOf(
            30L to "30m",
            60L to "1h",
            180L to "3h",
            360L to "6h",
            1440L to "Daily",
        )
    }
    KromaGlassCard(modifier = modifier.testTag("live_wallpaper_rotation_card")) {
        Text(
            text = "Live Wallpaper Rotation (Reliable Mode)",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = "Rotates directly when your home screen becomes visible—more reliable than background jobs on Tecno, Infinix, itel, and aggressive battery savers.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        RotationSwitchRow(
            title = "Rotate inside Kroma Live Wallpaper",
            subtitle = "Uses your Home playlist (or all offline images) with smooth crossfade",
            checked = enabled,
            testTag = "live_rotation_enable_switch",
            onChange = { onSetEnabledAndInterval(it, intervalMinutes) },
        )
        if (enabled) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                intervals.forEach { (mins, label) ->
                    FilterChip(
                        selected = intervalMinutes == mins,
                        onClick = { onSetEnabledAndInterval(true, mins) },
                        label = { Text(label) },
                        shape = RoundedCornerShape(999.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.20f),
                            selectedLabelColor = MaterialTheme.colorScheme.primary,
                        ),
                        modifier = Modifier.testTag("live_rotation_interval_$mins"),
                    )
                }
            }
        }
        OutlinedButton(
            onClick = {
                runCatching {
                    val intent = android.content.Intent(android.app.WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
                        putExtra(
                            android.app.WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                            android.content.ComponentName(
                                context,
                                com.example.platform.livewallpaper.KromaLiveWallpaperService::class.java,
                            ),
                        )
                    }
                    context.startActivity(intent)
                }
            },
            shape = RoundedCornerShape(999.dp),
            border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("live_rotation_picker_button"),
        ) {
            Text("Set Kroma Live Wallpaper")
        }
    }
}


