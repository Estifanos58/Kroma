package com.example.feature.studio

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.domain.model.EditorFilterPreset
import com.example.domain.model.EditorParams
import com.example.domain.model.LiveWallpaperConfig
import com.example.domain.model.LiveWallpaperMode
import com.example.domain.model.LocalMedia
import com.example.domain.model.MediaType
import com.example.platform.livewallpaper.KromaLiveWallpaperService
import com.example.platform.media.ImageEditorRenderer
import com.example.platform.wallpaper.WallpaperApplyManager
import com.example.ui.components.KromaAmbientBackdrop
import com.example.ui.components.KromaGlassCard
import com.example.ui.components.KromaGlassIconButton
import com.example.ui.components.KromaSectionHeader
import com.example.ui.components.ParallaxDepthPreviewCard
import com.example.ui.components.ParallaxStrengthControlBlock
import com.example.ui.components.rememberParallaxSensorType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun StudioScreen(
    localMedia: List<LocalMedia>,
    parallaxIntensity: Float,
    parallaxBatterySaver: Boolean,
    isCommunityEnabled: Boolean,
    onImportUris: (List<Uri>) -> Unit,
    onOpenEditor: (LocalMedia) -> Unit,
    onOpenCommunityUpload: () -> Unit,
    onApplyParallax: (LiveWallpaperConfig) -> Unit,
    parallaxEnabled: Boolean = false,
    onSetParallax: (Boolean, Float, Boolean) -> Unit = { _, _, _ -> },
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val sensorType = rememberParallaxSensorType()
    val previewImage = remember(localMedia) {
        localMedia.firstOrNull { it.mediaType == MediaType.IMAGE && it.managedFilePath != null }
    }
    val mediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 10),
        onResult = { uris -> if (uris.isNotEmpty()) onImportUris(uris) },
    )
    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri -> if (uri != null) onImportUris(listOf(uri)) },
    )

    KromaAmbientBackdrop(modifier = modifier) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().testTag("studio_list"),
            contentPadding = PaddingValues(top = 12.dp, bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Column(
                    modifier = Modifier
                        .statusBarsPadding()
                        .padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "Studio",
                        style = MaterialTheme.typography.displayMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "Private import, darkroom editing & live wallpapers",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // 2-column glass studio action grid
            item {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        StudioTileCard(
                            icon = Icons.Rounded.AddPhotoAlternate,
                            title = "Import Media",
                            subtitle = "Zero-permission Photo Picker",
                            accentColor = MaterialTheme.colorScheme.primary,
                            testTag = "studio_import_button",
                            onClick = {
                                mediaPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                            },
                            modifier = Modifier.weight(1f),
                        )
                        StudioTileCard(
                            icon = Icons.Rounded.VideoLibrary,
                            title = "Video Live",
                            subtitle = "Muted loop ≤60s",
                            accentColor = MaterialTheme.colorScheme.tertiary,
                            testTag = "studio_import_video_button",
                            onClick = {
                                videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        StudioTileCard(
                            icon = Icons.Rounded.Layers,
                            title = "Parallax Depth",
                            subtitle = "Gyroscope ${(parallaxIntensity * 100).toInt()}%",
                            accentColor = MaterialTheme.colorScheme.secondary,
                            testTag = "studio_parallax_button",
                            onClick = {
                                if (previewImage?.managedFilePath != null) {
                                    onSetParallax(true, parallaxIntensity, parallaxBatterySaver)
                                    onApplyParallax(
                                        LiveWallpaperConfig(
                                            mode = LiveWallpaperMode.PARALLAX_IMAGE,
                                            mediaPath = previewImage.managedFilePath,
                                            posterPath = previewImage.managedFilePath,
                                            parallaxEnabled = true,
                                            parallaxIntensity = parallaxIntensity,
                                            batterySaver = parallaxBatterySaver,
                                            title = previewImage.title,
                                        ),
                                    )
                                    runCatching {
                                        val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
                                            putExtra(
                                                WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                                                ComponentName(context, KromaLiveWallpaperService::class.java),
                                            )
                                        }
                                        context.startActivity(intent)
                                    }
                                } else {
                                    mediaPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                        StudioTileCard(
                            icon = Icons.Rounded.CloudUpload,
                            title = "Publish",
                            subtitle = if (isCommunityEnabled) "Share to community" else "Backend optional",
                            accentColor = MaterialTheme.colorScheme.secondary,
                            testTag = "studio_community_upload_button",
                            onClick = onOpenCommunityUpload,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            // Gyroscope Parallax Depth Studio Card
            item {
                KromaGlassCard(
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .testTag("studio_parallax_card"),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Layers,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Live Parallax Sensitivity",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Tilt your phone or drag preview to feel depth",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = parallaxEnabled,
                            onCheckedChange = { onSetParallax(it, parallaxIntensity, parallaxBatterySaver) },
                            modifier = Modifier.testTag("parallax_enable_switch"),
                        )
                    }

                    ParallaxDepthPreviewCard(
                        previewImageFile = previewImage?.managedFilePath?.let { File(it) },
                        intensity = parallaxIntensity,
                        enabled = parallaxEnabled,
                        batterySaver = parallaxBatterySaver,
                        sensorType = sensorType,
                    )

                    ParallaxStrengthControlBlock(
                        intensity = parallaxIntensity,
                        enabled = parallaxEnabled,
                        batterySaver = parallaxBatterySaver,
                        sensorType = sensorType,
                        onIntensityChange = { next ->
                            onSetParallax(parallaxEnabled, next, parallaxBatterySaver)
                        },
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSetParallax(parallaxEnabled, parallaxIntensity, !parallaxBatterySaver) }
                            .padding(vertical = 2.dp)
                            .testTag("parallax_battery_saver_switch"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f).padding(end = 12.dp)) {
                            Text("Battery-saving mode", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Pauses gyroscope sensor while active",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = parallaxBatterySaver,
                            onCheckedChange = { onSetParallax(parallaxEnabled, parallaxIntensity, it) },
                        )
                    }

                    Button(
                        onClick = {
                            if (previewImage?.managedFilePath != null) {
                                onSetParallax(true, parallaxIntensity, parallaxBatterySaver)
                                onApplyParallax(
                                    LiveWallpaperConfig(
                                        mode = LiveWallpaperMode.PARALLAX_IMAGE,
                                        mediaPath = previewImage.managedFilePath,
                                        posterPath = previewImage.managedFilePath,
                                        parallaxEnabled = true,
                                        parallaxIntensity = parallaxIntensity,
                                        batterySaver = parallaxBatterySaver,
                                        title = previewImage.title,
                                    ),
                                )
                                runCatching {
                                    val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
                                        putExtra(
                                            WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                                            ComponentName(context, KromaLiveWallpaperService::class.java),
                                        )
                                    }
                                    context.startActivity(intent)
                                }
                            } else {
                                mediaPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            }
                        },
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("studio_apply_parallax_button"),
                    ) {
                        Icon(Icons.Rounded.Layers, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (previewImage != null) {
                                "Apply Parallax Live Wallpaper"
                            } else {
                                "Pick Image for Parallax Wallpaper"
                            },
                        )
                    }
                }
            }

            // Local privacy badge card
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.88f),
                    border = BorderStroke(
                        0.75.dp,
                        Brush.horizontalGradient(
                            listOf(
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                                Color.White.copy(alpha = 0.08f),
                            ),
                        ),
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "Private on-device studio",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = "Originals stay untouched. Edited copies strip GPS EXIF metadata automatically and live wallpapers pause when your screen is off.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            val editableImages = localMedia.filter { it.mediaType == MediaType.IMAGE && it.managedFilePath != null }
            if (editableImages.isNotEmpty()) {
                item {
                    KromaSectionHeader("Edit a Local Image", "Tap any photo to open the darkroom editor")
                    Spacer(modifier = Modifier.height(10.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(editableImages, key = { it.id }) { item ->
                            Surface(
                                modifier = Modifier
                                    .width(134.dp)
                                    .height(184.dp)
                                    .clip(RoundedCornerShape(20.dp))
                                    .clickable { onOpenEditor(item) },
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.12f)),
                            ) {
                                Box(Modifier.fillMaxSize()) {
                                    AsyncImage(
                                        model = File(item.managedFilePath!!),
                                        contentDescription = item.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .fillMaxWidth()
                                            .height(54.dp)
                                            .background(
                                                Brush.verticalGradient(
                                                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.84f)),
                                                ),
                                            ),
                                    )
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .padding(start = 10.dp, end = 42.dp, bottom = 10.dp),
                                    )
                                    Surface(
                                        modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp),
                                        shape = RoundedCornerShape(999.dp),
                                        color = MaterialTheme.colorScheme.primary,
                                    ) {
                                        Icon(
                                            Icons.Rounded.Edit,
                                            contentDescription = "Edit",
                                            tint = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.padding(6.dp).size(14.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioTileCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accentColor: Color,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(22.dp)
    Surface(
        modifier = modifier
            .height(142.dp)
            .clip(shape)
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f),
        border = BorderStroke(
            0.75.dp,
            Brush.verticalGradient(
                listOf(
                    accentColor.copy(alpha = 0.38f),
                    Color.White.copy(alpha = 0.08f),
                ),
            ),
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(accentColor.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = accentColor, modifier = Modifier.size(22.dp))
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WallpaperEditorScreen(
    sourceFile: File,
    title: String,
    onBack: () -> Unit,
    onExport: (EditorParams) -> Unit,
) {
    BackHandler(onBack = onBack)

    var params by remember { mutableStateOf(EditorParams()) }
    val undoStack = remember { mutableStateListOf<EditorParams>() }
    val redoStack = remember { mutableStateListOf<EditorParams>() }
    var showOriginal by remember { mutableStateOf(false) }
    var activeTab by remember { mutableStateOf(0) }
    var baseBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }

    fun pushParams(next: EditorParams) {
        undoStack.add(params)
        if (undoStack.size > 20) undoStack.removeAt(0)
        redoStack.clear()
        params = next
    }

    LaunchedEffect(sourceFile) {
        baseBitmap = withContext(Dispatchers.IO) {
            WallpaperApplyManager.decodeBoundedBitmapWithExif(sourceFile, maxDimension = 1280)
        }
    }

    LaunchedEffect(baseBitmap, params, showOriginal) {
        val src = baseBitmap ?: return@LaunchedEffect
        previewBitmap = withContext(Dispatchers.Default) {
            if (showOriginal) src else ImageEditorRenderer.render(src, params, maxOutputDim = 960)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .statusBarsPadding(),
    ) {
        // Darkroom floating top toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            KromaGlassIconButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Back",
                onClick = onBack,
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                KromaGlassIconButton(
                    icon = Icons.AutoMirrored.Rounded.Undo,
                    contentDescription = "Undo",
                    tint = if (undoStack.isNotEmpty()) Color.White else Color.White.copy(alpha = 0.3f),
                    onClick = {
                        if (undoStack.isNotEmpty()) {
                            redoStack.add(params)
                            params = undoStack.removeAt(undoStack.lastIndex)
                        }
                    },
                    circleSize = 36.dp,
                )
                KromaGlassIconButton(
                    icon = Icons.AutoMirrored.Rounded.Redo,
                    contentDescription = "Redo",
                    tint = if (redoStack.isNotEmpty()) Color.White else Color.White.copy(alpha = 0.3f),
                    onClick = {
                        if (redoStack.isNotEmpty()) {
                            undoStack.add(params)
                            params = redoStack.removeAt(redoStack.lastIndex)
                        }
                    },
                    circleSize = 36.dp,
                )
                KromaGlassIconButton(
                    icon = Icons.Rounded.Compare,
                    contentDescription = "Before and after preview",
                    tint = if (showOriginal) MaterialTheme.colorScheme.primary else Color.White,
                    onClick = { showOriginal = !showOriginal },
                    circleSize = 36.dp,
                )
            }
        }

        // Live preview canvas
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            val bmp = previewBitmap
            if (bmp != null && !bmp.isRecycled) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "Editor preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(20.dp)),
                )
            }
            if (showOriginal) {
                Surface(
                    modifier = Modifier.align(Alignment.TopCenter).padding(8.dp),
                    color = Color.Black.copy(alpha = 0.72f),
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(0.6.dp, Color.White.copy(alpha = 0.2f)),
                ) {
                    Text("Original", style = MaterialTheme.typography.labelSmall, color = Color.White, modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp))
                }
            }
        }

        // Frosted controls drawer
        Surface(
            color = Color(0xFF0E0E14),
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.12f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .height(300.dp)
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Segmented pill tabs
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(0 to "Adjust", 1 to "Filters", 2 to "Overlay & Text").forEach { (idx, label) ->
                        val selected = activeTab == idx
                        FilterChip(
                            selected = selected,
                            onClick = { activeTab = idx },
                            label = { Text(label) },
                            shape = RoundedCornerShape(999.dp),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.20f),
                                selectedLabelColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    when (activeTab) {
                        0 -> {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { pushParams(params.copy(rotationDegrees = (params.rotationDegrees + 90f) % 360f)) },
                                    shape = RoundedCornerShape(999.dp),
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.RotateRight, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Rotate")
                                }
                                OutlinedButton(
                                    onClick = { pushParams(params.copy(flipHorizontal = !params.flipHorizontal)) },
                                    shape = RoundedCornerShape(999.dp),
                                ) {
                                    Icon(Icons.Rounded.Flip, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Flip")
                                }
                            }
                            EditorSlider("Crop Zoom", params.cropZoom, 1f..3f) { pushParams(params.copy(cropZoom = it)) }
                            EditorSlider("Brightness", params.brightness, -0.5f..0.5f) { pushParams(params.copy(brightness = it)) }
                            EditorSlider("Contrast", params.contrast, 0.5f..1.8f) { pushParams(params.copy(contrast = it)) }
                            EditorSlider("Saturation", params.saturation, 0f..2f) { pushParams(params.copy(saturation = it)) }
                            EditorSlider("Warmth", params.warmth, -1f..1f) { pushParams(params.copy(warmth = it)) }
                            EditorSlider("Blur", params.blurRadius, 0f..14f) { pushParams(params.copy(blurRadius = it)) }
                        }
                        1 -> {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                EditorFilterPreset.entries.forEach { preset ->
                                    FilterChip(
                                        selected = params.filterPreset == preset,
                                        onClick = { pushParams(params.copy(filterPreset = preset)) },
                                        label = { Text(preset.label) },
                                        shape = RoundedCornerShape(999.dp),
                                    )
                                }
                            }
                        }
                        2 -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Gradient vignette overlay", style = MaterialTheme.typography.bodyMedium)
                                Switch(checked = params.gradientOverlay, onCheckedChange = { pushParams(params.copy(gradientOverlay = it)) })
                            }
                            Text("Tint overlay", style = MaterialTheme.typography.labelMedium)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(null to "None", 0xFF7DF9C6 to "Mint", 0xFFB39DFF to "Violet", 0xFF000000 to "Obsidian").forEach { (hex, label) ->
                                    FilterChip(
                                        selected = params.overlayColorHex == hex,
                                        onClick = { pushParams(params.copy(overlayColorHex = hex, overlayAlpha = if (hex == null) 0f else 0.25f)) },
                                        label = { Text(label) },
                                        shape = RoundedCornerShape(999.dp),
                                    )
                                }
                            }
                            OutlinedTextField(
                                value = params.overlayText,
                                onValueChange = { params = params.copy(overlayText = it) },
                                label = { Text("Overlay text") },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            EditorSlider("Text size", params.textSizeSp, 16f..56f) { params = params.copy(textSizeSp = it) }
                        }
                    }
                }

                Button(
                    onClick = { onExport(params) },
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    modifier = Modifier.fillMaxWidth().height(50.dp).testTag("editor_export_button"),
                ) {
                    Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Save Copy (JPEG · EXIF GPS stripped)")
                }
            }
        }
    }
}

@Composable
private fun EditorSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.8f), modifier = Modifier.width(78.dp))
        Slider(value = value, onValueChange = onChange, valueRange = range, modifier = Modifier.weight(1f))
    }
}
