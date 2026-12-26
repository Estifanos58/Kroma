package com.example

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.domain.model.LicenseInfo
import com.example.domain.model.MediaType
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperOrientation
import com.example.domain.model.WallpaperTarget
import com.example.domain.policy.OriginalBorderMode
import com.example.domain.policy.WallpaperCropSpec
import com.example.feature.detail.WallpaperFitPreviewScreen
import com.example.ui.theme.KromaTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WallpaperFitPreviewUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun sampleWallpaper(localPath: String? = null) = Wallpaper(
        id = "test:1",
        providerId = "nasa",
        providerItemId = "1",
        mediaType = MediaType.IMAGE,
        title = "Carina Nebula",
        previewUri = "https://example.org/thumb.jpg",
        thumbnailUri = "https://example.org/thumb.jpg",
        downloadUri = "https://example.org/full.jpg",
        localFilePath = localPath,
        width = 2160,
        height = 4800,
        license = LicenseInfo("pdm", "NASA Public Domain", "", "", "", true, true, true, true, false, false),
        orientation = WallpaperOrientation.PORTRAIT,
    )

    private fun withTempCanonicalImage(block: (File) -> Unit) {
        val file = File.createTempFile("kroma_preview_canonical_", ".jpg")
        try {
            val bmp = Bitmap.createBitmap(200, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }
            FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            bmp.recycle()
            block(file)
        } finally {
            file.delete()
        }
    }

    @Test
    fun confirmButton_disabledWhileDownloadingCanonicalOriginal_andShowsThumbnail() {
        composeTestRule.setContent {
            KromaTheme {
                WallpaperFitPreviewScreen(
                    wallpaper = sampleWallpaper(localPath = null),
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
        composeTestRule.onNodeWithTag("fit_preview_loading_thumbnail").assertIsDisplayed()
        composeTestRule.onNodeWithTag("fit_preview_confirm_button").assertIsNotEnabled()
        composeTestRule.onNodeWithText("Preparing Original Image…").assertIsDisplayed()
    }

    @Test
    fun failedDownload_disablesConfirmAndShowsRetryWithoutThumbnailFallback() {
        var retried = false
        composeTestRule.setContent {
            KromaTheme {
                WallpaperFitPreviewScreen(
                    wallpaper = sampleWallpaper(localPath = null),
                    screenWidthPx = 1080,
                    screenHeightPx = 2400,
                    isApplying = false,
                    statusMessage = "HTTP 503",
                    isDownloadingOriginal = false,
                    downloadError = "Download failed (HTTP 503)",
                    onRetryDownload = { retried = true },
                    onBack = {},
                    onConfirmApply = { _, _ -> },
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fit_preview_confirm_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("fit_preview_error_state").assertIsDisplayed()
        composeTestRule.onNodeWithTag("fit_preview_retry_button").assertIsDisplayed().performClick()
        assertTrue(retried)
    }

    @Test
    fun adjustModePresetTargetOverlayAndConfirm_emitExactCropSpecWhenCanonicalFileExists() {
        var appliedTarget: WallpaperTarget? = null
        var appliedSpec: WallpaperCropSpec? = null

        withTempCanonicalImage { canonicalFile ->
            composeTestRule.setContent {
                KromaTheme {
                    WallpaperFitPreviewScreen(
                        wallpaper = sampleWallpaper(localPath = canonicalFile.absolutePath),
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

            composeTestRule.onNodeWithTag("fit_mode_ADJUST").performClick()
            composeTestRule.onNodeWithTag("fit_preset_RATIO_9_16").performClick()
            composeTestRule.onNodeWithTag("fit_target_LOCK").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("preview_overlay_lock").assertIsDisplayed()

            composeTestRule.onNodeWithTag("fit_preview_confirm_button").performClick()
            composeTestRule.waitForIdle()
        }

        assertEquals(WallpaperTarget.LOCK, appliedTarget)
        assertEquals(false, appliedSpec?.preserveOriginal)
        assertEquals(1080, appliedSpec?.targetWidthPx)
        assertEquals(1920, appliedSpec?.targetHeightPx)
        assertEquals(1f, appliedSpec?.zoom ?: 0f, 0.001f)
    }

    @Test
    fun defaultFillModeAndReset_fillScreenWithoutAddedFiller_andFitShowsUncroppedOriginal() {
        var initialSpec: WallpaperCropSpec? = null
        var fitSpec: WallpaperCropSpec? = null
        var afterResetSpec: WallpaperCropSpec? = null

        withTempCanonicalImage { canonicalFile ->
            composeTestRule.setContent {
                KromaTheme {
                    WallpaperFitPreviewScreen(
                        wallpaper = sampleWallpaper(localPath = canonicalFile.absolutePath),
                        screenWidthPx = 1080,
                        screenHeightPx = 2400,
                        isApplying = false,
                        statusMessage = null,
                        isDownloadingOriginal = false,
                        onBack = {},
                        onConfirmApply = { _, spec ->
                            when {
                                initialSpec == null -> initialSpec = spec
                                fitSpec == null -> fitSpec = spec
                                else -> afterResetSpec = spec
                            }
                        },
                    )
                }
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("fit_preview_confirm_button").performClick()
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag("fit_mode_FIT").performClick()
            composeTestRule.onNodeWithTag("fit_border_BLUR").assertDoesNotExist()
            composeTestRule.onNodeWithTag("fit_border_COLOR").assertDoesNotExist()
            composeTestRule.onNodeWithTag("fit_preview_confirm_button").performClick()
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag("fit_mode_ADJUST").performClick()
            composeTestRule.onNodeWithTag("fit_preset_SQUARE_1_1").performClick()
            composeTestRule.onNodeWithTag("fit_preview_reset_button").performClick()
            composeTestRule.onNodeWithTag("fit_preview_confirm_button").performClick()
            composeTestRule.waitForIdle()
        }

        assertEquals(false, initialSpec?.preserveOriginal)
        assertEquals(1080, initialSpec?.targetWidthPx)
        assertEquals(2400, initialSpec?.targetHeightPx)

        assertTrue(fitSpec?.isUncroppedOriginal == true)
        assertEquals(OriginalBorderMode.BLACK, fitSpec?.borderMode)
        assertEquals(1080, fitSpec?.targetWidthPx)
        assertEquals(2400, fitSpec?.targetHeightPx)

        assertEquals(false, afterResetSpec?.preserveOriginal)
        assertEquals(1080, afterResetSpec?.targetWidthPx)
        assertEquals(2400, afterResetSpec?.targetHeightPx)
    }

    @Test
    fun explicitFillMode_switchesToPhoneScreenCropDimensions() {
        var appliedSpec: WallpaperCropSpec? = null

        withTempCanonicalImage { canonicalFile ->
            composeTestRule.setContent {
                KromaTheme {
                    WallpaperFitPreviewScreen(
                        wallpaper = sampleWallpaper(localPath = canonicalFile.absolutePath),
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
            composeTestRule.onNodeWithTag("fit_mode_FILL").performClick()
            composeTestRule.onNodeWithTag("fit_preview_confirm_button").performClick()
            composeTestRule.waitForIdle()
        }

        assertEquals(false, appliedSpec?.preserveOriginal)
        assertEquals(1080, appliedSpec?.targetWidthPx)
        assertEquals(2400, appliedSpec?.targetHeightPx)
    }

    @Test
    fun stateSurvivesScreenRotation_viaStateRestorationTester() {
        val restorationTester = StateRestorationTester(composeTestRule)
        var appliedTarget: WallpaperTarget? = null
        var appliedSpec: WallpaperCropSpec? = null

        withTempCanonicalImage { canonicalFile ->
            restorationTester.setContent {
                KromaTheme {
                    WallpaperFitPreviewScreen(
                        wallpaper = sampleWallpaper(localPath = canonicalFile.absolutePath),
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
            composeTestRule.onNodeWithTag("fit_mode_FIT").performClick()
            composeTestRule.onNodeWithTag("fit_border_COLOR").assertDoesNotExist()
            composeTestRule.onNodeWithTag("fit_border_BLUR").assertDoesNotExist()
            composeTestRule.onNodeWithTag("fit_target_LOCK").performClick()
            composeTestRule.waitForIdle()

            // Simulate configuration change / rotation
            restorationTester.emulateSavedInstanceStateRestore()
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag("fit_preview_confirm_button").performClick()
            composeTestRule.waitForIdle()
        }

        assertEquals(WallpaperTarget.LOCK, appliedTarget)
        assertEquals(OriginalBorderMode.BLACK, appliedSpec?.borderMode)
        assertTrue(appliedSpec?.isUncroppedOriginal == true)
    }

    @Test
    @Config(sdk = [36], qualifiers = "w411dp-h915dp-xhdpi")
    fun realisticPhoneFrame_staysDisplayedAcrossFitFillAndAdjustModes() {
        var appliedSpec: WallpaperCropSpec? = null

        withTempCanonicalImage { canonicalFile ->
            composeTestRule.setContent {
                KromaTheme {
                    WallpaperFitPreviewScreen(
                        wallpaper = sampleWallpaper(localPath = canonicalFile.absolutePath),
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
            composeTestRule.onNodeWithTag("realistic_phone_frame").assertIsDisplayed()
            composeTestRule.onNodeWithTag("phone_frame_camera_cutout").assertIsDisplayed()
            composeTestRule.onNodeWithTag("fit_preview_viewport").assertIsDisplayed()

            composeTestRule.onNodeWithTag("fit_mode_FILL").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("realistic_phone_frame").assertIsDisplayed()
            composeTestRule.onNodeWithTag("phone_frame_camera_cutout").assertIsDisplayed()

            composeTestRule.onNodeWithTag("fit_mode_ADJUST").performClick()
            composeTestRule.onNodeWithTag("fit_preset_RATIO_9_16").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("realistic_phone_frame").assertIsDisplayed()

            composeTestRule.onNodeWithTag("fit_mode_FIT").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("realistic_phone_frame").assertIsDisplayed()
            composeTestRule.onNodeWithTag("fit_preview_confirm_button").performClick()
            composeTestRule.waitForIdle()
        }

        assertTrue(appliedSpec?.isUncroppedOriginal == true)
        assertEquals(1080, appliedSpec?.targetWidthPx)
        assertEquals(2400, appliedSpec?.targetHeightPx)
    }

    @Test
    @Config(sdk = [36], qualifiers = "w411dp-h915dp-xhdpi")
    fun unifiedTargetSelector_switchesLiveOverlayAndSupportsCleanToggle() {
        withTempCanonicalImage { canonicalFile ->
            composeTestRule.setContent {
                KromaTheme {
                    WallpaperFitPreviewScreen(
                        wallpaper = sampleWallpaper(localPath = canonicalFile.absolutePath),
                        screenWidthPx = 1080,
                        screenHeightPx = 2400,
                        isApplying = false,
                        statusMessage = null,
                        isDownloadingOriginal = false,
                        onBack = {},
                        onConfirmApply = { _, _ -> },
                    )
                }
            }
            composeTestRule.waitForIdle()
            // Default Both shows Home overlay
            composeTestRule.onNodeWithTag("preview_overlay_home").assertIsDisplayed()

            // Selecting Lock automatically displays Lock overlay
            composeTestRule.onNodeWithTag("fit_target_LOCK").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("preview_overlay_lock").assertIsDisplayed()

            // Hiding overlay gives a clean wallpaper preview
            composeTestRule.onNodeWithTag("fit_overlay_toggle").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("preview_overlay_lock").assertDoesNotExist()

            // Selecting Home automatically re-enables overlay and shows Home screen
            composeTestRule.onNodeWithTag("fit_target_HOME").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("preview_overlay_home").assertIsDisplayed()
        }
    }
}
