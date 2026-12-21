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
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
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
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperTarget
import com.example.domain.policy.CropPreset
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
 * Guarantees single-source-of-truth parity:
 * - Always previews and crops the exact same canonical EXIF-normalized local file that
 *   [WallpaperApplyManager.applyStaticWallpaper] renders to the device wallpaper.
 * - While a remote asset is downloading its canonical file, Confirm is disabled so the user
 *   never frames a lower-resolution/different-aspect preview thumbnail.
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
    isDownloadingOriginal: Boolean = false,
) {
    BackHandler(enabled = !isApplying, onBack = onBack)

    var overlayMode by remember { mutableIntStateOf(1) } // 0 Clean, 1 Home, 2 Lock
    var target by remember { mutableStateOf(WallpaperTarget.BOTH) }
    var cropPreset by remember { mutableStateOf(CropPreset.EXACT_PHONE) }
    var controlsVisible by remember { mutableStateOf(true) }

    var zoom by remember { mutableFloatStateOf(1f) }
    var normPanX by remember { mutableFloatStateOf(0f) }
    var normPanY by remember { mutableFloatStateOf(0f) }

    val localFile = remember(wallpaper.localFilePath) {
        wallpaper.localFilePath?.takeIf { File(it).exists() }?.let { File(it) }
    }
    val model: Any? = localFile ?: if (isDownloadingOriginal) null else wallpaper.downloadUri ?: wallpaper.previewUri

    // Real post-EXIF image dimensions read directly from the canonical local file whenever available
    var srcWidth by remember(wallpaper.id, localFile?.absolutePath) {
        mutableFloatStateOf(wallpaper.width.coerceAtLeast(0).toFloat())
    }
    var srcHeight by remember(wallpaper.id, localFile?.absolutePath) {
        mutableFloatStateOf(wallpaper.height.coerceAtLeast(0).toFloat())
    }

    LaunchedEffect(localFile?.absolutePath) {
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
    val (targetW, targetH) = remember(safeScreenW, safeScreenH, cropPreset) {
        cropPreset.targetDimensions(safeScreenW, safeScreenH)
    }
    val viewportAspectRatio = targetW.toFloat() / targetH.toFloat()

    val currentSpec = WallpaperCropSpec(
        zoom = zoom,
        normPanX = normPanX,
        normPanY = normPanY,
        targetWidthPx = targetW,
        targetHeightPx = targetH,
    )
    val upscaleWarning = remember(srcWidth, srcHeight, currentSpec) {
        srcWidth > 0f && srcHeight > 0f &&
            WallpaperCropMath.isUpscaledWarning(srcWidth.toInt(), srcHeight.toInt(), currentSpec)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            val containerRatio = if (maxHeight > 0.dp) maxWidth / maxHeight else viewportAspectRatio
            val useFullWidth = containerRatio <= viewportAspectRatio
            val frameModifier = if (useFullWidth) {
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(viewportAspectRatio)
            } else {
                Modifier
                    .fillMaxSize()
                    .aspectRatio(viewportAspectRatio, matchHeightConstraintsFirst = true)
            }

            val matchesContainer = kotlin.math.abs(containerRatio - viewportAspectRatio) < 0.03f
            val viewportShape = RoundedCornerShape(if (matchesContainer) 0.dp else 18.dp)

            BoxWithConstraints(
                modifier = frameModifier
                    .clip(viewportShape)
                    .background(Color.Black)
                    .border(
                        width = if (matchesContainer) 0.dp else 1.dp,
                        color = Color.White.copy(alpha = 0.24f),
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
                    if (model != null) {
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
                    } else {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = "Fetching canonical full-resolution image…",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White.copy(alpha = 0.85f),
                            )
                        }
                    }
                }

                if (overlayMode == 1) {
                    HomeLockFrameOverlay(isLockScreen = false, showStatusBar = !controlsVisible)
                } else if (overlayMode == 2) {
                    HomeLockFrameOverlay(isLockScreen = true, showStatusBar = !controlsVisible)
                }
            }
        }

        // Top floating bar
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
                        Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent)),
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
                    color = Color.Black.copy(alpha = 0.64f),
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
                            text = "${targetW}×${targetH} · ${"%.2f".format(zoom)}×",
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

        if (!controlsVisible) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 20.dp)
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(999.dp))
                    .clickable { controlsVisible = true },
                shape = RoundedCornerShape(999.dp),
                color = Color.Black.copy(alpha = 0.64f),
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

        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            FitPreviewBottomDock(
                cropPreset = cropPreset,
                zoom = zoom,
                overlayMode = overlayMode,
                target = target,
                isResolvingCanonicalFile = isDownloadingOriginal,
                isUpscaledWarning = upscaleWarning,
                isApplying = isApplying,
                statusMessage = statusMessage,
                onSelectPreset = { next ->
                    cropPreset = next
                    zoom = 1f
                    normPanX = 0f
                    normPanY = 0f
                },
                onSelectZoom = { preset ->
                    zoom = preset
                    if (preset == 1f) {
                        normPanX = 0f
                        normPanY = 0f
                    }
                },
                onReset = {
                    cropPreset = CropPreset.EXACT_PHONE
                    zoom = 1f
                    normPanX = 0f
                    normPanY = 0f
                },
                onSelectOverlayMode = { overlayMode = it },
                onSelectTarget = { target = it },
                onConfirm = { onConfirmApply(target, currentSpec) },
            )
        }
    }
}
