package com.example.feature.onboarding

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R

private data class OnboardingSlide(
    val eyebrow: String,
    val title: String,
    val description: String,
)

private val slides = listOf(
    OnboardingSlide(
        eyebrow = "OPEN-MEDIA STUDIO",
        title = "Curated visuals.\nZero paywalls.",
        description = "Discover rights-verified photography, museum art, and NASA imagery from Openverse, Wikimedia Commons, and NASA — free forever.",
    ),
    OnboardingSlide(
        eyebrow = "EXACT PHONE FIT",
        title = "Preview first.\nFit every pixel.",
        description = "Frame every wallpaper on an exact phone-aspect-ratio preview with Home and Lock overlays before applying it to your screen.",
    ),
    OnboardingSlide(
        eyebrow = "CREATE & AUTOMATE",
        title = "Edit, animate,\nand auto-rotate.",
        description = "Refine colors, set muted video live wallpapers, schedule daily or hourly AMOLED rotation, and stay 100% local-first.",
    ),
)

@Composable
fun OnboardingScreen(onFinish: () -> Unit) {
    var page by remember { mutableIntStateOf(0) }
    val mint = MaterialTheme.colorScheme.primary
    val violet = MaterialTheme.colorScheme.secondary

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        Image(
            painter = painterResource(id = R.drawable.img_onboarding_hero),
            contentDescription = "Kroma obsidian glass artwork",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = 0.22f),
                            Color.Black.copy(alpha = 0.48f),
                            Color.Black.copy(alpha = 0.96f),
                        ),
                    ),
                )
                .drawBehind {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(mint.copy(alpha = 0.16f), Color.Transparent),
                            center = Offset(size.width * 0.2f, size.height * 0.14f),
                            radius = size.width * 0.75f,
                        ),
                        radius = size.width * 0.75f,
                        center = Offset(size.width * 0.2f, size.height * 0.14f),
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(violet.copy(alpha = 0.14f), Color.Transparent),
                            center = Offset(size.width * 0.85f, size.height * 0.55f),
                            radius = size.width * 0.7f,
                        ),
                        radius = size.width * 0.7f,
                        center = Offset(size.width * 0.85f, size.height * 0.55f),
                    )
                },
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "KROMA",
                style = MaterialTheme.typography.titleMedium.copy(
                    letterSpacing = 3.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = MaterialTheme.colorScheme.primary,
            )
            Surface(
                modifier = Modifier
                    .height(40.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(onClick = onFinish)
                    .testTag("onboarding_skip_button"),
                shape = RoundedCornerShape(999.dp),
                color = Color.Black.copy(alpha = 0.48f),
                border = BorderStroke(0.6.dp, Color.White.copy(alpha = 0.18f)),
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 16.dp)) {
                    Text("Skip", style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.9f))
                }
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 30.dp),
        ) {
            AnimatedContent(targetState = page, label = "onboarding_slide") { idx ->
                val slide = slides[idx]
                Column {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                    ) {
                        Text(
                            text = slide.eyebrow,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                        )
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = slide.title,
                        style = MaterialTheme.typography.displayLarge.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = slide.description,
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color.White.copy(alpha = 0.80f),
                    )
                }
            }

            Spacer(modifier = Modifier.height(30.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    slides.indices.forEach { idx ->
                        val active = idx == page
                        val barWidth by animateDpAsState(
                            targetValue = if (active) 28.dp else 7.dp,
                            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                            label = "indicator_$idx",
                        )
                        Box(
                            modifier = Modifier
                                .height(6.dp)
                                .width(barWidth)
                                .clip(CircleShape)
                                .background(
                                    if (active) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.28f),
                                ),
                        )
                    }
                }

                Button(
                    onClick = {
                        if (page < slides.lastIndex) page++ else onFinish()
                    },
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    modifier = Modifier.height(50.dp).testTag("onboarding_next_button"),
                ) {
                    Text(
                        text = if (page < slides.lastIndex) "Next" else "Enter Kroma",
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 10.dp),
                    )
                }
            }
        }
    }
}
