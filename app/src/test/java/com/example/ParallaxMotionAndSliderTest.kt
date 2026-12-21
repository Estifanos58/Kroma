package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import com.example.domain.model.AppSettings
import com.example.domain.model.LiveWallpaperConfig
import com.example.domain.model.LiveWallpaperMode
import com.example.domain.model.LocalMedia
import com.example.domain.model.MediaType
import com.example.domain.model.ThemeMode
import com.example.feature.settings.SettingsScreen
import com.example.feature.studio.StudioScreen
import com.example.platform.livewallpaper.ParallaxMath
import com.example.platform.livewallpaper.ParallaxMotionState
import com.example.platform.livewallpaper.ParallaxSensorType
import com.example.ui.theme.KromaTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ParallaxMotionAndSliderTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `strength labels normalization and sensor priority behave accurately`() {
        assertEquals(0f, ParallaxMath.normalizeIntensity(-0.5f), 0.0001f)
        assertEquals(1f, ParallaxMath.normalizeIntensity(1.8f), 0.0001f)
        assertEquals(ParallaxMath.DEFAULT_INTENSITY, ParallaxMath.normalizeIntensity(Float.NaN), 0.0001f)

        assertEquals("Off", ParallaxMath.sensitivityLabel(0f))
        assertEquals("Subtle", ParallaxMath.sensitivityLabel(0.20f))
        assertEquals("Balanced", ParallaxMath.sensitivityLabel(0.45f))
        assertEquals("Deep", ParallaxMath.sensitivityLabel(0.75f))
        assertEquals("Maximum", ParallaxMath.sensitivityLabel(1.0f))

        assertEquals(ParallaxSensorType.GYROSCOPE, ParallaxMath.selectSensorType(hasGyroscope = true, hasAccelerometer = true))
        assertEquals(ParallaxSensorType.ACCELEROMETER, ParallaxMath.selectSensorType(hasGyroscope = false, hasAccelerometer = true))
        assertEquals(ParallaxSensorType.NONE, ParallaxMath.selectSensorType(hasGyroscope = false, hasAccelerometer = false))

        assertTrue(ParallaxMath.isMotionActive(enabled = true, batterySaver = false, intensity = 0.5f))
        assertFalse(ParallaxMath.isMotionActive(enabled = false, batterySaver = false, intensity = 0.5f))
        assertFalse(ParallaxMath.isMotionActive(enabled = true, batterySaver = true, intensity = 0.5f))
        assertFalse(ParallaxMath.isMotionActive(enabled = true, batterySaver = false, intensity = 0f))
    }

    @Test
    fun `gyroscope integration scales monotonically with strength slider and stays bounded`() {
        val baseTime = 1_000_000_000L
        val stepNs = 20_000_000L // 20 ms

        val seed = ParallaxMath.integrateGyroscope(ParallaxMotionState(), 0f, 0f, baseTime, intensity = 0.5f)
        val subtle = ParallaxMath.integrateGyroscope(seed, angularRateX = 0.8f, angularRateY = 1.2f, timestampNs = baseTime + stepNs, intensity = 0.2f)
        val deep = ParallaxMath.integrateGyroscope(seed, angularRateX = 0.8f, angularRateY = 1.2f, timestampNs = baseTime + stepNs, intensity = 0.9f)

        assertTrue("Expected deeper sensitivity to produce larger horizontal shift", abs(deep.tiltX) > abs(subtle.tiltX))
        assertTrue("Expected deeper sensitivity to produce larger vertical shift", abs(deep.tiltY) > abs(subtle.tiltY))

        // Extreme sustained spin must remain strictly clamped to [-1, 1]
        var state = seed
        repeat(100) { i ->
            state = ParallaxMath.integrateGyroscope(
                state = state,
                angularRateX = 12f,
                angularRateY = -12f,
                timestampNs = baseTime + (i + 1) * stepNs,
                intensity = 1f,
            )
        }
        assertTrue(state.tiltX in -1f..1f)
        assertTrue(state.tiltY in -1f..1f)
    }

    @Test
    fun `computeTransform prevents edge gaps across extreme tilt and disables cleanly`() {
        val disabled = ParallaxMath.computeTransform(
            srcWidth = 1080,
            srcHeight = 2400,
            dstWidth = 1080f,
            dstHeight = 2400f,
            intensity = 1f,
            scrollOffsetX = 1f,
            tiltX = 1f,
            tiltY = -1f,
            enabled = false,
        )
        assertEquals(1f, disabled.scalePad, 0.0001f)
        assertEquals(0f, disabled.shiftX, 0.0001f)
        assertEquals(0f, disabled.shiftY, 0.0001f)

        val full = ParallaxMath.computeTransform(
            srcWidth = 1080,
            srcHeight = 2400,
            dstWidth = 1080f,
            dstHeight = 2400f,
            intensity = 1f,
            scrollOffsetX = 1f,
            tiltX = 1f,
            tiltY = -1f,
            enabled = true,
        )
        assertTrue(full.scalePad > 1.15f)
        assertTrue(abs(full.shiftX) <= full.extraX + 0.001f)
        assertTrue(abs(full.shiftY) <= full.extraY + 0.001f)
    }

    @Test
    fun `studioScreen parallax card updates strength presets battery saver and applies live config`() {
        val tempFile = File.createTempFile("kroma_parallax_test_", ".jpg").apply {
            writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte()))
            deleteOnExit()
        }
        val media = LocalMedia(
            id = "m1",
            sourceUri = "file://${tempFile.absolutePath}",
            managedFilePath = tempFile.absolutePath,
            mediaType = MediaType.IMAGE,
            title = "Obsidian Ridge",
            mimeType = "image/jpeg",
            width = 1080,
            height = 2400,
            durationMs = 0L,
            sizeBytes = 4L,
            importedAt = 1L,
            lastModifiedAt = 1L,
            isManagedCopy = true,
            isFavorite = false,
        )

        var lastEnabled = true
        var lastIntensity = 0.35f
        var lastBatterySaver = false
        var appliedConfig: LiveWallpaperConfig? = null

        composeRule.setContent {
            KromaTheme(themeMode = ThemeMode.AMOLED, dynamicColor = false) {
                StudioScreen(
                    localMedia = listOf(media),
                    parallaxIntensity = 0.35f,
                    parallaxBatterySaver = false,
                    parallaxEnabled = true,
                    isCommunityEnabled = false,
                    onImportUris = {},
                    onOpenEditor = {},
                    onOpenCommunityUpload = {},
                    onApplyParallax = { appliedConfig = it },
                    onSetParallax = { e, i, b ->
                        lastEnabled = e
                        lastIntensity = i
                        lastBatterySaver = b
                    },
                )
            }
        }

        composeRule.onNodeWithTag("studio_list")
            .performScrollToNode(hasTestTag("studio_parallax_card"))
        composeRule.onNodeWithTag("parallax_preview_card").assertIsDisplayed()
        composeRule.onNodeWithTag("parallax_strength_slider").assertIsDisplayed()
        composeRule.onNodeWithTag("parallax_strength_value").assertIsDisplayed()

        // Tap Deep (80%) preset
        composeRule.onNodeWithTag("parallax_preset_80").performClick()
        assertTrue(lastEnabled)
        assertEquals(0.80f, lastIntensity, 0.01f)
        assertFalse(lastBatterySaver)

        // Tap apply button
        composeRule.onNodeWithTag("studio_apply_parallax_button").performScrollTo().performClick()
        assertEquals(LiveWallpaperMode.PARALLAX_IMAGE, appliedConfig?.mode)
        assertEquals(0.35f, appliedConfig?.parallaxIntensity ?: -1f, 0.01f)
        assertTrue(appliedConfig?.parallaxEnabled == true)
    }

    @Test
    fun `settingsScreen parallax presets emit updated gyroscope strength`() {
        var savedEnabled = false
        var savedIntensity = 0f
        var savedBatterySaver = true

        composeRule.setContent {
            KromaTheme(themeMode = ThemeMode.AMOLED, dynamicColor = false) {
                SettingsScreen(
                    settings = AppSettings(
                        parallaxEnabled = true,
                        parallaxIntensity = 0.50f,
                        parallaxBatterySaver = false,
                    ),
                    schedule = null,
                    cacheBytes = 0L,
                    managedStorageBytes = 0L,
                    communityConfigured = false,
                    onSetThemeMode = {},
                    onSetDynamicColor = {},
                    onSetGridDensity = {},
                    onSetDownloadQuality = {},
                    onSetWifiOnly = {},
                    onSetPreferredTarget = {},
                    onOpenAutoChanger = {},
                    onSetNotificationDownloads = {},
                    onSetNotificationDaily = {},
                    onSetNotificationRotation = {},
                    onSetQuietHours = { _, _, _ -> },
                    onSetParallax = { e, i, b ->
                        savedEnabled = e
                        savedIntensity = i
                        savedBatterySaver = b
                    },
                    onClearCache = {},
                    onOpenCommunity = {},
                )
            }
        }

        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("open_auto_changer_button"))
        composeRule.onNodeWithTag("open_auto_changer_button").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_rotation_DAILY").assertDoesNotExist()

        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("parallax_preset_100"))
        composeRule.onNodeWithText("Live & Parallax Motion").assertIsDisplayed()
        composeRule.onNodeWithTag("parallax_strength_slider").assertIsDisplayed()
        composeRule.onNodeWithTag("parallax_preset_100").performClick()
        assertTrue(savedEnabled)
        assertEquals(1.0f, savedIntensity, 0.01f)
        assertFalse(savedBatterySaver)
    }
}
