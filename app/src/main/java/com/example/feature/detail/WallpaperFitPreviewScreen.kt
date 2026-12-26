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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LayersClear
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperTarget
import com.example.domain.policy.CropPreset
import com.example.domain.policy.FitMode
import com.example.domain.policy.OriginalBorderMode
import com.example.domain.policy.WallpaperCropMath
import com.example.domain.policy.WallpaperCropSpec
import com.example.platform.media.DominantColorExtractor
import com.example.platform.media.WallpaperPalette
import com.example.platform.wallpaper.WallpaperApplyManager
import com.example.ui.components.HomeLockFrameOverlay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/**
 * Full-screen exact WYSIWYG phone-aspect-ratio preview & framing screen.
 *
 * Guarantees single-source-of-truth parity:
 * - Always previews and frames inside a phone-shaped viewport using the exact same layout math
 *   ([WallpaperCropMath.computeFitPlacement] for Fit, [WallpaperCropMath.computePreviewTransform]
 *   and [WallpaperCropMath.computeSourceCropRect] for Fill/Adjust) as [WallpaperApplyManager].
 * - Zoom & pan apply strictly in [graphicsLayer] so gestures never trigger per-frame relayout.
 * - While a remote wallpaper is downloading, shows its thumbnail inside the phone frame with a
 *   loading pill; Confirm remains disabled until the canonical full-resolution file is ready.
 * - All framing state uses [rememberSaveable] so screen rotation preserves user choices.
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
    initialBorderMode: OriginalBorderMode = OriginalBorderMode.BLUR,
    initialBorderColorHex: Long = WallpaperCropMath.DEFAULT_BORDER_COLOR_HEX,
    onBorderChanged: ((OriginalBorderMode, Long) -> Unit)? = null,
) {
    BackHandler(enabled = !isApplying, onBack = onBack)
    val context = LocalContext.current

    var targetName by rememberSaveable(wallpaper.id) { mutableStateOf(WallpaperTarget.BOTH.name) }
    var showOverlay by rememberSaveable(wallpaper.id) { mutableStateOf(true) }
    var fitModeName by rememberSaveable(wallpaper.id) { mutableStateOf(FitMode.FIT.name) }
    var cropPresetName by rememberSaveable(wallpaper.id) { mutableStateOf(CropPreset.ORIGINAL.name) }
    var borderModeName by rememberSaveable(wallpaper.id) { mutableStateOf(initialBorderMode.name) }
    var borderColorHex by rememberSaveable(wallpaper.id) { mutableLongStateOf(initialBorderColorHex or 0xFF000000L) }
    var controlsVisible by rememberSaveable(wallpaper.id) { mutableStateOf(true) }

    var zoom by rememberSaveable(wallpaper.id) { mutableFloatStateOf(1f) }
    var normPanX by rememberSaveable(wallpaper.id) { mutableFloatStateOf(0f) }
    var normPanY by rememberSaveable(wallpaper.id) { mutableFloatStateOf(0f) }
    var dimAmount by rememberSaveable(wallpaper.id) { mutableFloatStateOf(0f) }
    var blurAmount by rememberSaveable(wallpaper.id) { mutableFloatStateOf(0f) }
    var showReadabilityPanel by rememberSaveable(wallpaper.id) { mutableStateOf(false) }
    var showPalettePreview by rememberSaveable(wallpaper.id) { mutableStateOf(false) }
    var pairedLockHomeMode by rememberSaveable(wallpaper.id) { mutableStateOf(false) }

    val target = runCatching { WallpaperTarget.valueOf(targetName) }.getOrDefault(WallpaperTarget.BOTH)
    val fitMode = runCatching { FitMode.valueOf(fitModeName) }.getOrDefault(FitMode.FIT)
    val cropPreset = runCatching { CropPreset.valueOf(cropPresetName) }.getOrDefault(CropPreset.ORIGINAL)
    val borderMode = runCatching { OriginalBorderMode.valueOf(borderModeName) }.getOrDefault(initialBorderMode)

    val localFile = remember(wallpaper.localFilePath) {
        wallpaper.localFilePath?.takeIf { File(it).exists() }?.let { File(it) }
    }
    val hasCanonicalLocalFile = localFile != null && localFile.exists()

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

    val isLockOverlayPreview = target == WallpaperTarget.LOCK && !pairedLockHomeMode
    val effectivePreviewDim = if (pairedLockHomeMode && !isLockOverlayPreview) 0.34f else dimAmount
    val effectivePreviewBlur = if (pairedLockHomeMode && !isLockOverlayPreview) 0.38f else blurAmount

    // API 24-30 software blur bitmap for readability preview or Fit blur border
    val needsLegacyBlurBitmap = Build.VERSION.SDK_INT < Build.VERSION_CODES.S &&
        (effectivePreviewBlur > 0.005f || (fitMode == FitMode.FIT && borderMode == OriginalBorderMode.BLUR))
    var legacyBlurPreview by remember(localFile?.absolutePath) { mutableStateOf<Bitmap?>(null) }
    var legacyBorderBlurBitmap by remember(localFile?.absolutePath) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(localFile?.absolutePath, effectivePreviewBlur, needsLegacyBlurBitmap, borderMode) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) return@LaunchedEffect
        val file = localFile
        if (file == null) {
            legacyBlurPreview = null
            legacyBorderBlurBitmap = null
            return@LaunchedEffect
        }
        if (effectivePreviewBlur > 0.005f) {
            legacyBlurPreview = withContext(Dispatchers.IO) {
                val base = WallpaperApplyManager.decodeBoundedBitmapWithExif(file, maxDimension = 720)
                    ?: return@withContext null
                val blurred = WallpaperApplyManager.applySoftBlur(base, effectivePreviewBlur)
                if (blurred !== base) base.recycle()
                blurred
            }
        } else {
            legacyBlurPreview = null
        }
        if (fitMode == FitMode.FIT && borderMode == OriginalBorderMode.BLUR && legacyBorderBlurBitmap == null) {
            legacyBorderBlurBitmap = withContext(Dispatchers.IO) {
                val base = WallpaperApplyManager.decodeBoundedBitmapWithExif(file, maxDimension = 256)
                    ?: return@withContext null
                val blurred = WallpaperApplyManager.applySoftBlur(base, blurAmount = 0.85f)
                if (blurred !== base) base.recycle()
                blurred
            }
        }
    }

    val safeScreenW = screenWidthPx.coerceAtLeast(1)
    val safeScreenH = screenHeightPx.coerceAtLeast(1)
    val effectivePreset = when (fitMode) {
        FitMode.FIT -> CropPreset.ORIGINAL
        FitMode.FILL -> CropPreset.EXACT_PHONE
        FitMode.ADJUST -> if (cropPreset == CropPreset.ORIGINAL) CropPreset.EXACT_PHONE else cropPreset
    }
    val (targetW, targetH) = remember(safeScreenW, safeScreenH, effectivePreset) {
        effectivePreset.targetDimensions(
            screenWidthPx = safeScreenW,
            screenHeightPx = safeScreenH,
            sourceWidthPx = srcWidth.toInt(),
            sourceHeightPx = srcHeight.toInt(),
        )
    }
    val viewportAspectRatio = targetW.toFloat() / targetH.toFloat()
    val isFitOriginalMode = fitMode == FitMode.FIT

    val currentSpec = WallpaperCropSpec(
        zoom = if (isFitOriginalMode) 1f else zoom,
        normPanX = if (isFitOriginalMode) 0f else normPanX,
        normPanY = if (isFitOriginalMode) 0f else normPanY,
        targetWidthPx = targetW,
        targetHeightPx = targetH,
        dimAmount = dimAmount,
        blurAmount = blurAmount,
        preserveOriginal = isFitOriginalMode,
        borderMode = borderMode,
        borderColorHex = borderColorHex,
    )
    val upscaleWarning = remember(srcWidth, srcHeight, currentSpec) {
        srcWidth > 0f && srcHeight > 0f &&
            WallpaperCropMath.isUpscaledWarning(srcWidth.toInt(), srcHeight.toInt(), currentSpec)
    }

    val suggestedDominantHex = remember(extractedPalette) {
        extractedPalette?.seedArgb?.toLong()?.or(0xFF000000L)
    }

    val thumbnailFallbackUri = remember(wallpaper.thumbnailUri, wallpaper.previewUri) {
        wallpaper.thumbnailUri.ifBlank { wallpaper.previewUri }.takeIf { it.isNotBlank() }
    }

    val stageAccentColor = remember(suggestedDominantHex) {
        suggestedDominantHex?.let { Color(it) } ?: Color(0xFF4F6BFF)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        stageAccentColor.copy(alpha = if (controlsVisible) 0.16f else 0f),
                        Color(0xFF0A0C12),
                        Color(0xFF040507),
                    ),
                ),
            ),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar occupies its own strip when controls are visible so the phone never clips behind it
            AnimatedVisibility(
                visible = controlsVisible,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("fit_preview_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = Color.White.copy(alpha = 0.88f),
                            modifier = Modifier.size(22.dp),
                        )
                    }

                    Text(
                        text = when (fitMode) {
                            FitMode.FIT -> "Fit · ${borderMode.label} · ${targetW}×${targetH}"
                            FitMode.FILL -> "Fill · ${targetW}×${targetH}"
                            FitMode.ADJUST -> "${targetW}×${targetH} · ${"%.2f".format(zoom)}×"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.62f),
                    )

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { showOverlay = !showOverlay },
                            modifier = Modifier.testTag("fit_overlay_toggle"),
                        ) {
                            Icon(
                                imageVector = if (showOverlay) Icons.Rounded.Layers else Icons.Rounded.LayersClear,
                                contentDescription = if (showOverlay) "Hide screen overlay" else "Show screen overlay",
                                tint = if (showOverlay) Color.White.copy(alpha = 0.88f) else Color.White.copy(alpha = 0.48f),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        IconButton(
                            onClick = { controlsVisible = !controlsVisible },
                            modifier = Modifier.testTag("fit_controls_visibility_toggle"),
                        ) {
                            Icon(
                                imageVector = if (controlsVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = "Toggle controls",
                                tint = Color.White.copy(alpha = 0.80f),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }

            // Full phone showcase stage (expands edge-to-edge when controls are hidden)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .then(
                        if (controlsVisible) {
                            Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        } else {
                            Modifier
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                RealisticPhoneFrame(
                    viewportAspectRatio = viewportAspectRatio,
                    showChrome = controlsVisible,
                    accentGlowColor = stageAccentColor,
                    displayTestTag = "fit_preview_viewport",
                ) {
                    BoxWithConstraints(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        val density = LocalDensity.current
                        val viewportWPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
                        val viewportHPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)

                val effectiveSrcW = if (srcWidth > 0f) srcWidth else viewportWPx
                val effectiveSrcH = if (srcHeight > 0f) srcHeight else viewportHPx

                // Exact-size Coil request matching the viewport pixel dimensions
                val decodeW = viewportWPx.roundToInt().coerceIn(64, safeScreenW)
                val decodeH = viewportHPx.roundToInt().coerceIn(64, safeScreenH)
                val fullImageRequest = remember(localFile?.absolutePath, decodeW, decodeH) {
                    localFile?.let { file ->
                        ImageRequest.Builder(context)
                            .data(file)
                            .size(decodeW, decodeH)
                            .precision(Precision.INEXACT)
                            .crossfade(false)
                            .build()
                    }
                }
                val thumbRequest = remember(thumbnailFallbackUri, decodeW, decodeH) {
                    thumbnailFallbackUri?.let { uri ->
                        ImageRequest.Builder(context)
                            .data(uri)
                            .size(decodeW.coerceAtMost(720), decodeH.coerceAtMost(1280))
                            .precision(Precision.INEXACT)
                            .crossfade(true)
                            .build()
                    }
                }

                // Shared layout math matching WallpaperImageProcessor exactly
                val fitPlacement = remember(effectiveSrcW, effectiveSrcH, viewportWPx, viewportHPx) {
                    WallpaperCropMath.computeFitPlacement(
                        srcWidth = effectiveSrcW,
                        srcHeight = effectiveSrcH,
                        canvasWidth = viewportWPx,
                        canvasHeight = viewportHPx,
                    )
                }
                val coverTransform = remember(effectiveSrcW, effectiveSrcH, viewportWPx, viewportHPx, zoom, normPanX, normPanY) {
                    WallpaperCropMath.computePreviewTransform(
                        srcWidth = effectiveSrcW,
                        srcHeight = effectiveSrcH,
                        viewportWidth = viewportWPx,
                        viewportHeight = viewportHPx,
                        zoom = zoom,
                        normPanX = normPanX,
                        normPanY = normPanY,
                        fitInside = false,
                    )
                }

                // Base layout size stays FIXED across zoom/pan gestures; graphicsLayer handles scale & translate
                val baseCoverW = effectiveSrcW * coverTransform.baseScale
                val baseCoverH = effectiveSrcH * coverTransform.baseScale
                val baseCoverWDp = with(density) { baseCoverW.toDp() }
                val baseCoverHDp = with(density) { baseCoverH.toDp() }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(hasCanonicalLocalFile, isFitOriginalMode) {
                            detectTapGestures(
                                onTap = { controlsVisible = !controlsVisible },
                                onDoubleTap = {
                                    if (!hasCanonicalLocalFile) return@detectTapGestures
                                    if (isFitOriginalMode) {
                                        fitModeName = FitMode.FILL.name
                                        cropPresetName = CropPreset.EXACT_PHONE.name
                                        zoom = 1f
                                        normPanX = 0f
                                        normPanY = 0f
                                    } else if (zoom > 1.15f) {
                                        zoom = 1f
                                        normPanX = 0f
                                        normPanY = 0f
                                    } else {
                                        fitModeName = FitMode.ADJUST.name
                                        zoom = 2f
                                    }
                                },
                            )
                        }
                        .pointerInput(hasCanonicalLocalFile, effectiveSrcW, effectiveSrcH, viewportWPx, viewportHPx, fitModeName) {
                            if (!hasCanonicalLocalFile) return@pointerInput
                            detectTransformGestures { _, pan, gestureZoom, _ ->
                                val gestureChangesFraming = kotlin.math.abs(gestureZoom - 1f) > 0.01f ||
                                    kotlin.math.abs(pan.x) > 0.5f ||
                                    kotlin.math.abs(pan.y) > 0.5f
                                if (!gestureChangesFraming) return@detectTransformGestures

                                if (fitModeName == FitMode.FIT.name) {
                                    // Promote to Adjust on explicit pinch/pan so user gestures always feel responsive
                                    fitModeName = FitMode.ADJUST.name
                                    cropPresetName = CropPreset.EXACT_PHONE.name
                                } else if (fitModeName == FitMode.FILL.name && gestureZoom > 1.01f) {
                                    fitModeName = FitMode.ADJUST.name
                                }

                                val nextZoom = (zoom * gestureZoom).coerceIn(1f, 4f)
                                val nextTransform = WallpaperCropMath.computePreviewTransform(
                                    srcWidth = effectiveSrcW,
                                    srcHeight = effectiveSrcH,
                                    viewportWidth = viewportWPx,
                                    viewportHeight = viewportHPx,
                                    zoom = nextZoom,
                                    normPanX = normPanX,
                                    normPanY = normPanY,
                                    fitInside = false,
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

                            if (isFitOriginalMode) {
                                // Border layer matching WallpaperImageProcessor.renderOriginalOnCanvas identically
                                when (borderMode) {
                                    OriginalBorderMode.BLACK -> {
                                        Box(modifier = Modifier.fillMaxSize().background(Color.Black))
                                    }
                                    OriginalBorderMode.COLOR -> {
                                        Box(modifier = Modifier.fillMaxSize().background(Color(borderColorHex or 0xFF000000L)))
                                    }
                                    OriginalBorderMode.BLUR -> {
                                        val borderBlurBmp = legacyBorderBlurBitmap
                                        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && borderBlurBmp != null) {
                                            Image(
                                                bitmap = borderBlurBmp.asImageBitmap(),
                                                contentDescription = null,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        } else {
                                            AsyncImage(
                                                model = fullImageRequest,
                                                contentDescription = null,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .then(
                                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                                            Modifier.blur(26.dp, edgeTreatment = BlurredEdgeTreatment.Rectangle)
                                                        } else {
                                                            Modifier
                                                        },
                                                    ),
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(Color.Black.copy(alpha = WallpaperCropMath.ORIGINAL_BLUR_SCRIM_ALPHA)),
                                        )
                                    }
                                }

                                // Complete uncropped image centered using shared FitPlacement dimensions
                                val fitWDp = with(density) { fitPlacement.width.toDp() }
                                val fitHDp = with(density) { fitPlacement.height.toDp() }
                                val softwareBlurred = legacyBlurPreview
                                val fitImageModifier = Modifier
                                    .requiredSize(width = fitWDp, height = fitHDp)
                                    .then(gpuBlurModifier)
                                    .testTag("fit_preview_fit_image")

                                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && softwareBlurred != null && effectivePreviewBlur > 0.005f) {
                                    Image(
                                        bitmap = softwareBlurred.asImageBitmap(),
                                        contentDescription = wallpaper.title,
                                        contentScale = ContentScale.FillBounds,
                                        modifier = fitImageModifier,
                                    )
                                } else {
                                    AsyncImage(
                                        model = fullImageRequest,
                                        contentDescription = wallpaper.title,
                                        contentScale = ContentScale.FillBounds,
                                        modifier = fitImageModifier,
                                    )
                                }
                            } else {
                                // Fill / Adjust: fixed base layout size; smooth GPU zoom + pan in graphicsLayer
                                val imageModifier = Modifier
                                    .requiredSize(width = baseCoverWDp, height = baseCoverHDp)
                                    .graphicsLayer {
                                        scaleX = zoom
                                        scaleY = zoom
                                        translationX = coverTransform.translationX
                                        translationY = coverTransform.translationY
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
                                        model = fullImageRequest,
                                        contentDescription = wallpaper.title,
                                        contentScale = ContentScale.FillBounds,
                                        modifier = imageModifier,
                                    )
                                }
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
                            // Show thumbnail immediately inside the phone frame while full-res downloads
                            if (thumbRequest != null) {
                                AsyncImage(
                                    model = thumbRequest,
                                    contentDescription = wallpaper.title,
                                    contentScale = if (isFitOriginalMode) ContentScale.Fit else ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .testTag("fit_preview_loading_thumbnail"),
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Color.Black.copy(alpha = 0.42f)),
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = Color.Black.copy(alpha = 0.72f),
                                border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.2f)),
                                modifier = Modifier.padding(horizontal = 24.dp),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    CircularProgressIndicator(
                                        color = MaterialTheme.colorScheme.primary,
                                        strokeWidth = 2.5.dp,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Text(
                                        text = "Fetching full-resolution image…",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Color.White.copy(alpha = 0.92f),
                                    )
                                }
                            }
                        }
                        else -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                                modifier = Modifier
                                    .padding(horizontal = 16.dp, vertical = 12.dp)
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
                                    text = downloadError ?: "Full-resolution image unavailable. Retry before framing.",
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

                        if (hasCanonicalLocalFile && showOverlay) {
                            HomeLockFrameOverlay(
                                isLockScreen = isLockOverlayPreview,
                                showStatusBar = true,
                                palette = if (showPalettePreview) extractedPalette else null,
                                compactFrame = controlsVisible,
                            )
                        }
                    }
                }
            }

            // Bottom control dock sits cleanly below the phone stage so nothing overlaps the mockup
            AnimatedVisibility(
                visible = controlsVisible,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                FitPreviewBottomDock(
                    fitMode = fitMode,
                    cropPreset = effectivePreset,
                    borderMode = borderMode,
                    borderColorHex = borderColorHex,
                    suggestedDominantHex = suggestedDominantHex,
                    zoom = zoom,
                    dimAmount = dimAmount,
                    blurAmount = blurAmount,
                    showReadabilityPanel = showReadabilityPanel,
                    target = target,
                    isResolvingCanonicalFile = isDownloadingOriginal,
                    isUpscaledWarning = upscaleWarning,
                    isApplying = isApplying,
                    statusMessage = statusMessage,
                    onSelectFitMode = { next ->
                        fitModeName = next.name
                        when (next) {
                            FitMode.FIT -> {
                                cropPresetName = CropPreset.ORIGINAL.name
                                zoom = 1f
                                normPanX = 0f
                                normPanY = 0f
                            }
                            FitMode.FILL -> {
                                cropPresetName = CropPreset.EXACT_PHONE.name
                                zoom = 1f
                                normPanX = 0f
                                normPanY = 0f
                            }
                            FitMode.ADJUST -> {
                                if (cropPreset == CropPreset.ORIGINAL) {
                                    cropPresetName = CropPreset.EXACT_PHONE.name
                                }
                            }
                        }
                    },
                    onSelectBorderMode = { next ->
                        borderModeName = next.name
                        onBorderChanged?.invoke(next, borderColorHex)
                    },
                    onSelectBorderColor = { hex ->
                        val opaque = hex or 0xFF000000L
                        borderColorHex = opaque
                        onBorderChanged?.invoke(borderMode, opaque)
                    },
                    onSelectPreset = { next ->
                        cropPresetName = next.name
                        fitModeName = when (next) {
                            CropPreset.ORIGINAL -> FitMode.FIT.name
                            CropPreset.EXACT_PHONE -> FitMode.FILL.name
                            else -> FitMode.ADJUST.name
                        }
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
                        fitModeName = FitMode.FIT.name
                        cropPresetName = CropPreset.ORIGINAL.name
                        zoom = 1f
                        normPanX = 0f
                        normPanY = 0f
                        dimAmount = 0f
                        blurAmount = 0f
                        pairedLockHomeMode = false
                    },
                    onSelectTarget = { next ->
                        pairedLockHomeMode = false
                        targetName = next.name
                        // Selecting Home, Lock, or Both immediately shows that screen's live preview
                        showOverlay = true
                    },
                    showPalettePreview = showPalettePreview,
                    hasPalette = extractedPalette != null,
                    onTogglePalettePreview = { showPalettePreview = !showPalettePreview },
                    pairedLockHomeMode = pairedLockHomeMode,
                    onTogglePairedLockHomeMode = {
                        val next = !pairedLockHomeMode
                        pairedLockHomeMode = next
                        if (next) {
                            targetName = WallpaperTarget.BOTH.name
                            showOverlay = true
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
    }
}
