package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import com.example.domain.model.RotationInterval
import com.example.domain.model.RotationPlaylist
import com.example.domain.model.RotationSchedule
import com.example.domain.model.ThemeMode
import com.example.domain.model.WallpaperTarget
import com.example.feature.library.LibraryScreen
import com.example.feature.rotation.AutoRotationScreen
import com.example.ui.theme.KromaTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LibraryAndPlaylistUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun collectionsTab_showsBackupAndRestoreButtonsAndRoutesToAutoRotation() {
        var autoRotationOpened = false
        composeTestRule.setContent {
            KromaTheme {
                LibraryScreen(
                    favorites = emptyList(),
                    downloads = emptyList(),
                    localMedia = emptyList(),
                    collections = emptyList(),
                    recentlyViewed = emptyList(),
                    recentlyApplied = emptyList(),
                    favoriteIds = emptySet(),
                    onImportUris = {},
                    onWallpaperClick = {},
                    onToggleFavorite = {},
                    onRemoveDownload = {},
                    onDeleteLocalMedia = {},
                    onCreateCollection = { _, _ -> },
                    onDeleteCollection = {},
                    onExportCollectionsToUri = {},
                    onRestoreCollectionsFromUri = {},
                    onOpenAutoRotation = { autoRotationOpened = true },
                )
            }
        }
        composeTestRule.waitForIdle()
        // Consolidated Library has 5 tabs (no legacy tab 5 Auto Changer)
        composeTestRule.onNodeWithTag("library_tab_5").assertDoesNotExist()
        composeTestRule.onNodeWithTag("library_open_auto_rotation_button").assertIsDisplayed().performClick()
        assertTrue(autoRotationOpened)

        composeTestRule.onNodeWithTag("library_tab_3").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("export_backup_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("restore_backup_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("create_collection_button").assertIsDisplayed()
    }

    @Test
    fun autoRotationScreen_switchesPlaylistModeToSequentialAndSaves() {
        var savedPlaylist: RotationPlaylist? = null
        val playlist = RotationPlaylist(
            id = "pl_1",
            title = "Night OLED",
            isShuffle = true,
            itemIds = listOf("a", "b"),
            excludedIds = emptySet(),
            createdAt = 0L,
        )
        val schedule = RotationSchedule(
            playlistId = "pl_1",
            enabled = true,
            paused = false,
            target = WallpaperTarget.HOME,
            interval = RotationInterval.DAILY,
            wifiOnlyDownloads = true,
            batterySavingOnly = true,
            chargingOnly = false,
            avoidRecentCount = 1,
            recentAppliedIds = emptyList(),
            lastAppliedId = null,
            lastAppliedAt = null,
            nextApproximateRunAt = null,
        )

        composeTestRule.setContent {
            KromaTheme(themeMode = ThemeMode.AMOLED, dynamicColor = false) {
                AutoRotationScreen(
                    localItems = emptyList(),
                    playlists = listOf(playlist),
                    schedule = schedule,
                    amoledOnly = true,
                    autoFetchAmoled = false,
                    onSetAmoledOnly = {},
                    onSetAutoFetchAmoled = {},
                    onSave = { pl, _ -> savedPlaylist = pl },
                    onDeletePlaylist = {},
                    onAdvanceNow = {},
                    onTogglePause = {},
                    onBack = {},
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auto_rotation_screen")
            .performScrollToNode(hasTestTag("auto_rotation_mode_sequential"))
        composeTestRule.onNodeWithText("Night OLED").assertIsDisplayed()
        composeTestRule.onNodeWithTag("auto_rotation_mode_sequential").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auto_rotation_mode_sequential").assertIsSelected()
        composeTestRule.onNodeWithTag("auto_rotation_screen")
            .performScrollToNode(hasTestTag("auto_rotation_save_button"))
        composeTestRule.onNodeWithTag("auto_rotation_save_button").performClick()
        composeTestRule.waitForIdle()

        assertNotNull(savedPlaylist)
        assertFalse(savedPlaylist!!.isShuffle)
    }
}
