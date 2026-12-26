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
        isActive -> schedule.interval.label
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
    val wallpaperName = currentWallpaper?.title
        ?: currentWallpaperId?.let { "Saved wallpaper" }
        ?: "None yet"

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f)
        } else {
            MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.72f)
        },
        border = BorderStroke(
            width = if (selected) 1.dp else 0.5.dp,
            color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.75f) else Color.White.copy(alpha = 0.08f),
        ),
        modifier = modifier.testTag("${prefix}_status_card"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onSelect)
                    .padding(vertical = 4.dp)
                    .testTag(cardTestTag),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = statusColor,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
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

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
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
                            .size(width = 44.dp, height = 62.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .testTag("${prefix}_wallpaper_preview"),
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(width = 44.dp, height = 62.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f))
                            .testTag("${prefix}_wallpaper_preview"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Wallpaper,
                            contentDescription = "$title has no tracked wallpaper yet",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = wallpaperName,
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("${prefix}_wallpaper_title"),
                    )
                    if (!playlistTitle.isNullOrBlank()) {
                        Text(
                            text = playlistTitle,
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
                    if (nextRunMs != null) {
                        Text(
                            text = "Next ${RotationLogic.formatRemainingDuration(nextRunMs, nowMs)} · ${fmt.format(Date(nextRunMs))}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("${prefix}_next_rotation"),
                        )
                    }
                    schedule?.configuredAt?.takeIf { schedule.enabled }?.let { setMs ->
                        Text(
                            text = "Since ${fmt.format(Date(setMs))}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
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
                    border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("${prefix}_rotate_now_button"),
                ) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Next", maxLines = 1)
                }
                if (schedule?.enabled == true) {
                    OutlinedButton(
                        onClick = onTogglePause,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(0.6.dp, Color.White.copy(alpha = 0.14f)),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("${prefix}_pause_button"),
                    ) {
                        Icon(
                            imageVector = if (schedule.paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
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
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 2.dp),
        )
        IconButton(onClick = onDecrement, modifier = Modifier.testTag(decTag)) {
            Icon(Icons.Rounded.Remove, contentDescription = "Decrease $label hour", modifier = Modifier.size(18.dp))
        }
        Text(valueText, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurface)
        IconButton(onClick = onIncrement, modifier = Modifier.testTag(incTag)) {
            Icon(Icons.Rounded.Add, contentDescription = "Increase $label hour", modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
internal fun RotationSwitchRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    testTag: String,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .padding(vertical = 2.dp)
            .testTag(testTag),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
