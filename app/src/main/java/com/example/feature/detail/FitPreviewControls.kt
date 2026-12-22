package com.example.feature.detail

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.model.WallpaperTarget
import com.example.domain.policy.CropPreset
import com.example.domain.policy.WallpaperCropMath
import kotlin.math.roundToInt

@Composable
internal fun FitPreviewBottomDock(
    cropPreset: CropPreset,
    zoom: Float,
    dimAmount: Float,
    blurAmount: Float,
    showReadabilityPanel: Boolean,
    overlayMode: Int,
    target: WallpaperTarget,
    isResolvingCanonicalFile: Boolean,
    isUpscaledWarning: Boolean,
    isApplying: Boolean,
    statusMessage: String?,
    onSelectPreset: (CropPreset) -> Unit,
    onSelectZoom: (Float) -> Unit,
    onToggleReadabilityPanel: () -> Unit,
    onDimChange: (Float) -> Unit,
    onBlurChange: (Float) -> Unit,
    onReset: () -> Unit,
    onSelectOverlayMode: (Int) -> Unit,
    onSelectTarget: (WallpaperTarget) -> Unit,
    onConfirm: () -> Unit,
    showPalettePreview: Boolean = false,
    hasPalette: Boolean = false,
    onTogglePalettePreview: () -> Unit = {},
    pairedLockHomeMode: Boolean = false,
    onTogglePairedLockHomeMode: () -> Unit = {},
    canConfirm: Boolean = true,
    downloadError: String? = null,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = Color(0xFF0A0A0F).copy(alpha = 0.93f),
        border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.12f)),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (canConfirm) {
            if (isUpscaledWarning && !isResolvingCanonicalFile) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f),
                    border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "This crop upscales the source >1.5×. Zoom out for sharper detail.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary,
                        )
                    }
                }
            }

            // Crop ratio presets row (>=48dp touch targets)
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items(CropPreset.entries, key = { it.name }, contentType = { "crop_preset" }) { preset ->
                    val active = cropPreset == preset
                    Surface(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(enabled = !isApplying) { onSelectPreset(preset) }
                            .testTag("fit_preset_${preset.name}"),
                        shape = RoundedCornerShape(999.dp),
                        color = if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f),
                        border = BorderStroke(
                            0.7.dp,
                            if (active) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.14f),
                        ),
                    ) {
                        Text(
                            text = preset.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (active) MaterialTheme.colorScheme.primary else Color.White,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        )
                    }
                }
            }

            // Zoom presets + reset button (>=48dp touch targets)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Pinch or drag to frame",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.72f),
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    listOf(1f to "1×", 1.5f to "1.5×", 2f to "2×").forEach { (preset, label) ->
                        val active = kotlin.math.abs(zoom - preset) < 0.08f
                        Surface(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(999.dp))
                                .clickable(enabled = !isApplying) { onSelectZoom(preset) },
                            shape = RoundedCornerShape(999.dp),
                            color = if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f),
                            border = BorderStroke(
                                0.6.dp,
                                if (active) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.14f),
                            ),
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (active) MaterialTheme.colorScheme.primary else Color.White,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                    }
                    val hasEffects = dimAmount > 0.005f || blurAmount > 0.005f
                    Surface(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(enabled = !isApplying, onClick = onToggleReadabilityPanel)
                            .semantics { contentDescription = "Toggle dim and blur controls" }
                            .testTag("fit_readability_toggle"),
                        shape = RoundedCornerShape(999.dp),
                        color = if (showReadabilityPanel || hasEffects) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                        } else {
                            Color.White.copy(alpha = 0.08f)
                        },
                        border = BorderStroke(
                            0.6.dp,
                            if (showReadabilityPanel || hasEffects) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                Color.White.copy(alpha = 0.14f)
                            },
                        ),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.BlurOn,
                                contentDescription = null,
                                tint = if (showReadabilityPanel || hasEffects) MaterialTheme.colorScheme.primary else Color.White,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = "Tune",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (showReadabilityPanel || hasEffects) MaterialTheme.colorScheme.primary else Color.White,
                            )
                            if (hasEffects) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary)
                                        .testTag("fit_readability_badge"),
                                )
                            }
                        }
                    }
                    Surface(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(enabled = !isApplying, onClick = onReset)
                            .semantics { contentDescription = "Reset framing" }
                            .testTag("fit_preview_reset_button"),
                        shape = RoundedCornerShape(999.dp),
                        color = Color.White.copy(alpha = 0.08f),
                        border = BorderStroke(0.6.dp, Color.White.copy(alpha = 0.14f)),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RestartAlt,
                            contentDescription = "Reset framing",
                            tint = Color.White,
                            modifier = Modifier
                                .padding(horizontal = 9.dp, vertical = 6.dp)
                                .size(17.dp),
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = showReadabilityPanel,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color.White.copy(alpha = 0.05f),
                    border = BorderStroke(0.6.dp, Color.White.copy(alpha = 0.10f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DarkMode,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(15.dp),
                                )
                                Text(
                                    text = "Dim for Readability",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                )
                            }
                            Text(
                                text = "${(dimAmount * 100f).roundToInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Slider(
                            value = dimAmount,
                            onValueChange = { onDimChange(it.coerceIn(0f, WallpaperCropMath.MAX_DIM_AMOUNT)) },
                            valueRange = 0f..WallpaperCropMath.MAX_DIM_AMOUNT,
                            enabled = !isApplying,
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.primary,
                                activeTrackColor = MaterialTheme.colorScheme.primary,
                                inactiveTrackColor = Color.White.copy(alpha = 0.18f),
                            ),
                            modifier = Modifier.testTag("fit_dim_slider"),
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.BlurOn,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(15.dp),
                                )
                                Text(
                                    text = "Soft Blur",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                )
                            }
                            Text(
                                text = "${(blurAmount * 100f).roundToInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Slider(
                            value = blurAmount,
                            onValueChange = { onBlurChange(it.coerceIn(0f, 1f)) },
                            valueRange = 0f..1f,
                            enabled = !isApplying,
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.primary,
                                activeTrackColor = MaterialTheme.colorScheme.primary,
                                inactiveTrackColor = Color.White.copy(alpha = 0.18f),
                            ),
                            modifier = Modifier.testTag("fit_blur_slider"),
                        )
                    }
                }
            }

            // Overlay preview mode pills (48dp touch height)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    0 to "Clean",
                    1 to "Home",
                    2 to "Lock",
                ).forEach { (idx, label) ->
                    val selected = overlayMode == idx
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onSelectOverlayMode(idx) }
                            .testTag("fit_overlay_mode_$idx"),
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.06f),
                        border = BorderStroke(
                            0.7.dp,
                            if (selected) Color.White.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.10f),
                        ),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = Color.White,
                            )
                        }
                    }
                }
            }

            // Target selector row (Home / Lock / Both)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    Triple(WallpaperTarget.HOME, "Home", Icons.Rounded.Home),
                    Triple(WallpaperTarget.LOCK, "Lock", Icons.Rounded.Lock),
                    Triple(WallpaperTarget.BOTH, "Both", Icons.Rounded.Smartphone),
                ).forEach { (item, label, icon) ->
                    val selected = !pairedLockHomeMode && target == item
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { onSelectTarget(item) }
                            .testTag("fit_target_${item.name}"),
                        shape = RoundedCornerShape(16.dp),
                        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.06f),
                        border = BorderStroke(
                            0.8.dp,
                            if (selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.12f),
                        ),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = if (selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.78f),
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) MaterialTheme.colorScheme.primary else Color.White,
                            )
                        }
                    }
                }
            }

            // Material You Palette & One-Tap Paired Lock + Soft Home toggles
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(enabled = hasPalette && !isApplying, onClick = onTogglePalettePreview)
                        .testTag("fit_palette_preview_toggle"),
                    shape = RoundedCornerShape(14.dp),
                    color = if (showPalettePreview) MaterialTheme.colorScheme.secondary.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f),
                    border = BorderStroke(
                        0.75.dp,
                        if (showPalettePreview) MaterialTheme.colorScheme.secondary else Color.White.copy(alpha = 0.12f),
                    ),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Palette,
                            contentDescription = null,
                            tint = if (showPalettePreview) MaterialTheme.colorScheme.secondary else Color.White.copy(alpha = 0.8f),
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (showPalettePreview) "Palette On" else "Material You",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (showPalettePreview) MaterialTheme.colorScheme.secondary else Color.White,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(enabled = !isApplying, onClick = onTogglePairedLockHomeMode)
                        .testTag("fit_paired_mode_toggle"),
                    shape = RoundedCornerShape(14.dp),
                    color = if (pairedLockHomeMode) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f),
                    border = BorderStroke(
                        0.75.dp,
                        if (pairedLockHomeMode) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.12f),
                    ),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BlurOn,
                            contentDescription = null,
                            tint = if (pairedLockHomeMode) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.8f),
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (pairedLockHomeMode) "Paired Active" else "Crisp Lock + Soft Home",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (pairedLockHomeMode) MaterialTheme.colorScheme.primary else Color.White,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }

            Text(
                text = "Simulated icons/clock are an approximation; final launcher parallax depends on your device.",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.56f),
            )
            }

            if (downloadError != null && !isResolvingCanonicalFile) {
                Text(
                    text = downloadError,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            } else if (statusMessage != null) {
                Text(
                    text = statusMessage,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            Button(
                onClick = onConfirm,
                enabled = canConfirm && !isApplying && !isResolvingCanonicalFile,
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("fit_preview_confirm_button"),
            ) {
                when {
                    isApplying || isResolvingCanonicalFile -> {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            if (isResolvingCanonicalFile) "Preparing Original Image…" else "Applying Exact Fit…",
                            style = MaterialTheme.typography.titleSmall,
                        )
                    }
                    !canConfirm -> {
                        Text(
                            text = "Full-Resolution Image Required",
                            style = MaterialTheme.typography.titleSmall,
                        )
                    }
                    else -> {
                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = when {
                                pairedLockHomeMode -> "Apply Paired Lock & Soft Home"
                                target == WallpaperTarget.HOME -> "Set Home Screen Wallpaper"
                                target == WallpaperTarget.LOCK -> "Set Lock Screen Wallpaper"
                                else -> "Set Both Wallpapers"
                            },
                            style = MaterialTheme.typography.titleSmall,
                        )
                    }
                }
            }
        }
    }
}
