package com.example.ui.components

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.SensorsOff
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import com.example.platform.livewallpaper.ParallaxMath
import com.example.platform.livewallpaper.ParallaxMotionState
import com.example.platform.livewallpaper.ParallaxSensorType
import java.io.File
import kotlin.math.abs

@Composable
fun rememberParallaxSensorType(): ParallaxSensorType {
    val context = LocalContext.current
    return remember(context) {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val hasGyro = sm?.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null
        val hasAccel = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null
        ParallaxMath.selectSensorType(hasGyroscope = hasGyro, hasAccelerometer = hasAccel)
    }
}

@Composable
private fun rememberLiveParallaxTiltState(
    enabled: Boolean,
    batterySaver: Boolean,
    intensity: Float,
    sensorType: ParallaxSensorType,
    isActive: Boolean = true,
): State<ParallaxMotionState> {
    val context = LocalContext.current
    val motionState = remember { mutableStateOf(ParallaxMotionState()) }
    val active = isActive &&
        ParallaxMath.isMotionActive(enabled, batterySaver, intensity) &&
        sensorType != ParallaxSensorType.NONE

    DisposableEffect(context, active, sensorType, intensity) {
        if (!active) {
            motionState.value = ParallaxMotionState()
            return@DisposableEffect onDispose { }
        }
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            ?: return@DisposableEffect onDispose { }
        val androidSensorType = if (sensorType == ParallaxSensorType.GYROSCOPE) {
            Sensor.TYPE_GYROSCOPE
        } else {
            Sensor.TYPE_ACCELEROMETER
        }
        val sensor = sm.getDefaultSensor(androidSensorType) ?: return@DisposableEffect onDispose { }

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent?) {
                if (event == null || event.values.size < 2) return
                motionState.value = if (sensorType == ParallaxSensorType.GYROSCOPE) {
                    ParallaxMath.integrateGyroscope(
                        state = motionState.value,
                        angularRateX = event.values[0],
                        angularRateY = event.values[1],
                        timestampNs = event.timestamp,
                        intensity = intensity,
                    )
                } else {
                    ParallaxMath.smoothAccelerometer(
                        state = motionState.value,
                        accelX = event.values[0],
                        accelY = event.values[1],
                        intensity = intensity,
                    )
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        onDispose {
            runCatching { sm.unregisterListener(listener) }
        }
    }

    return motionState
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ParallaxStrengthControlBlock(
    intensity: Float,
    enabled: Boolean,
    batterySaver: Boolean,
    sensorType: ParallaxSensorType,
    onIntensityChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val norm = ParallaxMath.normalizeIntensity(intensity)
    var sliderValue by remember { mutableFloatStateOf(norm) }
    var isDraggingSlider by remember { mutableStateOf(false) }
    LaunchedEffect(norm, isDraggingSlider) {
        if (!isDraggingSlider) {
            sliderValue = norm
        }
    }
    val displayNorm = ParallaxMath.normalizeIntensity(sliderValue)
    val percent = ParallaxMath.strengthPercent(displayNorm)
    val tier = ParallaxMath.sensitivityLabel(displayNorm)
    val overscan = ParallaxMath.overscanPercent(displayNorm, enabled = enabled)
    val motionActive = ParallaxMath.isMotionActive(enabled, batterySaver, displayNorm)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Gyroscope strength",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = if (motionActive) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f)
                },
                border = BorderStroke(
                    width = 0.75.dp,
                    color = if (motionActive) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                    } else {
                        Color.White.copy(alpha = 0.12f)
                    },
                ),
            ) {
                Text(
                    text = "$percent% · $tier",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (motionActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                        .testTag("parallax_strength_value"),
                )
            }
        }

        Slider(
            value = displayNorm,
            onValueChange = {
                isDraggingSlider = true
                sliderValue = it.coerceIn(0f, 1f)
            },
            onValueChangeFinished = {
                val committed = sliderValue.coerceIn(0f, 1f)
                isDraggingSlider = false
                onIntensityChange(committed)
            },
            valueRange = 0f..1f,
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("parallax_strength_slider"),
        )

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            ParallaxMath.PRESET_INTENSITIES.forEach { (presetValue, presetLabel) ->
                val selected = abs(displayNorm - presetValue) < 0.03f
                val pctTag = ParallaxMath.strengthPercent(presetValue)
                FilterChip(
                    selected = selected,
                    onClick = {
                        isDraggingSlider = false
                        sliderValue = presetValue
                        onIntensityChange(presetValue)
                    },
                    label = { Text(presetLabel) },
                    shape = RoundedCornerShape(999.dp),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.20f),
                        selectedLabelColor = MaterialTheme.colorScheme.primary,
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = selected,
                        borderColor = Color.White.copy(alpha = 0.12f),
                        selectedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.60f),
                    ),
                    modifier = Modifier.testTag("parallax_preset_$pctTag"),
                )
            }
        }

        val statusText = when {
            !enabled -> "Enable parallax depth to activate gyroscope motion."
            batterySaver -> "Battery-saving mode pauses gyroscope sensor tracking."
            norm <= 0.01f -> "Depth strength is 0% — live wallpaper stays still."
            sensorType == ParallaxSensorType.NONE -> "No gyroscope detected — launcher scroll parallax still works."
            else -> "${sensorType.displayName} active · ${overscan}% zoom overscan prevents edge gaps."
        }
        val statusIcon = when {
            !enabled || norm <= 0.01f -> Icons.Rounded.SensorsOff
            batterySaver -> Icons.Rounded.BatterySaver
            else -> Icons.Rounded.Sensors
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = statusIcon,
                contentDescription = null,
                tint = if (motionActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Interactive preview card using the exact [ParallaxMath.computeTransform] physics
 * as the live wallpaper service. Responds to live gyroscope motion and finger drag.
 */
@Composable
fun ParallaxDepthPreviewCard(
    previewImageFile: File?,
    intensity: Float,
    enabled: Boolean,
    batterySaver: Boolean,
    sensorType: ParallaxSensorType,
    modifier: Modifier = Modifier,
    isActive: Boolean = true,
) {
    val sensorMotionState = rememberLiveParallaxTiltState(
        enabled = enabled,
        batterySaver = batterySaver,
        intensity = intensity,
        sensorType = sensorType,
        isActive = isActive,
    )

    val dragTiltX = remember { mutableFloatStateOf(0f) }
    val dragTiltY = remember { mutableFloatStateOf(0f) }
    var isDragging by remember { mutableStateOf(false) }
    val boxSize = remember { mutableStateOf(IntSize(1, 1)) }

    val animDragX = animateFloatAsState(
        targetValue = if (enabled && isDragging) dragTiltX.floatValue else 0f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 220f),
        label = "parallax_preview_x",
    )
    val animDragY = animateFloatAsState(
        targetValue = if (enabled && isDragging) dragTiltY.floatValue else 0f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 220f),
        label = "parallax_preview_y",
    )

    fun currentTransform(): com.example.platform.livewallpaper.ParallaxTransform {
        val (tx, ty) = if (isDragging) {
            animDragX.value to animDragY.value
        } else {
            val motion = sensorMotionState.value
            motion.tiltX to motion.tiltY
        }
        return ParallaxMath.computeTransform(
            srcWidth = 9,
            srcHeight = 16,
            dstWidth = boxSize.value.width.toFloat(),
            dstHeight = boxSize.value.height.toFloat(),
            intensity = intensity,
            scrollOffsetX = 0.5f,
            tiltX = if (enabled) tx else 0f,
            tiltY = if (enabled) ty else 0f,
            enabled = enabled,
        )
    }

    val badgeLabel = when {
        isDragging -> "Previewing depth"
        !enabled -> "Parallax off"
        batterySaver -> "Battery saver"
        sensorType == ParallaxSensorType.GYROSCOPE && intensity > 0.01f -> "Tilt or drag"
        else -> "Drag to test"
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(172.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0xFF07090F))
            .clipToBounds()
            .onSizeChanged { boxSize.value = it }
            .pointerInput(enabled, intensity) {
                detectDragGestures(
                    onDragStart = { isDragging = true },
                    onDragEnd = {
                        isDragging = false
                        dragTiltX.floatValue = 0f
                        dragTiltY.floatValue = 0f
                    },
                    onDragCancel = {
                        isDragging = false
                        dragTiltX.floatValue = 0f
                        dragTiltY.floatValue = 0f
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        val dx = dragAmount.x / (size.width.coerceAtLeast(1) * 0.35f)
                        val dy = dragAmount.y / (size.height.coerceAtLeast(1) * 0.35f)
                        dragTiltX.floatValue = (dragTiltX.floatValue + dx).coerceIn(-1f, 1f)
                        dragTiltY.floatValue = (dragTiltY.floatValue + dy).coerceIn(-1f, 1f)
                    },
                )
            }
            .testTag("parallax_preview_card"),
    ) {
        val layerModifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                val transform = currentTransform()
                scaleX = transform.scalePad
                scaleY = transform.scalePad
                translationX = transform.shiftX
                translationY = transform.shiftY
            }

        if (previewImageFile != null) {
            val context = LocalContext.current
            val previewRequest = remember(context, previewImageFile) {
                ImageRequest.Builder(context)
                    .data(previewImageFile)
                    .size(640)
                    .precision(Precision.INEXACT)
                    .crossfade(120)
                    .build()
            }
            AsyncImage(
                model = previewRequest,
                contentDescription = "Parallax live wallpaper preview",
                contentScale = ContentScale.Crop,
                modifier = layerModifier,
            )
        } else {
            val primary = MaterialTheme.colorScheme.primary
            val secondary = MaterialTheme.colorScheme.secondary
            val tertiary = MaterialTheme.colorScheme.tertiary
            Canvas(modifier = layerModifier) {
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(Color(0xFF06080E), Color(0xFF111B29), Color(0xFF0C0918)),
                        start = Offset.Zero,
                        end = Offset(size.width, size.height),
                    ),
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(primary.copy(alpha = 0.45f), Color.Transparent),
                        center = Offset(size.width * 0.28f, size.height * 0.34f),
                        radius = size.minDimension * 0.72f,
                    ),
                    radius = size.minDimension * 0.72f,
                    center = Offset(size.width * 0.28f, size.height * 0.34f),
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(secondary.copy(alpha = 0.42f), Color.Transparent),
                        center = Offset(size.width * 0.76f, size.height * 0.70f),
                        radius = size.minDimension * 0.65f,
                    ),
                    radius = size.minDimension * 0.65f,
                    center = Offset(size.width * 0.76f, size.height * 0.70f),
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(tertiary.copy(alpha = 0.25f), Color.Transparent),
                        center = Offset(size.width * 0.55f, size.height * 0.22f),
                        radius = size.minDimension * 0.45f,
                    ),
                    radius = size.minDimension * 0.45f,
                    center = Offset(size.width * 0.55f, size.height * 0.22f),
                )
            }
        }

        // Floating minimal home clock mockup to emphasize relative depth perception
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .graphicsLayer {
                    val transform = currentTransform()
                    translationX = -transform.shiftX * 0.25f
                    translationY = -transform.shiftY * 0.25f
                },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "09:41",
                style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Light),
                color = Color.White.copy(alpha = 0.92f),
            )
            Text(
                text = "DEPTH ${ParallaxMath.strengthPercent(intensity)}%",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = Color.White.copy(alpha = 0.72f),
            )
        }

        // Subtle status pill
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = Color.Black.copy(alpha = 0.60f),
            border = BorderStroke(0.6.dp, Color.White.copy(alpha = 0.22f)),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(10.dp),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (isDragging) {
                    Icon(
                        imageVector = Icons.Rounded.TouchApp,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(13.dp),
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(
                                if (ParallaxMath.isMotionActive(enabled, batterySaver, intensity)) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    Color.White.copy(alpha = 0.5f)
                                },
                            ),
                    )
                }
                Text(
                    text = badgeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                )
            }
        }
    }
}
