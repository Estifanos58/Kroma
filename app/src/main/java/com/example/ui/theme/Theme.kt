package com.example.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.example.domain.model.ThemeMode

private val AmoledColorScheme = darkColorScheme(
    primary = KromaMint,
    onPrimary = KromaMintDark,
    primaryContainer = KromaMintContainer,
    onPrimaryContainer = KromaMint,
    secondary = KromaViolet,
    onSecondary = KromaVioletDark,
    secondaryContainer = KromaVioletContainer,
    onSecondaryContainer = KromaViolet,
    tertiary = KromaCyan,
    onTertiary = KromaBlack,
    background = KromaBlack,
    onBackground = KromaInkPrimary,
    surface = KromaSurface,
    onSurface = KromaInkPrimary,
    surfaceVariant = KromaSurfaceContainer,
    onSurfaceVariant = KromaInkSecondary,
    surfaceContainerLowest = KromaBlack,
    surfaceContainerLow = KromaObsidian,
    surfaceContainer = KromaSurfaceContainer,
    surfaceContainerHigh = KromaSurfaceContainerHigh,
    surfaceContainerHighest = KromaSurfaceContainerHighest,
    outline = KromaOutline,
    outlineVariant = KromaOutlineVariant,
    error = KromaCoral,
    onError = Color.White,
    errorContainer = KromaCoralContainer,
    onErrorContainer = KromaCoral,
)

private val KromaDarkColorScheme = darkColorScheme(
    primary = KromaMint,
    onPrimary = KromaMintDark,
    primaryContainer = KromaMintContainer,
    onPrimaryContainer = KromaMint,
    secondary = KromaViolet,
    onSecondary = KromaVioletDark,
    secondaryContainer = KromaVioletContainer,
    onSecondaryContainer = KromaViolet,
    tertiary = KromaCyan,
    onTertiary = KromaBlack,
    background = CharcoalBackground,
    onBackground = KromaInkPrimary,
    surface = CharcoalSurface,
    onSurface = KromaInkPrimary,
    surfaceVariant = CharcoalContainer,
    onSurfaceVariant = KromaInkSecondary,
    surfaceContainerLowest = KromaObsidian,
    surfaceContainerLow = CharcoalSurface,
    surfaceContainer = CharcoalContainer,
    surfaceContainerHigh = CharcoalContainerHigh,
    surfaceContainerHighest = KromaSurfaceContainerHighest,
    outline = KromaOutline,
    outlineVariant = KromaOutlineVariant,
    error = KromaCoral,
    onError = Color.White,
    errorContainer = KromaCoralContainer,
    onErrorContainer = KromaCoral,
)

private val KromaLightColorScheme = lightColorScheme(
    primary = LightMintPrimary,
    onPrimary = Color.White,
    primaryContainer = LightMintContainer,
    onPrimaryContainer = LightMintPrimary,
    secondary = LightVioletSecondary,
    onSecondary = Color.White,
    secondaryContainer = LightVioletContainer,
    onSecondaryContainer = LightVioletSecondary,
    tertiary = Color(0xFF006D92),
    onTertiary = Color.White,
    background = LightCanvas,
    onBackground = LightInkPrimary,
    surface = LightSurface,
    onSurface = LightInkPrimary,
    surfaceVariant = LightContainer,
    onSurfaceVariant = LightInkSecondary,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = LightCanvas,
    surfaceContainer = LightContainer,
    surfaceContainerHigh = LightContainerHigh,
    surfaceContainerHighest = LightOutline,
    outline = LightOutline,
    outlineVariant = LightContainerHigh,
    error = LightCoralError,
    onError = Color.White,
)

val KromaShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun KromaTheme(
    themeMode: ThemeMode = ThemeMode.AMOLED,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeMode) {
        ThemeMode.AMOLED -> true
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> systemDark
    }

    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (useDark) {
                val base = dynamicDarkColorScheme(context)
                if (themeMode == ThemeMode.AMOLED) {
                    base.copy(
                        background = KromaBlack,
                        surface = KromaSurface,
                        surfaceContainerLowest = KromaBlack,
                        surfaceContainerLow = KromaObsidian,
                    )
                } else {
                    base
                }
            } else {
                dynamicLightColorScheme(context)
            }
        }
        themeMode == ThemeMode.AMOLED -> AmoledColorScheme
        themeMode == ThemeMode.DARK -> KromaDarkColorScheme
        themeMode == ThemeMode.LIGHT -> KromaLightColorScheme
        systemDark -> AmoledColorScheme
        else -> KromaLightColorScheme
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !useDark
                controller.isAppearanceLightNavigationBars = !useDark
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = KromaTypography,
        shapes = KromaShapes,
        content = content,
    )
}
