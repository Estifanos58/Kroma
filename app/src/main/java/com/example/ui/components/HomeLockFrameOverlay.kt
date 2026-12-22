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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.platform.media.WallpaperPalette

/**
 * Realistic Home / Lock screen phone chrome overlay for WYSIWYG wallpaper preview.
 */
@Composable
fun HomeLockFrameOverlay(
    isLockScreen: Boolean,
    modifier: Modifier = Modifier,
    showStatusBar: Boolean = true,
    palette: WallpaperPalette? = null,
) {
    val primaryTint = palette?.let { Color(it.primaryArgb) }
    val secondaryTint = palette?.let { Color(it.secondaryArgb) }
    val tertiaryTint = palette?.let { Color(it.tertiaryArgb) }
    val containerTint = palette?.let { Color(it.containerArgb) }
    val onContainerTint = palette?.let { Color(it.onContainerArgb) }

    Box(modifier = modifier.fillMaxSize()) {
        // Subtle simulated status bar
        if (showStatusBar) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 22.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "09:41",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = Color.White.copy(alpha = 0.9f),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.9f)))
                    Box(modifier = Modifier.size(width = 16.dp, height = 8.dp).clip(RoundedCornerShape(3.dp)).background(Color.White.copy(alpha = 0.85f)))
                }
            }
        }

        if (isLockScreen) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 54.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Monday, Dec 21",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White.copy(alpha = 0.9f),
                )
                Text(
                    text = "09:41",
                    style = MaterialTheme.typography.displayLarge.copy(
                        fontSize = 72.sp,
                        lineHeight = 76.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-2).sp,
                    ),
                    color = primaryTint ?: Color.White,
                )
                Spacer(modifier = Modifier.height(14.dp))
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = (containerTint ?: Color.Black).copy(alpha = 0.44f),
                    border = BorderStroke(0.6.dp, (primaryTint ?: Color.White).copy(alpha = 0.28f)),
                ) {
                    Text(
                        text = if (palette != null) "Material You · ${palette.primaryHex}" else "Kroma · Exact screen fit preview",
                        style = MaterialTheme.typography.labelSmall,
                        color = (onContainerTint ?: Color.White).copy(alpha = 0.94f),
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
                if (palette != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    PaletteSwatchStrip(palette = palette)
                }
            }
            // Simulated lock-screen quick shortcuts
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp, vertical = 22.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.42f))
                        .border(0.6.dp, Color.White.copy(alpha = 0.22f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.FlashlightOn, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                }
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.42f))
                        .border(0.6.dp, Color.White.copy(alpha = 0.22f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.CameraAlt, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                }
            }
        } else {
            // Realistic Home screen search pill + app grid + dock
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(top = 48.dp, start = 20.dp, end = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "09:41",
                        style = MaterialTheme.typography.displayMedium.copy(fontSize = 42.sp, lineHeight = 44.sp),
                        color = (primaryTint ?: Color.White).copy(alpha = 0.96f),
                    )
                    Text(
                        text = "Mon, Dec 21 · 21°",
                        style = MaterialTheme.typography.labelMedium,
                        color = (onContainerTint ?: Color.White).copy(alpha = 0.85f),
                    )
                }
                if (palette != null) {
                    PaletteSwatchStrip(palette = palette)
                } else {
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
                                    .size(46.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background((containerTint ?: iconTint).copy(alpha = if (palette != null) 0.72f else 0.20f))
                                    .border(0.8.dp, iconTint.copy(alpha = if (palette != null) 0.65f else 0.24f), RoundedCornerShape(14.dp)),
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Box(
                                modifier = Modifier
                                    .width(34.dp)
                                    .height(5.dp)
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
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Search pill
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background((containerTint ?: Color.Black).copy(alpha = if (palette != null) 0.78f else 0.34f))
                        .border(0.8.dp, (primaryTint ?: Color.White).copy(alpha = if (palette != null) 0.45f else 0.20f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Rounded.Search,
                        contentDescription = null,
                        tint = (primaryTint ?: Color.White).copy(alpha = 0.88f),
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        "Search",
                        style = MaterialTheme.typography.bodySmall,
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
                                .size(48.dp)
                                .clip(RoundedCornerShape(15.dp))
                                .background((containerTint ?: dockTint).copy(alpha = if (palette != null) 0.78f else 0.24f))
                                .border(0.8.dp, dockTint.copy(alpha = if (palette != null) 0.65f else 0.26f), RoundedCornerShape(15.dp)),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PaletteSwatchStrip(palette: WallpaperPalette) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = Color.Black.copy(alpha = 0.48f),
        border = BorderStroke(0.6.dp, Color.White.copy(alpha = 0.16f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(Color(argb))
                        .border(0.5.dp, Color.White.copy(alpha = 0.35f), CircleShape),
                )
            }
        }
    }
}

