package com.example

import android.graphics.Bitmap
import android.graphics.Color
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
    fun confirmButton_disabledWhileDownloadingCanonicalOriginal() {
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
    fun presetTargetOverlayAndConfirm_emitExactCropSpecWhenCanonicalFileExists() {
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

            composeTestRule.onNodeWithTag("fit_preset_RATIO_9_16").performClick()
            composeTestRule.onNodeWithTag("fit_overlay_mode_2").performClick()
            composeTestRule.onNodeWithTag("fit_target_LOCK").performClick()
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag("fit_preview_confirm_button").performClick()
            composeTestRule.waitForIdle()
        }

        assertEquals(WallpaperTarget.LOCK, appliedTarget)
        assertEquals(1080, appliedSpec?.targetWidthPx)
        assertEquals(1920, appliedSpec?.targetHeightPx)
        assertEquals(1f, appliedSpec?.zoom ?: 0f, 0.001f)
    }

    @Test
    fun defaultModeAndReset_preserveOriginalCanonicalDimensionsWithoutCropping() {
        var initialSpec: WallpaperCropSpec? = null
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
                            if (initialSpec == null) initialSpec = spec else afterResetSpec = spec
                        },
                    )
                }
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("fit_preview_confirm_button").performClick()
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag("fit_preset_SQUARE_1_1").performClick()
            composeTestRule.onNodeWithTag("fit_preview_reset_button").performClick()
            composeTestRule.onNodeWithTag("fit_preview_confirm_button").performClick()
            composeTestRule.waitForIdle()
        }

        assertTrue(initialSpec?.isUncroppedOriginal == true)
        assertEquals(200, initialSpec?.targetWidthPx)
        assertEquals(400, initialSpec?.targetHeightPx)

        assertTrue(afterResetSpec?.isUncroppedOriginal == true)
        assertEquals(200, afterResetSpec?.targetWidthPx)
        assertEquals(400, afterResetSpec?.targetHeightPx)
    }

    @Test
    fun explicitExactPreset_switchesToPhoneScreenCropDimensions() {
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
            composeTestRule.onNodeWithTag("fit_preset_EXACT_PHONE").performClick()
            composeTestRule.onNodeWithTag("fit_preview_confirm_button").performClick()
            composeTestRule.waitForIdle()
        }

        assertEquals(false, appliedSpec?.preserveOriginal)
        assertEquals(1080, appliedSpec?.targetWidthPx)
        assertEquals(2400, appliedSpec?.targetHeightPx)
    }
}
