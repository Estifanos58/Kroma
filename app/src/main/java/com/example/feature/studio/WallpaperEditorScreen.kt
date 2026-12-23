package com.example.feature.studio

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.Save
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.EditorFilterPreset
import com.example.domain.model.EditorParams
import com.example.platform.media.ImageEditorRenderer
import com.example.platform.wallpaper.WallpaperApplyManager
import com.example.ui.components.KromaGlassIconButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WallpaperEditorScreen(
    sourceFile: File,
    title: String,
    onBack: () -> Unit,
    onExport: (EditorParams) -> Unit,
    initialParams: EditorParams = EditorParams(),
    onSaveRecipe: (EditorParams) -> Unit = {},
    onResetRecipe: () -> Unit = {},
) {
    BackHandler(onBack = {
        onBack()
    })

    var params by remember(sourceFile, initialParams) { mutableStateOf(initialParams) }
    var dragStartParams by remember(sourceFile) { mutableStateOf<EditorParams?>(null) }
    val undoStack = remember(sourceFile) { mutableStateListOf<EditorParams>() }
    val redoStack = remember(sourceFile) { mutableStateListOf<EditorParams>() }
    var showOriginal by remember { mutableStateOf(false) }
    var activeTab by remember { mutableStateOf(0) }
    var baseBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }

    fun pushParams(next: EditorParams) {
        undoStack.add(params)
        if (undoStack.size > 20) undoStack.removeAt(0)
        redoStack.clear()
        params = next
        onSaveRecipe(next)
    }

    fun previewSliderChange(next: EditorParams) {
        if (dragStartParams == null) {
            dragStartParams = params
        }
        params = next
    }

    fun commitSliderChange() {
        val before = dragStartParams
        dragStartParams = null
        if (before != null && before != params) {
            undoStack.add(before)
            if (undoStack.size > 20) undoStack.removeAt(0)
            redoStack.clear()
            onSaveRecipe(params)
        }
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
                    Text(
                        "Original",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    )
                }
            }
        }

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
                                OutlinedButton(
                                    onClick = {
                                        params = EditorParams()
                                        undoStack.clear()
                                        redoStack.clear()
                                        onResetRecipe()
                                    },
                                    shape = RoundedCornerShape(999.dp),
                                    modifier = Modifier.testTag("editor_reset_recipe_button"),
                                ) {
                                    Text("Reset")
                                }
                            }
                            EditorSlider("Crop Zoom", params.cropZoom, 1f..3f, { previewSliderChange(params.copy(cropZoom = it)) }, ::commitSliderChange)
                            EditorSlider("Brightness", params.brightness, -0.5f..0.5f, { previewSliderChange(params.copy(brightness = it)) }, ::commitSliderChange)
                            EditorSlider("Contrast", params.contrast, 0.5f..1.8f, { previewSliderChange(params.copy(contrast = it)) }, ::commitSliderChange)
                            EditorSlider("Saturation", params.saturation, 0f..2f, { previewSliderChange(params.copy(saturation = it)) }, ::commitSliderChange)
                            EditorSlider("Warmth", params.warmth, -1f..1f, { previewSliderChange(params.copy(warmth = it)) }, ::commitSliderChange)
                            EditorSlider("Blur", params.blurRadius, 0f..14f, { previewSliderChange(params.copy(blurRadius = it)) }, ::commitSliderChange)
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
                            EditorSlider("Text size", params.textSizeSp, 16f..56f, { previewSliderChange(params.copy(textSizeSp = it)) }, ::commitSliderChange)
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
private fun EditorSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    onChangeFinished: () -> Unit = {},
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.8f), modifier = Modifier.width(78.dp))
        Slider(
            value = value,
            onValueChange = onChange,
            onValueChangeFinished = onChangeFinished,
            valueRange = range,
            modifier = Modifier.weight(1f),
        )
    }
}
