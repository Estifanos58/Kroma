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
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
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
import com.example.ui.components.KromaSectionHeader
import com.example.ui.components.ParallaxDepthPreviewCard
import com.example.ui.components.ParallaxStrengthControlBlock
import com.example.ui.components.rememberParallaxSensorType
import java.io.File

private val StudioTileShape = RoundedCornerShape(16.dp)
private val EditableCardShape = RoundedCornerShape(14.dp)
private val EditableScrimBrush = Brush.verticalGradient(
    listOf(Color.Transparent, Color.Black.copy(alpha = 0.80f)),
)
private val EditableBadgeShape = RoundedCornerShape(999.dp)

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
            contentPadding = PaddingValues(top = 8.dp, bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "studio_header", contentType = "header") {
                Text(
                    text = "Studio",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }

            // Compact borderless 2x2 action grid + sleek Procedural Studio row (exact same colors)
            item(key = "studio_actions", contentType = "actions") {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StudioCompactTile(
                            icon = Icons.Rounded.AddPhotoAlternate,
                            title = "Import",
                            subtitle = "Photos & video",
                            accentColor = MaterialTheme.colorScheme.primary,
                            testTag = "studio_import_button",
                            onClick = {
                                mediaPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                            },
                            modifier = Modifier.weight(1f),
                        )
                        StudioCompactTile(
                            icon = Icons.Rounded.VideoLibrary,
                            title = "Video Live",
                            subtitle = "Muted loop",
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
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StudioCompactTile(
                            icon = Icons.Rounded.Layers,
                            title = "Parallax",
                            subtitle = "${(parallaxIntensity * 100).toInt()}% depth",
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
                        StudioCompactTile(
                            icon = Icons.Rounded.CloudUpload,
                            title = "Publish",
                            subtitle = if (isCommunityEnabled) "Community" else "Optional",
                            accentColor = MaterialTheme.colorScheme.secondary,
                            testTag = "studio_community_upload_button",
                            onClick = onOpenCommunityUpload,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(StudioTileShape)
                            .clickable(onClick = onOpenProceduralStudio)
                            .testTag("studio_procedural_button"),
                        shape = StudioTileShape,
                        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.72f),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Procedural Studio",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "Offline shaders & canvas art",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            // Quiet minimalist Parallax Sensitivity card (preserves all colors & testTags)
            item(key = "studio_parallax_controls", contentType = "parallax_card") {
                Surface(
                    shape = StudioTileShape,
                    color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.68f),
                    border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.08f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .testTag("studio_parallax_card"),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Layers,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Parallax Depth",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "Tilt phone or drag preview",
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
                                Text("Battery-saving mode", style = MaterialTheme.typography.bodySmall)
                                Text(
                                    "Pauses gyroscope sensor",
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
                            Icon(Icons.Rounded.Layers, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (previewImage != null) {
                                    "Apply Parallax"
                                } else {
                                    "Pick Image for Parallax"
                                },
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }
            }

            // Quiet single-line privacy caption (no heavy card box)
            item(key = "studio_privacy_note", contentType = "note") {
                Text(
                    text = "Originals stay untouched · GPS EXIF stripped automatically.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }

            if (editableImages.isNotEmpty()) {
                item(key = "studio_editable_images", contentType = "editable_shelf") {
                    KromaSectionHeader("Local Images", "Tap to edit")
                    Spacer(modifier = Modifier.height(6.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(editableImages, key = { it.id }, contentType = { "editable_image" }) { item ->
                            val imageFile = remember(item.managedFilePath) { File(item.managedFilePath!!) }
                            Surface(
                                modifier = Modifier
                                    .width(116.dp)
                                    .height(156.dp)
                                    .clip(EditableCardShape)
                                    .clickable { onOpenEditor(item) },
                                shape = EditableCardShape,
                                color = MaterialTheme.colorScheme.surfaceContainer,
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
                                            .height(44.dp)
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
                                            .padding(start = 8.dp, end = 34.dp, bottom = 8.dp),
                                    )
                                    Surface(
                                        modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp),
                                        shape = EditableBadgeShape,
                                        color = MaterialTheme.colorScheme.primary,
                                    ) {
                                        Icon(
                                            Icons.Rounded.Edit,
                                            contentDescription = "Edit",
                                            tint = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.padding(5.dp).size(12.dp),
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
private fun StudioCompactTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accentColor: Color,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .height(68.dp)
            .clip(StudioTileShape)
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = StudioTileShape,
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.72f),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(accentColor.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = accentColor, modifier = Modifier.size(18.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
