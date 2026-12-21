package com.example

import androidx.compose.ui.test.assertIsDisplayed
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
import com.example.feature.rotation.AutoRotationScreen
import com.example.ui.theme.KromaTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AutoRotationScreenUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun autoRotationScreen_showsMissingPlaylistWarningAndSavesOvernightAndAvoidRecent() {
        var savedSchedule: RotationSchedule? = null
        var rotateNowClicked = false

        val playlist = RotationPlaylist(
            id = "pl_amoled",
            title = "AMOLED Night",
            isShuffle = true,
            itemIds = emptyList(),
            excludedIds = emptySet(),
            createdAt = 1L,
        )
        val staleSchedule = RotationSchedule(
            playlistId = "deleted_playlist_id",
            enabled = true,
            paused = false,
            target = WallpaperTarget.BOTH,
            interval = RotationInterval.DAILY,
            wifiOnlyDownloads = true,
            batterySavingOnly = true,
            chargingOnly = false,
            avoidRecentCount = 3,
            recentAppliedIds = emptyList(),
            lastAppliedId = null,
            lastAppliedAt = null,
            nextApproximateRunAt = null,
        )

        composeRule.setContent {
            KromaTheme(themeMode = ThemeMode.AMOLED, dynamicColor = false) {
                AutoRotationScreen(
                    localItems = emptyList(),
                    playlists = listOf(playlist),
                    schedule = staleSchedule,
                    amoledOnly = true,
                    autoFetchAmoled = false,
                    onSetAmoledOnly = {},
                    onSetAutoFetchAmoled = {},
                    onSave = { _, sch -> savedSchedule = sch },
                    onDeletePlaylist = {},
                    onAdvanceNow = { rotateNowClicked = true },
                    onTogglePause = {},
                    onBack = {},
                )
            }
        }

        composeRule.onNodeWithTag("rotation_slot_home").assertIsDisplayed()
        composeRule.onNodeWithTag("home_rotate_now_button").performScrollTo().performClick()
        assertTrue(rotateNowClicked)

        composeRule.onNodeWithTag("auto_rotation_screen")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("auto_rotation_missing_playlist_warning"))
        composeRule.onNodeWithTag("auto_rotation_missing_playlist_warning").assertIsDisplayed()

        composeRule.onNodeWithTag("auto_rotation_screen")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("auto_rotation_window_22_7"))
        composeRule.onNodeWithTag("auto_rotation_window_22_7").performClick()
        composeRule.onNodeWithText("Overnight window: 22:00 → 07:00 next morning.").assertIsDisplayed()

        composeRule.onNodeWithTag("auto_rotation_screen")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("avoid_recent_inc"))
        composeRule.onNodeWithTag("avoid_recent_inc").performClick()

        composeRule.onNodeWithTag("auto_rotation_screen")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("auto_rotation_save_button"))
        composeRule.onNodeWithTag("auto_rotation_save_button").performClick()

        assertEquals(22, savedSchedule?.scheduleWindowStartHour)
        assertEquals(7, savedSchedule?.scheduleWindowEndHour)
        assertEquals(4, savedSchedule?.avoidRecentCount)
        assertEquals("pl_amoled", savedSchedule?.playlistId)
    }
}
