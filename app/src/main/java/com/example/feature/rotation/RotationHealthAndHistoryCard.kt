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
                text = "Triggers",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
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
            title = "Pre-fetch ahead",
            subtitle = "Wi-Fi & charging",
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
                    text = "History",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            OutlinedButton(
                onClick = onUndo,
                enabled = canUndo,
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(
                    0.6.dp,
                    if (canUndo) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.12f),
                ),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("rotation_undo_button"),
            ) {
                Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Undo $activeSlotLabel", style = MaterialTheme.typography.labelMedium)
            }
        }

        if (history.isEmpty()) {
            Text(
                text = "No history yet.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            val recent = history.take(5)
            Column {
                recent.forEachIndexed { idx, entry ->
                    val title = wallpapersById[entry.mediaId]?.title ?: entry.mediaId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 10.dp),
                        )
                        Text(
                            text = "${entry.target.name.lowercase().replaceFirstChar { it.uppercase() }} · ${fmt.format(Date(entry.timestamp))}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (idx < recent.lastIndex) {
                        androidx.compose.material3.HorizontalDivider(color = Color.White.copy(alpha = 0.06f))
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
                text = "Battery · ${health.oemDisplayName}",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Text(
            text = health.recommendation,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (health.steps.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { RotationTriggerEvaluator.launchBatterySettings(context) },
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("battery_health_settings_button"),
                ) {
                    Icon(Icons.Rounded.BatterySaver, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (RotationTriggerEvaluator.isTranssionOem(health.manufacturer, health.brand)) "Auto-start" else "Battery",
                        maxLines = 1,
                    )
                }
                if (!health.isIgnoringBatteryOptimizations || RotationTriggerEvaluator.isTranssionOem(health.manufacturer, health.brand)) {
                    OutlinedButton(
                        onClick = { RotationTriggerEvaluator.launchBatterySettings(context, preferAppDetails = true) },
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("battery_health_app_info_button"),
                    ) {
                        Text("App Info", maxLines = 1)
                    }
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
            text = "Live Wallpaper Mode",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        RotationSwitchRow(
            title = "Rotate on screen wake",
            subtitle = "Bypasses strict battery savers",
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
            border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.50f)),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("live_rotation_picker_button"),
        ) {
            Text("Set Live Wallpaper")
        }
    }
}


