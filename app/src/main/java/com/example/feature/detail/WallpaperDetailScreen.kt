package com.example.feature.detail

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.rounded.CollectionsBookmark
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.domain.model.LiveWallpaperConfig
import com.example.domain.model.LiveWallpaperMode
import com.example.domain.model.MediaType
import com.example.domain.model.UserCollection
import com.example.domain.model.Wallpaper
import com.example.domain.policy.RotationLogic
import com.example.platform.livewallpaper.KromaLiveWallpaperService
import com.example.platform.media.MediaInspectorAndImporter
import com.example.ui.components.KromaGlassCard
import com.example.ui.components.KromaGlassIconButton
import com.example.ui.components.SourcePill
import com.example.ui.components.WallpaperGridCard
import java.io.File

@Composable
fun WallpaperDetailScreen(
    wallpaper: Wallpaper,
    isFavorite: Boolean,
    downloadProgress: Int?,
    similarItems: List<Wallpaper>,
    collections: List<UserCollection>,
    statusMessage: String?,
    onBack: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDownload: () -> Unit,
    onSaveToGallery: () -> Unit,
    onShare: () -> Unit,
    onEdit: () -> Unit,
    onOpenFitPreview: () -> Unit,
    onPrepareLiveWallpaper: (LiveWallpaperConfig) -> Unit,
    onAddToCollection: (String) -> Unit,
    onReport: (String, String) -> Unit,
    onSelectSimilar: (Wallpaper) -> Unit,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current

    var showCollectionDialog by remember { mutableStateOf(false) }
    var showReportDialog by remember { mutableStateOf(false) }

    val maxDurationSec = (wallpaper.durationMs / 1000f).coerceIn(5f, 60f)
    var trimRange by remember { mutableStateOf(0f..maxDurationSec) }

    val localFile = remember(wallpaper.localFilePath) {
        wallpaper.localFilePath?.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.exists() }
    }
    val posterFile = remember(wallpaper.id, wallpaper.mediaType) {
        if (wallpaper.mediaType == MediaType.VIDEO) {
            MediaInspectorAndImporter.posterFileFor(context, wallpaper.id).takeIf { it.exists() }
        } else {
            null
        }
    }
    val model: Any = localFile ?: wallpaper.previewUri

    val scrollState = rememberScrollState()
    androidx.compose.runtime.LaunchedEffect(wallpaper.id) {
        scrollState.scrollTo(0)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(scrollState),
    ) {
        androidx.compose.foundation.layout.BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(460.dp)
                .background(Color.Black),
        ) {
            val density = androidx.compose.ui.platform.LocalDensity.current
            val heroW = with(density) { maxWidth.roundToPx() }.coerceAtLeast(1)
            val heroH = with(density) { maxHeight.roundToPx() }.coerceAtLeast(1)
            val heroRequest = remember(model, heroW, heroH) {
                coil.request.ImageRequest.Builder(context)
                    .data(model)
                    .size(heroW, heroH)
                    .precision(coil.size.Precision.INEXACT)
                    .crossfade(true)
                    .build()
            }
            if (wallpaper.mediaType == MediaType.VIDEO && (localFile != null || wallpaper.downloadUri != null)) {
                MutedVideoPreview(
                    uri = localFile?.let { Uri.fromFile(it) } ?: Uri.parse(wallpaper.downloadUri ?: wallpaper.previewUri),
                    fallbackPoster = posterFile ?: wallpaper.thumbnailUri.takeIf { it.isNotBlank() },
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                AsyncImage(
                    model = heroRequest,
                    contentDescription = wallpaper.title,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("detail_hero_image"),
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(175.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, MaterialTheme.colorScheme.background),
                        ),
                    ),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                KromaGlassIconButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    onClick = onBack,
                    modifier = Modifier.testTag("detail_back_button"),
                )
                Row {
                    KromaGlassIconButton(
                        icon = if (isFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = if (isFavorite) "Remove from favorites" else "Add to favorites",
                        tint = if (isFavorite) MaterialTheme.colorScheme.primary else Color.White,
                        onClick = onToggleFavorite,
                        modifier = Modifier.testTag("detail_favorite_button"),
                    )
                    KromaGlassIconButton(
                        icon = Icons.Rounded.Share,
                        contentDescription = "Share wallpaper",
                        onClick = onShare,
                        modifier = Modifier.testTag("detail_share_button"),
                    )
                    KromaGlassIconButton(
                        icon = Icons.Rounded.Flag,
                        contentDescription = "Report item",
                        onClick = { showReportDialog = true },
                        modifier = Modifier.testTag("detail_report_button"),
                    )
                }
            }

            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(horizontal = 18.dp, vertical = 42.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SourcePill(wallpaper.providerId.replaceFirstChar { it.uppercase() }, accent = true)
                SourcePill(if (wallpaper.mediaType == MediaType.VIDEO) "Video Live" else "Still Image")
                if (localFile != null) SourcePill("Offline Ready")
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .offset(y = (-24).dp)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = wallpaper.title,
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = "By ${wallpaper.creator}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (statusMessage != null) {
                Surface(
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            if (downloadProgress != null) {
                Column {
                    Text("Downloading… $downloadProgress%", style = MaterialTheme.typography.labelMedium)
                    Spacer(modifier = Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { downloadProgress / 100f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            if (wallpaper.mediaType == MediaType.VIDEO) {
                KromaGlassCard {
                    Text(
                        text = "Trim playback window (muted by default, ≤60s)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    RangeSlider(
                        value = trimRange,
                        onValueChange = { trimRange = it },
                        valueRange = 0f..maxDurationSec,
                    )
                    Button(
                        onClick = {
                            if (localFile == null) {
                                onDownload()
                            } else {
                                val cfg = LiveWallpaperConfig(
                                    mode = LiveWallpaperMode.VIDEO,
                                    mediaPath = localFile.absolutePath,
                                    posterPath = posterFile?.absolutePath.orEmpty(),
                                    trimStartMs = (trimRange.start * 1000L).toLong(),
                                    trimEndMs = (trimRange.endInclusive * 1000L).toLong(),
                                    muted = true,
                                    title = wallpaper.title,
                                )
                                onPrepareLiveWallpaper(cfg)
                                runCatching {
                                    val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
                                        putExtra(
                                            WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                                            ComponentName(context, KromaLiveWallpaperService::class.java),
                                        )
                                    }
                                    context.startActivity(intent)
                                }
                            }
                        },
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.fillMaxWidth().height(52.dp).testTag("detail_apply_live_button"),
                    ) {
                        Icon(Icons.Rounded.Wallpaper, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (localFile == null) "Download to Set Live Wallpaper" else "Preview & Set Live Wallpaper")
                    }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = onOpenFitPreview,
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        modifier = Modifier
                            .weight(1.35f)
                            .height(54.dp)
                            .testTag("detail_apply_button"),
                    ) {
                        Icon(Icons.Rounded.CropFree, contentDescription = null, modifier = Modifier.size(19.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Preview & Set", style = MaterialTheme.typography.titleSmall)
                    }
                    if (wallpaper.license.isEditableAllowed) {
                        OutlinedButton(
                            onClick = onEdit,
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .weight(0.85f)
                                .height(54.dp)
                                .testTag("detail_edit_button"),
                        ) {
                            Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Edit")
                        }
                    }
                }
                Text(
                    text = "Uses the original EXIF-normalized local file for both framing preview and applied wallpaper.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SpecTile("Resolution", wallpaper.resolutionLabel, Modifier.weight(1f))
                SpecTile("Size", wallpaper.fileSizeLabel, Modifier.weight(0.8f))
                SpecTile("License", wallpaper.license.licenseName.take(14), Modifier.weight(0.95f))
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                if (wallpaper.license.isDownloadAllowed) {
                    OutlinedButton(
                        onClick = onDownload,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f).height(48.dp),
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (localFile != null) "Saved" else "Save", maxLines = 1)
                    }
                }
                OutlinedButton(
                    onClick = onSaveToGallery,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f).height(48.dp),
                ) {
                    Icon(Icons.Rounded.SaveAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Gallery", maxLines = 1)
                }
                OutlinedButton(
                    onClick = { showCollectionDialog = true },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f).height(48.dp),
                ) {
                    Icon(Icons.Rounded.CollectionsBookmark, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Album", maxLines = 1)
                }
            }

            KromaGlassCard {
                Text("License & Provenance", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                Text(wallpaper.license.licenseName, style = MaterialTheme.typography.bodyMedium)
                Text(wallpaper.license.attributionText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(wallpaper.license.rightsStatement, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (wallpaper.license.isShareAlike) {
                    Text(
                        "ShareAlike: publicly shared derivatives must retain this license.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
                if (wallpaper.sourcePageUri.isNotBlank()) {
                    TextButton(
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(wallpaper.sourcePageUri)))
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 0.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Open original source page")
                    }
                }
            }

            if (wallpaper.description.isNotBlank()) {
                Text(
                    wallpaper.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (similarItems.isNotEmpty()) {
                val similarAmoledIds = remember(similarItems) {
                    similarItems.filterTo(mutableListOf()) { RotationLogic.isAmoledCandidate(it) }.mapTo(HashSet()) { it.id }
                }
                Text("More like this", style = MaterialTheme.typography.titleMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(similarItems, key = { "sim_${it.id}" }, contentType = { "similar_card" }) { sim ->
                        WallpaperGridCard(
                            wallpaper = sim,
                            isFavorite = false,
                            onClick = { onSelectSimilar(sim) },
                            onToggleFavorite = {},
                            isAmoled = sim.id in similarAmoledIds,
                            modifier = Modifier.width(142.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (showCollectionDialog) {
        CollectionPickerDialog(
            collections = collections,
            onSelect = onAddToCollection,
            onDismiss = { showCollectionDialog = false },
        )
    }

    if (showReportDialog) {
        ReportContentDialog(
            onSubmit = onReport,
            onDismiss = { showReportDialog = false },
        )
    }
}
