package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.example.domain.model.RotationInterval
import com.example.domain.model.RotationPlaylist
import com.example.domain.model.RotationSchedule
import com.example.domain.model.WallpaperTarget
import com.example.feature.library.LibraryScreen
import com.example.ui.theme.KromaTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
    fun collectionsTab_showsBackupAndRestoreButtons() {
        composeTestRule.setContent {
            KromaTheme {
                LibraryScreen(
                    favorites = emptyList(),
                    downloads = emptyList(),
                    downloadedWallpapers = emptyList(),
                    localMedia = emptyList(),
                    collections = emptyList(),
                    recentlyViewed = emptyList(),
                    recentlyApplied = emptyList(),
                    playlists = emptyList(),
                    schedule = null,
                    rotationAmoledOnly = true,
                    rotationAutoFetchAmoled = false,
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
                    onSavePlaylistAndSchedule = { _, _ -> },
                    onDeletePlaylist = {},
                    onSetRotationAmoledOnly = {},
                    onSetRotationAutoFetchAmoled = {},
                    onAdvanceRotationNow = {},
                    onToggleRotationPause = {},
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("library_tab_3").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("export_backup_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("restore_backup_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("create_collection_button").assertIsDisplayed()
    }

    @Test
    fun autoChangerTab_switchesPlaylistModeToSequentialAndSaves() {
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
            target = WallpaperTarget.BOTH,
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
            KromaTheme {
                LibraryScreen(
                    favorites = emptyList(),
                    downloads = emptyList(),
                    downloadedWallpapers = emptyList(),
                    localMedia = emptyList(),
                    collections = emptyList(),
                    recentlyViewed = emptyList(),
                    recentlyApplied = emptyList(),
                    playlists = listOf(playlist),
                    schedule = schedule,
                    rotationAmoledOnly = true,
                    rotationAutoFetchAmoled = false,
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
                    onSavePlaylistAndSchedule = { pl, _ -> savedPlaylist = pl },
                    onDeletePlaylist = {},
                    onSetRotationAmoledOnly = {},
                    onSetRotationAutoFetchAmoled = {},
                    onAdvanceRotationNow = {},
                    onToggleRotationPause = {},
                    initialTab = 5,
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Night OLED").assertIsDisplayed()
        composeTestRule.onNodeWithTag("auto_changer_list")
            .performScrollToNode(hasTestTag("playlist_mode_sequential"))
        composeTestRule.onNodeWithTag("playlist_mode_sequential").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("playlist_mode_sequential").assertIsSelected()
        composeTestRule.onNodeWithTag("auto_changer_list")
            .performScrollToNode(hasTestTag("save_schedule_button"))
        composeTestRule.onNodeWithTag("save_schedule_button").performClick()
        composeTestRule.waitForIdle()

        assertNotNull(savedPlaylist)
        assertFalse(savedPlaylist!!.isShuffle)
    }
}
