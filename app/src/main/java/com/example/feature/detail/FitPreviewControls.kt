package com.example.feature.detail

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.WallpaperTarget
import com.example.domain.policy.CropPreset
import com.example.domain.policy.FitMode
import com.example.domain.policy.OriginalBorderMode
import com.example.domain.policy.WallpaperCropMath
import kotlin.math.roundToInt

private val BorderColorSwatches: List<Pair<Long, String>> = listOf(
    0xFF101520L to "Obsidian",
    0xFF1E293BL to "Slate",
    0xFF2D1B36L to "Plum",
    0xFF142A24L to "Forest",
    0xFF3A2419L to "Umber",
    0xFF2E2E32L to "Graphite",
    0xFFE8EDF5L to "Mist",
)

@Composable
internal fun FitPreviewBottomDock(
    fitMode: FitMode,
    cropPreset: CropPreset,
    borderMode: OriginalBorderMode,
    borderColorHex: Long,
    suggestedDominantHex: Long?,
    zoom: Float,
    dimAmount: Float,
    blurAmount: Float,
    showReadabilityPanel: Boolean,
    target: WallpaperTarget,
    isResolvingCanonicalFile: Boolean,
    isUpscaledWarning: Boolean,
    isApplying: Boolean,
    statusMessage: String?,
    onSelectFitMode: (FitMode) -> Unit,
    onSelectBorderMode: (OriginalBorderMode) -> Unit,
    onSelectBorderColor: (Long) -> Unit,
    onSelectPreset: (CropPreset) -> Unit,
    onSelectZoom: (Float) -> Unit,
    onToggleReadabilityPanel: () -> Unit,
    onDimChange: (Float) -> Unit,
    onBlurChange: (Float) -> Unit,
    onReset: () -> Unit,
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
        color = Color(0xFF0A0B10).copy(alpha = 0.90f),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
        ) {
            HorizontalDivider(thickness = 0.5.dp, color = Color.White.copy(alpha = 0.08f))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (canConfirm) {
                    if (isUpscaledWarning && !isResolvingCanonicalFile) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "Zoomed past source detail (>1.5×)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    // Row 1: Minimal segmented control for scaling mode (Fit / Fill / Adjust)
                    MinimalSegmentedTrack(
                        items = listOf(
                            FitMode.FIT to "Fit",
                            FitMode.FILL to "Fill",
                            FitMode.ADJUST to "Adjust",
                        ),
                        selected = fitMode,
                        enabled = !isApplying,
                        tagPrefix = "fit_mode_",
                        onSelect = onSelectFitMode,
                    )

                    // Row 2: Contextual controls (border / presets / hint) + quiet icon tools (Tune, Reset)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            when (fitMode) {
                                FitMode.FIT -> {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        OriginalBorderMode.entries.forEach { mode ->
                                            val active = borderMode == mode
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(48.dp)
                                                    .clip(RoundedCornerShape(999.dp))
                                                    .clickable(
                                                        enabled = !isApplying,
                                                        role = Role.RadioButton,
                                                    ) { onSelectBorderMode(mode) }
                                                    .testTag("fit_border_${mode.name}"),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(999.dp))
                                                        .background(
                                                            if (active) {
                                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                                                            } else {
                                                                Color.Transparent
                                                            },
                                                        )
                                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Text(
                                                        text = mode.label,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                                        color = if (active) {
                                                            MaterialTheme.colorScheme.primary
                                                        } else {
                                                            Color.White.copy(alpha = 0.56f)
                                                        },
                                                        maxLines = 1,
                                                        softWrap = false,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                                FitMode.FILL -> {
                                    Text(
                                        text = "Pinch or drag to reframe",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.50f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(start = 6.dp),
                                    )
                                }
                                FitMode.ADJUST -> {
                                    LazyRow(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        val adjustPresets = CropPreset.entries.filter { it != CropPreset.ORIGINAL }
                                        items(adjustPresets, key = { it.name }, contentType = { "crop_preset" }) { preset ->
                                            val active = cropPreset == preset
                                            MinimalTextChip(
                                                label = preset.label,
                                                selected = active,
                                                enabled = !isApplying,
                                                testTag = "fit_preset_${preset.name}",
                                                onClick = { onSelectPreset(preset) },
                                            )
                                        }
                                        items(
                                            listOf(1f to "1×", 1.5f to "1.5×", 2f to "2×"),
                                            key = { it.second },
                                            contentType = { "zoom_preset" },
                                        ) { (preset, label) ->
                                            val active = kotlin.math.abs(zoom - preset) < 0.08f
                                            MinimalTextChip(
                                                label = label,
                                                selected = active,
                                                enabled = !isApplying,
                                                onClick = { onSelectZoom(preset) },
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        val hasEffects = dimAmount > 0.005f || blurAmount > 0.005f
                        IconButton(
                            onClick = onToggleReadabilityPanel,
                            enabled = !isApplying,
                            modifier = Modifier
                                .semantics { contentDescription = "Toggle dim and blur controls" }
                                .testTag("fit_readability_toggle"),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Tune,
                                    contentDescription = null,
                                    tint = if (showReadabilityPanel || hasEffects) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        Color.White.copy(alpha = 0.72f)
                                    },
                                    modifier = Modifier.size(19.dp),
                                )
                                if (hasEffects) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primary)
                                            .testTag("fit_readability_badge"),
                                    )
                                }
                            }
                        }
                        IconButton(
                            onClick = onReset,
                            enabled = !isApplying,
                            modifier = Modifier
                                .semantics { contentDescription = "Reset framing" }
                                .testTag("fit_preview_reset_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.RestartAlt,
                                contentDescription = "Reset framing",
                                tint = Color.White.copy(alpha = 0.72f),
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }

                    // Color swatch dots appear only when Fit + Color border is active
                    AnimatedVisibility(
                        visible = fitMode == FitMode.FIT && borderMode == OriginalBorderMode.COLOR,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically(),
                    ) {
                        val swatches = buildList {
                            if (suggestedDominantHex != null) {
                                add((suggestedDominantHex or 0xFF000000L) to "Match image")
                            }
                            addAll(BorderColorSwatches)
                        }.distinctBy { it.first }
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 2.dp),
                        ) {
                            items(swatches, key = { it.first }, contentType = { "border_swatch" }) { (hex, label) ->
                                val selected = (borderColorHex or 0xFF000000L) == hex
                                Box(
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .clickable(enabled = !isApplying) { onSelectBorderColor(hex) }
                                        .semantics { contentDescription = "Border color $label" }
                                        .testTag("fit_border_swatch_${hex.toString(16)}"),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(if (selected) 24.dp else 22.dp)
                                            .clip(CircleShape)
                                            .background(Color(hex))
                                            .border(
                                                width = if (selected) 2.dp else 0.75.dp,
                                                color = if (selected) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    Color.White.copy(alpha = 0.28f)
                                                },
                                                shape = CircleShape,
                                            ),
                                    )
                                }
                            }
                        }
                    }

                    // Collapsible dim / soft blur sliders
                    AnimatedVisibility(
                        visible = showReadabilityPanel,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White.copy(alpha = 0.05f))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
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
                                        tint = Color.White.copy(alpha = 0.72f),
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = "Dim",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.85f),
                                    )
                                }
                                Text(
                                    text = "${(dimAmount * 100f).roundToInt()}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Medium,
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
                                    inactiveTrackColor = Color.White.copy(alpha = 0.16f),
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
                                        tint = Color.White.copy(alpha = 0.72f),
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = "Blur",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.85f),
                                    )
                                }
                                Text(
                                    text = "${(blurAmount * 100f).roundToInt()}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Medium,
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
                                    inactiveTrackColor = Color.White.copy(alpha = 0.16f),
                                ),
                                modifier = Modifier.testTag("fit_blur_slider"),
                            )
                        }
                    }

                    // Row 3: Unified target + live display selector (Home / Lock / Both) + minimal icon toggles
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        MinimalSegmentedTrack(
                            items = listOf(
                                WallpaperTarget.HOME to "Home",
                                WallpaperTarget.LOCK to "Lock",
                                WallpaperTarget.BOTH to "Both",
                            ),
                            selected = if (pairedLockHomeMode) WallpaperTarget.BOTH else target,
                            enabled = !isApplying,
                            tagPrefix = "fit_target_",
                            onSelect = onSelectTarget,
                            modifier = Modifier.weight(1f),
                        )

                        IconButton(
                            onClick = onTogglePalettePreview,
                            enabled = hasPalette && !isApplying,
                            modifier = Modifier
                                .semantics {
                                    contentDescription = if (showPalettePreview) {
                                        "Disable Material You palette preview"
                                    } else {
                                        "Preview Material You palette"
                                    }
                                }
                                .testTag("fit_palette_preview_toggle"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Palette,
                                contentDescription = null,
                                tint = when {
                                    showPalettePreview -> MaterialTheme.colorScheme.primary
                                    hasPalette -> Color.White.copy(alpha = 0.72f)
                                    else -> Color.White.copy(alpha = 0.30f)
                                },
                                modifier = Modifier.size(19.dp),
                            )
                        }
                        IconButton(
                            onClick = onTogglePairedLockHomeMode,
                            enabled = !isApplying,
                            modifier = Modifier
                                .semantics {
                                    contentDescription = if (pairedLockHomeMode) {
                                        "Disable crisp lock and soft home mode"
                                    } else {
                                        "Enable crisp lock and soft home mode"
                                    }
                                }
                                .testTag("fit_paired_mode_toggle"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.BlurOn,
                                contentDescription = null,
                                tint = if (pairedLockHomeMode) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    Color.White.copy(alpha = 0.72f)
                                },
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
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

                Spacer(Modifier.height(2.dp))

                // Row 4: Clean high-contrast pill Apply CTA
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
                        .height(50.dp)
                        .testTag("fit_preview_confirm_button"),
                ) {
                    when {
                        isApplying || isResolvingCanonicalFile -> {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = if (isResolvingCanonicalFile) "Preparing Original Image…" else "Applying…",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        !canConfirm -> {
                            Text(
                                text = "Full-Resolution Image Required",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                        else -> {
                            Text(
                                text = when {
                                    pairedLockHomeMode -> "Apply Paired Lock & Soft Home"
                                    target == WallpaperTarget.HOME -> "Set Home"
                                    target == WallpaperTarget.LOCK -> "Set Lock"
                                    else -> "Set Both"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Borderless quiet segmented control with a subtle 36dp inner visual track
 * and full 48dp accessible touch targets on each segment.
 */
@Composable
private fun <T : Enum<T>> MinimalSegmentedTrack(
    items: List<Pair<T, String>>,
    selected: T,
    enabled: Boolean,
    tagPrefix: String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Subtle 36dp visual track sitting behind the 48dp touch areas
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(Color.White.copy(alpha = 0.07f)),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .padding(horizontal = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEach { (value, label) ->
                val active = selected == value
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(999.dp))
                        .clickable(enabled = enabled, role = Role.Tab) { onSelect(value) }
                        .testTag("$tagPrefix${value.name}"),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(30.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                if (active) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                                } else {
                                    Color.Transparent
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (active) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                Color.White.copy(alpha = 0.58f)
                            },
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MinimalTextChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    testTag: String? = null,
) {
    val baseMod = Modifier
        .height(48.dp)
        .clip(RoundedCornerShape(999.dp))
        .clickable(enabled = enabled, role = Role.RadioButton, onClick = onClick)
    Box(
        modifier = if (testTag != null) baseMod.testTag(testTag) else baseMod,
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(
                    if (selected) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                    } else {
                        Color.Transparent
                    },
                )
                .padding(horizontal = 10.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    Color.White.copy(alpha = 0.58f)
                },
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}
