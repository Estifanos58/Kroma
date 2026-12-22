package com.example.feature.rotation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
import com.example.domain.model.RotationSchedule
import com.example.domain.model.Wallpaper
import com.example.domain.policy.RotationLogic
import com.example.ui.components.KromaArtworkImage
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date

@Composable
internal fun ScreenStatusCard(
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
internal fun HourStepper(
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
internal fun RotationSwitchRow(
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
