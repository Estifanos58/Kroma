package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.platform.media.WallpaperPalette

/**
 * Realistic Home / Lock screen phone chrome overlay for WYSIWYG wallpaper preview.
 * Pass [compactFrame] = true when displayed inside [com.example.feature.detail.RealisticPhoneFrame]
 * so clocks, icons, search bar, and shortcuts scale proportionally around the punch-hole cutout
 * without applying outer system status-bar insets.
 */
@Composable
fun HomeLockFrameOverlay(
    isLockScreen: Boolean,
    modifier: Modifier = Modifier,
    showStatusBar: Boolean = true,
    palette: WallpaperPalette? = null,
    compactFrame: Boolean = false,
) {
    val primaryTint = palette?.let { Color(it.primaryArgb) }
    val secondaryTint = palette?.let { Color(it.secondaryArgb) }
    val tertiaryTint = palette?.let { Color(it.tertiaryArgb) }
    val containerTint = palette?.let { Color(it.containerArgb) }
    val onContainerTint = palette?.let { Color(it.onContainerArgb) }

    val statusMod = if (compactFrame) Modifier else Modifier.statusBarsPadding()

    Box(modifier = modifier.fillMaxSize()) {
        // Simulated status bar arranged neatly on both sides of the punch-hole camera
        if (showStatusBar) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .then(statusMod)
                    .padding(
                        horizontal = if (compactFrame) 14.dp else 22.dp,
                        vertical = if (compactFrame) 6.dp else 6.dp,
                    ),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "09:41",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = if (compactFrame) 9.sp else 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = Color.White.copy(alpha = 0.92f),
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(if (compactFrame) 3.dp else 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(if (compactFrame) 4.dp else 6.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.9f)),
                    )
                    Box(
                        modifier = Modifier
                            .size(
                                width = if (compactFrame) 11.dp else 16.dp,
                                height = if (compactFrame) 5.dp else 8.dp,
                            )
                            .clip(RoundedCornerShape(2.dp))
                            .background(Color.White.copy(alpha = 0.85f)),
                    )
                }
            }
        }

        if (isLockScreen) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .then(statusMod)
                    .padding(top = if (compactFrame) 30.dp else 54.dp)
                    .testTag("preview_overlay_lock"),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.size(if (compactFrame) 11.dp else 18.dp),
                )
                Spacer(modifier = Modifier.height(if (compactFrame) 3.dp else 6.dp))
                Text(
                    text = "Mon, Dec 21",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = if (compactFrame) 9.sp else 16.sp,
                    ),
                    color = Color.White.copy(alpha = 0.9f),
                )
                Text(
                    text = "09:41",
                    style = MaterialTheme.typography.displayLarge.copy(
                        fontSize = if (compactFrame) 38.sp else 72.sp,
                        lineHeight = if (compactFrame) 40.sp else 76.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = if (compactFrame) (-1).sp else (-2).sp,
                    ),
                    color = primaryTint ?: Color.White,
                )
                Spacer(modifier = Modifier.height(if (compactFrame) 6.dp else 14.dp))
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = (containerTint ?: Color.Black).copy(alpha = 0.44f),
                    border = BorderStroke(0.6.dp, (primaryTint ?: Color.White).copy(alpha = 0.28f)),
                ) {
                    Text(
                        text = if (palette != null) "Material You · ${palette.primaryHex}" else "Exact screen fit",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = if (compactFrame) 8.sp else 11.sp,
                        ),
                        color = (onContainerTint ?: Color.White).copy(alpha = 0.94f),
                        modifier = Modifier.padding(
                            horizontal = if (compactFrame) 8.dp else 14.dp,
                            vertical = if (compactFrame) 4.dp else 8.dp,
                        ),
                    )
                }
                if (palette != null) {
                    Spacer(modifier = Modifier.height(if (compactFrame) 5.dp else 10.dp))
                    PaletteSwatchStrip(palette = palette, compact = compactFrame)
                }
            }
            // Simulated lock-screen quick shortcuts
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(
                        horizontal = if (compactFrame) 14.dp else 28.dp,
                        vertical = if (compactFrame) 14.dp else 22.dp,
                    ),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val btnSize = if (compactFrame) 26.dp else 44.dp
                val iconSize = if (compactFrame) 12.dp else 18.dp
                Box(
                    modifier = Modifier
                        .size(btnSize)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.48f))
                        .border(0.6.dp, Color.White.copy(alpha = 0.26f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.FlashlightOn, contentDescription = null, tint = Color.White, modifier = Modifier.size(iconSize))
                }
                Box(
                    modifier = Modifier
                        .size(btnSize)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.48f))
                        .border(0.6.dp, Color.White.copy(alpha = 0.26f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.CameraAlt, contentDescription = null, tint = Color.White, modifier = Modifier.size(iconSize))
                }
            }
        } else {
            // Realistic Home screen clock + app grid + search pill + dock
            val padH = if (compactFrame) 12.dp else 20.dp
            val iconTile = if (compactFrame) 24.dp else 46.dp
            val iconRadius = if (compactFrame) 7.dp else 14.dp
            val dockTile = if (compactFrame) 25.dp else 48.dp

            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .then(statusMod)
                    .padding(
                        top = if (compactFrame) 28.dp else 48.dp,
                        start = padH,
                        end = padH,
                    )
                    .testTag("preview_overlay_home"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(if (compactFrame) 8.dp else 18.dp),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "09:41",
                        style = MaterialTheme.typography.displayMedium.copy(
                            fontSize = if (compactFrame) 24.sp else 42.sp,
                            lineHeight = if (compactFrame) 26.sp else 44.sp,
                        ),
                        color = (primaryTint ?: Color.White).copy(alpha = 0.96f),
                    )
                    Text(
                        text = "Mon, Dec 21 · 21°",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontSize = if (compactFrame) 8.sp else 12.sp,
                        ),
                        color = (onContainerTint ?: Color.White).copy(alpha = 0.85f),
                    )
                }
                if (palette != null) {
                    PaletteSwatchStrip(palette = palette, compact = compactFrame)
                } else if (!compactFrame) {
                    Spacer(modifier = Modifier.height(6.dp))
                }
                // Simulated app row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    repeat(4) { idx ->
                        val iconTint = when (idx % 3) {
                            0 -> primaryTint
                            1 -> secondaryTint
                            else -> tertiaryTint
                        } ?: Color.White
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                modifier = Modifier
                                    .size(iconTile)
                                    .clip(RoundedCornerShape(iconRadius))
                                    .background((containerTint ?: iconTint).copy(alpha = if (palette != null) 0.74f else 0.22f))
                                    .border(
                                        0.7.dp,
                                        iconTint.copy(alpha = if (palette != null) 0.65f else 0.28f),
                                        RoundedCornerShape(iconRadius),
                                    ),
                            )
                            Spacer(modifier = Modifier.height(if (compactFrame) 2.dp else 4.dp))
                            Box(
                                modifier = Modifier
                                    .width(if (compactFrame) 18.dp else 34.dp)
                                    .height(if (compactFrame) 3.dp else 5.dp)
                                    .clip(RoundedCornerShape(99.dp))
                                    .background((onContainerTint ?: Color.White).copy(alpha = 0.35f)),
                            )
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(
                        start = padH,
                        end = padH,
                        bottom = if (compactFrame) 14.dp else 18.dp,
                    ),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(if (compactFrame) 7.dp else 14.dp),
            ) {
                // Search pill
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (compactFrame) 22.dp else 42.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background((containerTint ?: Color.Black).copy(alpha = if (palette != null) 0.78f else 0.38f))
                        .border(
                            0.7.dp,
                            (primaryTint ?: Color.White).copy(alpha = if (palette != null) 0.45f else 0.22f),
                            RoundedCornerShape(999.dp),
                        )
                        .padding(horizontal = if (compactFrame) 8.dp else 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Rounded.Search,
                        contentDescription = null,
                        tint = (primaryTint ?: Color.White).copy(alpha = 0.88f),
                        modifier = Modifier.size(if (compactFrame) 10.dp else 16.dp),
                    )
                    Spacer(modifier = Modifier.width(if (compactFrame) 4.dp else 8.dp))
                    Text(
                        "Search",
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = if (compactFrame) 8.sp else 12.sp,
                        ),
                        color = (onContainerTint ?: Color.White).copy(alpha = 0.80f),
                    )
                }
                // Dock icons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    repeat(4) { idx ->
                        val dockTint = when (idx % 3) {
                            0 -> primaryTint
                            1 -> secondaryTint
                            else -> tertiaryTint
                        } ?: Color.White
                        Box(
                            modifier = Modifier
                                .size(dockTile)
                                .clip(RoundedCornerShape(iconRadius))
                                .background((containerTint ?: dockTint).copy(alpha = if (palette != null) 0.78f else 0.26f))
                                .border(
                                    0.7.dp,
                                    dockTint.copy(alpha = if (palette != null) 0.65f else 0.30f),
                                    RoundedCornerShape(iconRadius),
                                ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PaletteSwatchStrip(palette: WallpaperPalette, compact: Boolean = false) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = Color.Black.copy(alpha = 0.50f),
        border = BorderStroke(0.6.dp, Color.White.copy(alpha = 0.16f)),
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = if (compact) 6.dp else 10.dp,
                vertical = if (compact) 3.dp else 6.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            listOf(
                palette.primaryArgb,
                palette.secondaryArgb,
                palette.tertiaryArgb,
                palette.containerArgb,
            ).forEach { argb ->
                Box(
                    modifier = Modifier
                        .size(if (compact) 8.dp else 14.dp)
                        .clip(CircleShape)
                        .background(Color(argb))
                        .border(0.5.dp, Color.White.copy(alpha = 0.35f), CircleShape),
                )
            }
        }
    }
}
