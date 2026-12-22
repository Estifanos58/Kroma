package com.example.feature.detail

import android.graphics.Bitmap
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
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
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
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
import com.example.platform.media.DominantColorExtractor
import com.example.platform.media.WallpaperPalette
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
    onConfirmPairedApply: ((WallpaperCropSpec) -> Unit)? = null,
    isDownloadingOriginal: Boolean = false,
    downloadError: String? = null,
    onRetryDownload: (() -> Unit)? = null,
) {
    BackHandler(enabled = !isApplying, onBack = onBack)

    var overlayMode by remember { mutableIntStateOf(1) } // 0 Clean, 1 Home, 2 Lock
    var target by remember { mutableStateOf(WallpaperTarget.BOTH) }
    var cropPreset by remember { mutableStateOf(CropPreset.ORIGINAL) }
    var controlsVisible by remember { mutableStateOf(true) }

    var zoom by remember { mutableFloatStateOf(1f) }
    var normPanX by remember { mutableFloatStateOf(0f) }
    var normPanY by remember { mutableFloatStateOf(0f) }
    var dimAmount by remember { mutableFloatStateOf(0f) }
    var blurAmount by remember { mutableFloatStateOf(0f) }
    var showReadabilityPanel by remember { mutableStateOf(false) }
    var showPalettePreview by remember { mutableStateOf(false) }
    var pairedLockHomeMode by remember { mutableStateOf(false) }

    val localFile = remember(wallpaper.localFilePath) {
        wallpaper.localFilePath?.takeIf { File(it).exists() }?.let { File(it) }
    }
    val hasCanonicalLocalFile = localFile != null && localFile.exists()

    // Real post-EXIF image dimensions read directly from the canonical local file whenever available
    var srcWidth by remember(wallpaper.id, localFile?.absolutePath) {
        mutableFloatStateOf(wallpaper.width.coerceAtLeast(0).toFloat())
    }
    var srcHeight by remember(wallpaper.id, localFile?.absolutePath) {
        mutableFloatStateOf(wallpaper.height.coerceAtLeast(0).toFloat())
    }

    var extractedPalette by remember(localFile?.absolutePath) { mutableStateOf<WallpaperPalette?>(null) }

    LaunchedEffect(localFile?.absolutePath) {
        if (localFile != null) {
            val (size, palette) = withContext(Dispatchers.IO) {
                WallpaperApplyManager.readImageSizeWithExif(localFile) to
                    DominantColorExtractor.extractPaletteFromFile(localFile)
            }
            if (size != null) {
                srcWidth = size.first.toFloat()
                srcHeight = size.second.toFloat()
            }
            extractedPalette = palette
        }
    }

    val effectivePreviewDim = if (pairedLockHomeMode && overlayMode == 1) 0.34f else dimAmount
    val effectivePreviewBlur = if (pairedLockHomeMode && overlayMode == 1) 0.38f else blurAmount

    // API 24-30 software blur preview bitmap (API 31+ uses GPU Modifier.blur directly)
    var legacyBlurPreview by remember(localFile?.absolutePath) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(localFile?.absolutePath, effectivePreviewBlur) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) return@LaunchedEffect
        val file = localFile
        if (file == null || effectivePreviewBlur <= 0.005f) {
            legacyBlurPreview = null
            return@LaunchedEffect
        }
        legacyBlurPreview = withContext(Dispatchers.IO) {
            val base = WallpaperApplyManager.decodeBoundedBitmapWithExif(file, maxDimension = 720)
                ?: return@withContext null
            val blurred = WallpaperApplyManager.applySoftBlur(base, effectivePreviewBlur)
            if (blurred !== base) base.recycle()
            blurred
        }
    }

    val safeScreenW = screenWidthPx.coerceAtLeast(1)
    val safeScreenH = screenHeightPx.coerceAtLeast(1)
    val (targetW, targetH) = remember(safeScreenW, safeScreenH, cropPreset, srcWidth, srcHeight) {
        cropPreset.targetDimensions(
            screenWidthPx = safeScreenW,
            screenHeightPx = safeScreenH,
            sourceWidthPx = srcWidth.toInt(),
            sourceHeightPx = srcHeight.toInt(),
        )
    }
    val viewportAspectRatio = targetW.toFloat() / targetH.toFloat()
    val isOriginalMode = cropPreset == CropPreset.ORIGINAL

    val currentSpec = WallpaperCropSpec(
        zoom = zoom,
        normPanX = normPanX,
        normPanY = normPanY,
        targetWidthPx = targetW,
        targetHeightPx = targetH,
        dimAmount = dimAmount,
        blurAmount = blurAmount,
        preserveOriginal = isOriginalMode,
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
                    fitInside = isOriginalMode,
                )

                val displayedWDp = with(density) { transform.displayedWidth.toDp() }
                val displayedHDp = with(density) { transform.displayedHeight.toDp() }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(hasCanonicalLocalFile) {
                            detectTapGestures(
                                onTap = { controlsVisible = !controlsVisible },
                                onDoubleTap = {
                                    if (!hasCanonicalLocalFile) return@detectTapGestures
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
                        .pointerInput(hasCanonicalLocalFile, effectiveSrcW, effectiveSrcH, viewportWPx, viewportHPx) {
                            if (!hasCanonicalLocalFile) return@pointerInput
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
                                    fitInside = isOriginalMode,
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
                    when {
                        hasCanonicalLocalFile -> {
                            val gpuBlurModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && effectivePreviewBlur > 0.005f) {
                                Modifier.blur(
                                    radius = WallpaperCropMath.blurRadiusDp(effectivePreviewBlur).dp,
                                    edgeTreatment = BlurredEdgeTreatment.Rectangle,
                                )
                            } else {
                                Modifier
                            }
                            val imageModifier = Modifier
                                .requiredSize(width = displayedWDp, height = displayedHDp)
                                .graphicsLayer {
                                    translationX = transform.translationX
                                    translationY = transform.translationY
                                }
                                .then(gpuBlurModifier)

                            val softwareBlurred = legacyBlurPreview
                            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && softwareBlurred != null && effectivePreviewBlur > 0.005f) {
                                Image(
                                    bitmap = softwareBlurred.asImageBitmap(),
                                    contentDescription = wallpaper.title,
                                    contentScale = ContentScale.FillBounds,
                                    modifier = imageModifier,
                                )
                            } else {
                                AsyncImage(
                                    model = localFile,
                                    contentDescription = wallpaper.title,
                                    contentScale = ContentScale.FillBounds,
                                    modifier = imageModifier,
                                )
                            }

                            // Non-destructive dimming scrim matching rendered bitmap alpha exactly
                            if (effectivePreviewDim > 0.005f) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Color.Black.copy(alpha = effectivePreviewDim))
                                        .testTag("fit_preview_dim_scrim"),
                                )
                            }
                        }
                        isDownloadingOriginal -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                                modifier = Modifier
                                    .padding(horizontal = 24.dp, vertical = 16.dp)
                                    .padding(bottom = if (controlsVisible) 96.dp else 0.dp),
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
                        else -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                                modifier = Modifier
                                    .padding(horizontal = 24.dp, vertical = 16.dp)
                                    .padding(bottom = if (controlsVisible) 110.dp else 0.dp)
                                    .testTag("fit_preview_error_state"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ErrorOutline,
                                    contentDescription = "Full-resolution image unavailable",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(36.dp),
                                )
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = downloadError ?: "Full-resolution image unavailable. Retry before cropping.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color.White.copy(alpha = 0.90f),
                                )
                                if (onRetryDownload != null) {
                                    Spacer(Modifier.height(14.dp))
                                    Button(
                                        onClick = onRetryDownload,
                                        shape = RoundedCornerShape(999.dp),
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("fit_preview_retry_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Refresh,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(Modifier.size(8.dp))
                                        Text("Retry Download")
                                    }
                                }
                            }
                        }
                    }
                }

                if (hasCanonicalLocalFile && overlayMode == 1) {
                    HomeLockFrameOverlay(
                        isLockScreen = false,
                        showStatusBar = !controlsVisible,
                        palette = if (showPalettePreview) extractedPalette else null,
                    )
                } else if (hasCanonicalLocalFile && overlayMode == 2) {
                    HomeLockFrameOverlay(
                        isLockScreen = true,
                        showStatusBar = !controlsVisible,
                        palette = if (showPalettePreview) extractedPalette else null,
                    )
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
                            text = if (currentSpec.isUncroppedOriginal) {
                                "Original · ${targetW}×${targetH}"
                            } else {
                                "${targetW}×${targetH} · ${"%.2f".format(zoom)}×"
                            },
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
                dimAmount = dimAmount,
                blurAmount = blurAmount,
                showReadabilityPanel = showReadabilityPanel,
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
                onToggleReadabilityPanel = { showReadabilityPanel = !showReadabilityPanel },
                onDimChange = { dimAmount = it },
                onBlurChange = { blurAmount = it },
                onReset = {
                    cropPreset = CropPreset.ORIGINAL
                    zoom = 1f
                    normPanX = 0f
                    normPanY = 0f
                    dimAmount = 0f
                    blurAmount = 0f
                    pairedLockHomeMode = false
                },
                onSelectOverlayMode = { overlayMode = it },
                onSelectTarget = {
                    pairedLockHomeMode = false
                    target = it
                },
                showPalettePreview = showPalettePreview,
                hasPalette = extractedPalette != null,
                onTogglePalettePreview = { showPalettePreview = !showPalettePreview },
                pairedLockHomeMode = pairedLockHomeMode,
                onTogglePairedLockHomeMode = {
                    val next = !pairedLockHomeMode
                    pairedLockHomeMode = next
                    if (next) {
                        target = WallpaperTarget.BOTH
                        overlayMode = 1
                    }
                },
                onConfirm = {
                    if (pairedLockHomeMode && onConfirmPairedApply != null) {
                        onConfirmPairedApply(currentSpec)
                    } else {
                        onConfirmApply(target, currentSpec)
                    }
                },
                canConfirm = hasCanonicalLocalFile,
                downloadError = downloadError,
            )
        }
    }
}
