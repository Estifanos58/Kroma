package com.example.feature.studio

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.LiveWallpaperConfig
import com.example.domain.model.LiveWallpaperMode
import com.example.domain.model.LocalMedia
import com.example.domain.model.MediaType
import com.example.platform.livewallpaper.KromaLiveWallpaperService
import com.example.ui.components.KromaAmbientBackdrop
import com.example.ui.components.KromaArtworkImage
import com.example.ui.components.KromaGlassCard
import com.example.ui.components.KromaSectionHeader
import com.example.ui.components.ParallaxDepthPreviewCard
import com.example.ui.components.ParallaxStrengthControlBlock
import com.example.ui.components.rememberParallaxSensorType
import java.io.File

private val EditableCardShape = RoundedCornerShape(20.dp)
private val EditableCardBorder = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.12f))
private val EditableScrimBrush = Brush.verticalGradient(
    listOf(Color.Transparent, Color.Black.copy(alpha = 0.84f)),
)
private val EditableBadgeShape = RoundedCornerShape(999.dp)
private val StudioCardShape22 = RoundedCornerShape(22.dp)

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
    onOpenProceduralStudio: () -> Unit = {},
    showAmbientBackdrop: Boolean = true,
    isTabActive: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val sensorType = rememberParallaxSensorType()
    val previewImage = remember(localMedia) {
        localMedia.firstOrNull { it.mediaType == MediaType.IMAGE && it.managedFilePath != null }
    }
    val editableImages = remember(localMedia) {
        localMedia.filter { it.mediaType == MediaType.IMAGE && it.managedFilePath != null }
    }
    val mediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 10),
        onResult = { uris -> if (uris.isNotEmpty()) onImportUris(uris) },
    )
    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri -> if (uri != null) onImportUris(listOf(uri)) },
    )

    KromaAmbientBackdrop(modifier = modifier, enabled = showAmbientBackdrop) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().testTag("studio_list"),
            contentPadding = PaddingValues(top = 12.dp, bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "studio_header", contentType = "header") {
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

            item(key = "studio_actions", contentType = "actions") {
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
                    val primaryColor = MaterialTheme.colorScheme.primary
                    val tertiaryColor = MaterialTheme.colorScheme.tertiary
                    val proceduralBorder = remember(primaryColor, tertiaryColor) {
                        BorderStroke(
                            0.8.dp,
                            Brush.horizontalGradient(
                                listOf(
                                    primaryColor.copy(alpha = 0.45f),
                                    tertiaryColor.copy(alpha = 0.25f),
                                ),
                            ),
                        )
                    }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(StudioCardShape22)
                            .clickable(onClick = onOpenProceduralStudio)
                            .testTag("studio_procedural_button"),
                        shape = StudioCardShape22,
                        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f),
                        border = proceduralBorder,
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Procedural Wallpaper Studio",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "Offline AGSL shaders & canvas art · Export PNG",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            item(key = "studio_parallax_controls", contentType = "parallax_card") {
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
                        isActive = isTabActive,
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

            item(key = "studio_privacy_note", contentType = "note") {
                val primaryColor = MaterialTheme.colorScheme.primary
                val privacyBorder = remember(primaryColor) {
                    BorderStroke(
                        0.75.dp,
                        Brush.horizontalGradient(
                            listOf(
                                primaryColor.copy(alpha = 0.35f),
                                Color.White.copy(alpha = 0.08f),
                            ),
                        ),
                    )
                }
                Surface(
                    shape = EditableCardShape,
                    color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.88f),
                    border = privacyBorder,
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

            if (editableImages.isNotEmpty()) {
                item(key = "studio_editable_images", contentType = "editable_shelf") {
                    KromaSectionHeader("Edit a Local Image", "Tap any photo to open the darkroom editor")
                    Spacer(modifier = Modifier.height(10.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(editableImages, key = { it.id }, contentType = { "editable_image" }) { item ->
                            val imageFile = remember(item.managedFilePath) { File(item.managedFilePath!!) }
                            Surface(
                                modifier = Modifier
                                    .width(134.dp)
                                    .height(184.dp)
                                    .clip(EditableCardShape)
                                    .clickable { onOpenEditor(item) },
                                shape = EditableCardShape,
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                border = EditableCardBorder,
                            ) {
                                Box(Modifier.fillMaxSize()) {
                                    KromaArtworkImage(
                                        model = imageFile,
                                        contentDescription = item.title,
                                        contentScale = ContentScale.Crop,
                                        crossfadeMs = 0,
                                        targetSizePx = 384,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .fillMaxWidth()
                                            .height(54.dp)
                                            .background(EditableScrimBrush),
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
                                        shape = EditableBadgeShape,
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
    val tileBorder = remember(accentColor) {
        BorderStroke(
            0.75.dp,
            Brush.verticalGradient(
                listOf(
                    accentColor.copy(alpha = 0.38f),
                    Color.White.copy(alpha = 0.08f),
                ),
            ),
        )
    }
    Surface(
        modifier = modifier
            .height(142.dp)
            .clip(StudioCardShape22)
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = StudioCardShape22,
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f),
        border = tileBorder,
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
