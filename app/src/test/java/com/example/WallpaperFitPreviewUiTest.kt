package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.domain.model.LicenseInfo
import com.example.domain.model.MediaType
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperOrientation
import com.example.domain.model.WallpaperTarget
import com.example.domain.policy.WallpaperCropSpec
import com.example.feature.detail.WallpaperFitPreviewScreen
import com.example.ui.theme.KromaTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WallpaperFitPreviewUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun sampleWallpaper() = Wallpaper(
        id = "test:1",
        providerId = "nasa",
        providerItemId = "1",
        mediaType = MediaType.IMAGE,
        title = "Carina Nebula",
        previewUri = "",
        thumbnailUri = "",
        downloadUri = "",
        width = 2160,
        height = 4800,
        license = LicenseInfo("pdm", "NASA Public Domain", "", "", "", true, true, true, true, false, false),
        orientation = WallpaperOrientation.PORTRAIT,
    )

    @Test
    fun confirmButton_disabledWhileDownloadingCanonicalOriginal() {
        composeTestRule.setContent {
            KromaTheme {
                WallpaperFitPreviewScreen(
                    wallpaper = sampleWallpaper(),
                    screenWidthPx = 1080,
                    screenHeightPx = 2400,
                    isApplying = false,
                    statusMessage = null,
                    isDownloadingOriginal = true,
                    onBack = {},
                    onConfirmApply = { _, _ -> },
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fit_preview_confirm_button").assertIsNotEnabled()
        composeTestRule.onNodeWithText("Preparing Original Image…").assertIsDisplayed()
    }

    @Test
    fun presetTargetOverlayAndConfirm_emitExactCropSpec() {
        var appliedTarget: WallpaperTarget? = null
        var appliedSpec: WallpaperCropSpec? = null

        composeTestRule.setContent {
            KromaTheme {
                WallpaperFitPreviewScreen(
                    wallpaper = sampleWallpaper(),
                    screenWidthPx = 1080,
                    screenHeightPx = 2400,
                    isApplying = false,
                    statusMessage = null,
                    isDownloadingOriginal = false,
                    onBack = {},
                    onConfirmApply = { target, spec ->
                        appliedTarget = target
                        appliedSpec = spec
                    },
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fit_preview_confirm_button").assertIsEnabled()

        // Switch crop preset to 9:16 -> target becomes 1080x1920
        composeTestRule.onNodeWithTag("fit_preset_RATIO_9_16").performClick()
        composeTestRule.onNodeWithTag("fit_overlay_mode_2").performClick() // Lock overlay
        composeTestRule.onNodeWithTag("fit_target_LOCK").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("fit_preview_confirm_button").performClick()
        composeTestRule.waitForIdle()

        assertEquals(WallpaperTarget.LOCK, appliedTarget)
        assertEquals(1080, appliedSpec?.targetWidthPx)
        assertEquals(1920, appliedSpec?.targetHeightPx)
        assertEquals(1f, appliedSpec?.zoom ?: 0f, 0.001f)
    }

    @Test
    fun resetButton_restoresExactPhoneDimensions() {
        var appliedSpec: WallpaperCropSpec? = null

        composeTestRule.setContent {
            KromaTheme {
                WallpaperFitPreviewScreen(
                    wallpaper = sampleWallpaper(),
                    screenWidthPx = 1080,
                    screenHeightPx = 2400,
                    isApplying = false,
                    statusMessage = null,
                    isDownloadingOriginal = false,
                    onBack = {},
                    onConfirmApply = { _, spec -> appliedSpec = spec },
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fit_preset_SQUARE_1_1").performClick()
        composeTestRule.onNodeWithTag("fit_preview_reset_button").performClick()
        composeTestRule.onNodeWithTag("fit_preview_confirm_button").performClick()
        composeTestRule.waitForIdle()

        assertEquals(1080, appliedSpec?.targetWidthPx)
        assertEquals(2400, appliedSpec?.targetHeightPx)
    }
}
