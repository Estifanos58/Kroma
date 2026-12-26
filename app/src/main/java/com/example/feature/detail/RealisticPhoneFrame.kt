package com.example.feature.detail

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/**
 * Realistic modern flagship smartphone frame matching the target [viewportAspectRatio].
 * Renders an anodized metallic outer rail, side volume/power keys, uniform dark glass bezel,
 * recessed earpiece slit, punch-hole front camera with lens glint, and bottom gesture pill.
 *
 * When [showChrome] is false (fullscreen inspection mode), renders the bare edge-to-edge
 * display surface with zero bezel overhead.
 */
@Composable
fun RealisticPhoneFrame(
    viewportAspectRatio: Float,
    showChrome: Boolean,
    modifier: Modifier = Modifier,
    accentGlowColor: Color = Color(0xFF4F6BFF),
    displayTestTag: String = "fit_preview_viewport",
    content: @Composable BoxScope.() -> Unit,
) {
    val safeRatio = viewportAspectRatio.coerceIn(0.35f, 2.5f)

    if (!showChrome) {
        BoxWithConstraints(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            val containerRatio = if (maxHeight > 0.dp) maxWidth / maxHeight else safeRatio
            val displayModifier = if (containerRatio <= safeRatio) {
                Modifier.fillMaxSize().aspectRatio(safeRatio)
            } else {
                Modifier.fillMaxHeight().aspectRatio(safeRatio, matchHeightConstraintsFirst = true)
            }
            Box(
                modifier = displayModifier
                    .clip(RoundedCornerShape(0.dp))
                    .background(Color.Black)
                    .testTag(displayTestTag),
                contentAlignment = Alignment.Center,
                content = content,
            )
        }
        return
    }

    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        val chromeScale = (minOf(maxWidth, maxHeight) / 220.dp).coerceIn(0.35f, 1f)
        val bezelThickness = 6.dp * chromeScale
        val railThickness = 2.dp * chromeScale
        val sideButtonWidth = 3.dp * chromeScale
        val outerCornerRadius = 32.dp * chromeScale
        val innerCornerRadius = 25.dp * chromeScale
        val cameraSize = (11.dp * chromeScale).coerceAtLeast(6.dp)
        val cameraTopPadding = (7.dp * chromeScale).coerceAtLeast(3.dp)
        val lensSize = (cameraSize * 0.45f).coerceAtLeast(2.5.dp)
        val gestureWidth = (64.dp * chromeScale).coerceAtLeast(28.dp)
        val gestureHeight = (3.dp * chromeScale).coerceAtLeast(2.dp)
        val gestureBottomPadding = (5.dp * chromeScale).coerceAtLeast(2.dp)

        val horizontalChrome = (bezelThickness + railThickness + sideButtonWidth) * 2
        val verticalChrome = (bezelThickness + railThickness) * 2
        val availW = (maxWidth - horizontalChrome).coerceAtLeast(1.dp)
        val availH = (maxHeight - verticalChrome).coerceAtLeast(1.dp)
        val availRatio = availW / availH

        val displayW = if (availRatio > safeRatio) availH * safeRatio else availW
        val displayH = if (availRatio > safeRatio) availH else availW / safeRatio
        val bodyW = displayW + (bezelThickness + railThickness) * 2
        val bodyH = displayH + (bezelThickness + railThickness) * 2
        val totalW = bodyW + sideButtonWidth * 2

        Box(
            modifier = Modifier
                .width(totalW)
                .height(bodyH)
                .testTag("realistic_phone_frame"),
            contentAlignment = Alignment.Center,
        ) {
            // Soft ambient halo behind the chassis echoing the wallpaper tone
            Canvas(modifier = Modifier.fillMaxSize()) {
                val glowCenter = Offset(size.width / 2f, size.height / 2f)
                val glowRadius = maxOf(size.width, size.height) * 0.62f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accentGlowColor.copy(alpha = 0.22f),
                            accentGlowColor.copy(alpha = 0.06f),
                            Color.Transparent,
                        ),
                        center = glowCenter,
                        radius = glowRadius,
                    ),
                    radius = glowRadius,
                    center = glowCenter,
                )

                val btnW = sideButtonWidth.toPx()
                val railInsetX = btnW
                val bodyRight = size.width - btnW
                val leftBtnBrush = Brush.verticalGradient(
                    colors = listOf(Color(0xFF474C56), Color(0xFF8C94A2), Color(0xFF343942)),
                )
                val rightBtnBrush = Brush.verticalGradient(
                    colors = listOf(Color(0xFF4C515C), Color(0xFF9EA6B5), Color(0xFF343942)),
                )

                // Left side: Volume Up & Volume Down hardware buttons
                val volUpTop = size.height * 0.20f
                val volUpH = (size.height * 0.085f).coerceAtLeast(18f)
                val volGap = (size.height * 0.018f).coerceAtLeast(5f)
                drawRoundRect(
                    brush = leftBtnBrush,
                    topLeft = Offset(0f, volUpTop),
                    size = Size(btnW + 2f, volUpH),
                    cornerRadius = CornerRadius(btnW, btnW),
                )
                drawRoundRect(
                    brush = leftBtnBrush,
                    topLeft = Offset(0f, volUpTop + volUpH + volGap),
                    size = Size(btnW + 2f, volUpH),
                    cornerRadius = CornerRadius(btnW, btnW),
                )

                // Right side: Power / Lock button
                val powerTop = size.height * 0.26f
                val powerH = (size.height * 0.105f).coerceAtLeast(22f)
                drawRoundRect(
                    brush = rightBtnBrush,
                    topLeft = Offset(bodyRight - 2f, powerTop),
                    size = Size(btnW + 2f, powerH),
                    cornerRadius = CornerRadius(btnW, btnW),
                )

                // Brushed metallic outer titanium frame rail
                val bodySize = Size(bodyRight - railInsetX, size.height)
                val bodyTopLeft = Offset(railInsetX, 0f)
                val frameOuterRadius = outerCornerRadius.toPx()
                drawRoundRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color(0xFF7B8391),
                            Color(0xFF282D35),
                            Color(0xFF565E6B),
                            Color(0xFF1A1E24),
                            Color(0xFF6B7382),
                        ),
                        start = bodyTopLeft,
                        end = Offset(bodyRight, size.height),
                    ),
                    topLeft = bodyTopLeft,
                    size = bodySize,
                    cornerRadius = CornerRadius(frameOuterRadius, frameOuterRadius),
                )

                // Fine bright chamfer highlight around the rail
                drawRoundRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.42f),
                            Color.White.copy(alpha = 0.08f),
                            Color.White.copy(alpha = 0.24f),
                        ),
                        start = bodyTopLeft,
                        end = Offset(bodyRight, size.height),
                    ),
                    topLeft = Offset(railInsetX + 1f, 1f),
                    size = Size(bodySize.width - 2f, bodySize.height - 2f),
                    cornerRadius = CornerRadius(frameOuterRadius - 1f, frameOuterRadius - 1f),
                    style = Stroke(width = 1.2f),
                )

                // Micro earpiece speaker slit nestled in upper bezel
                val speakerW = (bodySize.width * 0.20f).coerceIn(28f, 68f)
                val speakerH = 3.2f
                drawRoundRect(
                    color = Color(0xFF1E2229),
                    topLeft = Offset(
                        railInsetX + (bodySize.width - speakerW) / 2f,
                        railThickness.toPx() + (bezelThickness.toPx() - speakerH) / 2f,
                    ),
                    size = Size(speakerW, speakerH),
                    cornerRadius = CornerRadius(speakerH / 2f, speakerH / 2f),
                )
            }

            // Inner black glass bezel
            Box(
                modifier = Modifier
                    .width(bodyW - railThickness * 2)
                    .height(bodyH - railThickness * 2)
                    .shadow(elevation = 14.dp, shape = RoundedCornerShape(outerCornerRadius - railThickness))
                    .clip(RoundedCornerShape(outerCornerRadius - railThickness))
                    .background(Color(0xFF06070A))
                    .padding(bezelThickness),
                contentAlignment = Alignment.Center,
            ) {
                // Active phone display area with exact aspect ratio
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(innerCornerRadius))
                        .background(Color.Black)
                        .border(
                            width = 0.5.dp,
                            color = Color.White.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(innerCornerRadius),
                        )
                        .testTag(displayTestTag),
                    contentAlignment = Alignment.Center,
                ) {
                    content()

                    // Punch-hole front camera cutout with subtle glass reflection
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = cameraTopPadding)
                            .size(cameraSize)
                            .clip(CircleShape)
                            .background(Color(0xFF040507))
                            .border(0.6.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                            .testTag("phone_frame_camera_cutout"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(lensSize)
                                .clip(CircleShape)
                                .background(
                                    Brush.radialGradient(
                                        colors = listOf(Color(0xFF39589E), Color(0xFF0A0F1D)),
                                    ),
                                ),
                        )
                    }

                    // Bottom Android gesture pill
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = gestureBottomPadding)
                            .width(gestureWidth)
                            .height(gestureHeight)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color.White.copy(alpha = 0.55f)),
                    )
                }
            }
        }
    }
}
