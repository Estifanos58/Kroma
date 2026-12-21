package com.example.feature.detail

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperTarget
import com.example.domain.policy.WallpaperCropMath
import com.example.domain.policy.WallpaperCropSpec
import com.example.platform.wallpaper.WallpaperApplyManager
import com.example.ui.components.HomeLockFrameOverlay
import com.example.ui.components.KromaGlassIconButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Full-screen exact WYSIWYG phone-aspect-ratio preview & crop screen.
 *
 * Uses [WallpaperCropMath] identically to [WallpaperApplyManager.applyStaticWallpaper] so the
 * visible portion of the wallpaper inside the preview matches the exact bitmap applied to the phone.
 */
@Composable
fun WallpaperFitPreviewScreen(
    wallpaper: Wallpaper,
    screenWidthPx: Int,
    screenHeightPx: Int,
    isApplying: Boolean,
    statusMessage: String?,
    onBack: () -> Unit,
    onConfirmApply: (WallpaperTarget, WallpaperCropSpec) -> Unit,
) {
    BackHandler(enabled = !isApplying, onBack = onBack)

    var overlayMode by remember { mutableIntStateOf(1) } // 0 Clean, 1 Home, 2 Lock
    var target by remember { mutableStateOf(WallpaperTarget.BOTH) }
    var controlsVisible by remember { mutableStateOf(true) }

    var zoom by remember { mutableFloatStateOf(1f) }
    var normPanX by remember { mutableFloatStateOf(0f) }
    var normPanY by remember { mutableFloatStateOf(0f) }

    val localFile = remember(wallpaper.localFilePath) {
        wallpaper.localFilePath?.takeIf { File(it).exists() }?.let { File(it) }
    }
    val model: Any = localFile ?: wallpaper.previewUri

    // Real source image dimensions (post-EXIF for local files, updated via Coil onSuccess for remote)
    var srcWidth by remember(wallpaper.id) { mutableFloatStateOf(wallpaper.width.coerceAtLeast(0).toFloat()) }
    var srcHeight by remember(wallpaper.id) { mutableFloatStateOf(wallpaper.height.coerceAtLeast(0).toFloat()) }

    LaunchedEffect(localFile) {
        if (localFile != null) {
            val size = withContext(Dispatchers.IO) { WallpaperApplyManager.readImageSizeWithExif(localFile) }
            if (size != null) {
                srcWidth = size.first.toFloat()
                srcHeight = size.second.toFloat()
            }
        }
    }

    val safeScreenW = screenWidthPx.coerceAtLeast(1)
    val safeScreenH = screenHeightPx.coerceAtLeast(1)
    val phoneAspectRatio = safeScreenW.toFloat() / safeScreenH.toFloat()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        // Exact phone-aspect-ratio WYSIWYG viewport
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            val containerRatio = if (maxHeight > 0.dp) maxWidth / maxHeight else phoneAspectRatio
            val useFullWidth = containerRatio <= phoneAspectRatio
            val frameModifier = if (useFullWidth) {
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(phoneAspectRatio)
            } else {
                Modifier
                    .fillMaxSize()
                    .aspectRatio(phoneAspectRatio, matchHeightConstraintsFirst = true)
            }

            val matchesPhoneRatio = kotlin.math.abs(containerRatio - phoneAspectRatio) < 0.03f
            val viewportShape = RoundedCornerShape(if (matchesPhoneRatio) 0.dp else 18.dp)

            BoxWithConstraints(
                modifier = frameModifier
                    .clip(viewportShape)
                    .background(Color.Black)
                    .border(
                        width = if (matchesPhoneRatio) 0.dp else 1.dp,
                        color = Color.White.copy(alpha = 0.22f),
                        shape = viewportShape,
                    )
                    .testTag("fit_preview_viewport"),
                contentAlignment = Alignment.Center,
            ) {
                val density = LocalDensity.current
                val viewportWPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
                val viewportHPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)

                val effectiveSrcW = if (srcWidth > 0f) srcWidth else viewportWPx
                val effectiveSrcH = if (srcHeight > 0f) srcHeight else viewportHPx

                val transform = WallpaperCropMath.computePreviewTransform(
                    srcWidth = effectiveSrcW,
                    srcHeight = effectiveSrcH,
                    viewportWidth = viewportWPx,
                    viewportHeight = viewportHPx,
                    zoom = zoom,
                    normPanX = normPanX,
                    normPanY = normPanY,
                )

                val displayedWDp = with(density) { transform.displayedWidth.toDp() }
                val displayedHDp = with(density) { transform.displayedHeight.toDp() }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onTap = { controlsVisible = !controlsVisible },
                                onDoubleTap = {
                                    if (zoom > 1.15f) {
                                        zoom = 1f
                                        normPanX = 0f
                                        normPanY = 0f
                                    } else {
                                        zoom = 2f
                                    }
                                },
                            )
                        }
                        .pointerInput(effectiveSrcW, effectiveSrcH, viewportWPx, viewportHPx) {
                            detectTransformGestures { _, pan, gestureZoom, _ ->
                                val nextZoom = (zoom * gestureZoom).coerceIn(1f, 4f)
                                val nextTransform = WallpaperCropMath.computePreviewTransform(
                                    srcWidth = effectiveSrcW,
                                    srcHeight = effectiveSrcH,
                                    viewportWidth = viewportWPx,
                                    viewportHeight = viewportHPx,
                                    zoom = nextZoom,
                                    normPanX = normPanX,
                                    normPanY = normPanY,
                                )
                                val (nextX, nextY) = WallpaperCropMath.applyPanDelta(
                                    currentNormPanX = normPanX,
                                    currentNormPanY = normPanY,
                                    dragDeltaX = pan.x,
                                    dragDeltaY = pan.y,
                                    transform = nextTransform,
                                )
                                zoom = nextZoom
                                normPanX = nextX
                                normPanY = nextY
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    // Exact pixel-mapped image layer (matches WallpaperCropMath.computeSourceCropRect 1:1)
                    AsyncImage(
                        model = model,
                        contentDescription = wallpaper.title,
                        contentScale = ContentScale.FillBounds,
                        onSuccess = { state ->
                            if (localFile == null) {
                                val intrinsic = state.painter.intrinsicSize
                                if (intrinsic.width > 0f && intrinsic.height > 0f) {
                                    srcWidth = intrinsic.width
                                    srcHeight = intrinsic.height
                                }
                            }
                        },
                        modifier = Modifier
                            .requiredSize(width = displayedWDp, height = displayedHDp)
                            .graphicsLayer {
                                translationX = transform.translationX
                                translationY = transform.translationY
                            },
                    )
                }

                // Simulated Home / Lock Screen overlay chrome
                if (overlayMode == 1) {
                    HomeLockFrameOverlay(isLockScreen = false, showStatusBar = !controlsVisible)
                } else if (overlayMode == 2) {
                    HomeLockFrameOverlay(isLockScreen = true, showStatusBar = !controlsVisible)
                }
            }
        }

        // Top floating control bar
        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent),
                        ),
                    )
                    .statusBarsPadding()
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                KromaGlassIconButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    onClick = onBack,
                    modifier = Modifier.testTag("fit_preview_back_button"),
                )

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color.Black.copy(alpha = 0.62f),
                    border = BorderStroke(0.6.dp, Color.White.copy(alpha = 0.16f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CropFree,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "${safeScreenW}×${safeScreenH} · ${"%.2f".format(zoom)}× Exact Fit",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                        )
                    }
                }

                KromaGlassIconButton(
                    icon = if (controlsVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                    contentDescription = "Toggle controls",
                    onClick = { controlsVisible = !controlsVisible },
                )
            }
        }

        // Subtle tap-to-show pill when controls are hidden
        if (!controlsVisible) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 20.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .clickable { controlsVisible = true },
                shape = RoundedCornerShape(999.dp),
                color = Color.Black.copy(alpha = 0.62f),
                border = BorderStroke(0.6.dp, Color.White.copy(alpha = 0.18f)),
            ) {
                Text(
                    text = "Tap screen to show controls",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }

        // Bottom frosted exact-fit apply dock
        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Surface(
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                color = Color(0xFF0A0A0F).copy(alpha = 0.90f),
                border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.12f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Pinch hint + Zoom / Reset quick strip
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Pinch or drag to frame exact fit",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.7f),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            listOf(1f to "1×", 1.5f to "1.5×", 2f to "2×").forEach { (preset, label) ->
                                val active = kotlin.math.abs(zoom - preset) < 0.08f
                                Surface(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .clickable {
                                            zoom = preset
                                            if (preset == 1f) {
                                                normPanX = 0f
                                                normPanY = 0f
                                            }
                                        },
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
                            Surface(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable {
                                        zoom = 1f
                                        normPanX = 0f
                                        normPanY = 0f
                                    }
                                    .testTag("fit_preview_reset_button"),
                                shape = RoundedCornerShape(999.dp),
                                color = Color.White.copy(alpha = 0.08f),
                                border = BorderStroke(0.6.dp, Color.White.copy(alpha = 0.14f)),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.RestartAlt,
                                    contentDescription = "Reset framing",
                                    tint = Color.White,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp).size(16.dp),
                                )
                            }
                        }
                    }

                    // Overlay preview mode segmented pills
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(
                            0 to "Clean",
                            1 to "Home Preview",
                            2 to "Lock Preview",
                        ).forEach { (idx, label) ->
                            val selected = overlayMode == idx
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(42.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { overlayMode = idx }
                                    .testTag("fit_overlay_mode_$idx"),
                                shape = RoundedCornerShape(14.dp),
                                color = if (selected) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.05f),
                                border = BorderStroke(
                                    0.7.dp,
                                    if (selected) Color.White.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.10f),
                                ),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall,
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
                            val selected = target == item
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable { target = item }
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

                    if (statusMessage != null) {
                        Text(
                            text = statusMessage,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }

                    Button(
                        onClick = {
                            onConfirmApply(
                                target,
                                WallpaperCropSpec(
                                    zoom = zoom,
                                    normPanX = normPanX,
                                    normPanY = normPanY,
                                    targetWidthPx = safeScreenW,
                                    targetHeightPx = safeScreenH,
                                ),
                            )
                        },
                        enabled = !isApplying,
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
                        if (isApplying) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(Modifier.width(10.dp))
                            Text("Applying Exact Fit…", style = MaterialTheme.typography.titleSmall)
                        } else {
                            Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = when (target) {
                                    WallpaperTarget.HOME -> "Set Home Screen Wallpaper"
                                    WallpaperTarget.LOCK -> "Set Lock Screen Wallpaper"
                                    WallpaperTarget.BOTH -> "Set Both Wallpapers"
                                },
                                style = MaterialTheme.typography.titleSmall,
                            )
                        }
                    }
                }
            }
        }
    }
}
