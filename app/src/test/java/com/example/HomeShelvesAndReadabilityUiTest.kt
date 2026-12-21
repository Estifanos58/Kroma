package com.example

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.example.domain.model.LicenseInfo
import com.example.domain.model.MediaType
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperCategory
import com.example.domain.model.WallpaperOrientation
import com.example.domain.policy.DominantColorBucket
import com.example.feature.detail.WallpaperFitPreviewScreen
import com.example.feature.home.HomeScreen
import com.example.ui.theme.KromaTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HomeShelvesAndReadabilityUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun sampleWallpaper(id: String, title: String, localPath: String? = null) = Wallpaper(
        id = id,
        providerId = "nasa",
        providerItemId = id,
        mediaType = MediaType.IMAGE,
        title = title,
        previewUri = "https://example.org/$id.jpg",
        thumbnailUri = "https://example.org/$id-t.jpg",
        downloadUri = "https://example.org/$id.jpg",
        localFilePath = localPath,
        width = 1080,
        height = 2400,
        license = LicenseInfo("pdm", "NASA Public Domain", "", "", "", true, true, true, true, false, false),
        orientation = WallpaperOrientation.PORTRAIT,
        categoryIds = listOf("space"),
        dominantColor = "#10B981",
    )

    @Test
    fun homeScreen_rendersHeroCarouselMoodShelfAndColorShelfCallbacks() {
        var clickedCategory: WallpaperCategory? = null
        var clickedColor: DominantColorBucket? = null
        val daily = sampleWallpaper("daily1", "Emerald Nebula")
        val feat = listOf(
            sampleWallpaper("feat1", "Obsidian Peak"),
            sampleWallpaper("feat2", "Lunar Horizon"),
        )

        composeTestRule.setContent {
            KromaTheme {
                HomeScreen(
                    dailyWallpaper = daily,
                    featured = feat,
                    latest = emptyList(),
                    spaceFeed = emptyList(),
                    isLoading = false,
                    issues = emptyList(),
                    favoriteIds = emptySet(),
                    onRefresh = {},
                    onRandomClick = {},
                    onCommunityClick = {},
                    onCategoryClick = { clickedCategory = it },
                    onColorClick = { clickedColor = it },
                    onWallpaperClick = {},
                    onPreviewAndSet = {},
                    onToggleFavorite = {},
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("home_hero_carousel").assertIsDisplayed()
        composeTestRule.onNodeWithTag("home_feed_list").performScrollToNode(hasTestTag("home_mood_shelf"))
        composeTestRule.onNodeWithTag("mood_card_midnight").performClick()
        assertEquals("dark_amoled", clickedCategory?.id)

        composeTestRule.onNodeWithTag("home_feed_list").performScrollToNode(hasTestTag("home_color_shelf"))
        composeTestRule.onNodeWithTag("home_color_shelf").performScrollToNode(hasTestTag("color_shelf_emerald"))
        composeTestRule.onNodeWithTag("color_shelf_emerald").performClick()
        assertEquals(DominantColorBucket.EMERALD, clickedColor)
    }

    @Test
    fun fitPreview_tuneButtonRevealsDimAndBlurSliders() {
        val file = File.createTempFile("kroma_tune_preview_", ".jpg")
        try {
            val bmp = Bitmap.createBitmap(200, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.DKGRAY) }
            FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            bmp.recycle()

            composeTestRule.setContent {
                KromaTheme {
                    WallpaperFitPreviewScreen(
                        wallpaper = sampleWallpaper("tune1", "Dark Ridge", localPath = file.absolutePath),
                        screenWidthPx = 1080,
                        screenHeightPx = 2400,
                        isApplying = false,
                        statusMessage = null,
                        onBack = {},
                        onConfirmApply = { _, _ -> },
                    )
                }
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("fit_readability_toggle").assertIsDisplayed().performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("fit_dim_slider").assertIsDisplayed()
            composeTestRule.onNodeWithTag("fit_blur_slider").assertIsDisplayed()
        } finally {
            file.delete()
        }
    }
}
