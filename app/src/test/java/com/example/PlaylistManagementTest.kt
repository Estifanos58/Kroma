package com.example

import com.example.domain.model.RotationInterval
import com.example.domain.model.RotationPlaylist
import com.example.domain.model.RotationSchedule
import com.example.domain.model.WallpaperTarget
import com.example.domain.policy.RotationLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class PlaylistManagementTest {

    private fun schedule(
        playlistId: String,
        recentAppliedIds: List<String> = emptyList(),
        lastAppliedId: String? = null,
        avoidRecentCount: Int = 2,
    ) = RotationSchedule(
        playlistId = playlistId,
        enabled = true,
        paused = false,
        target = WallpaperTarget.BOTH,
        interval = RotationInterval.DAILY,
        wifiOnlyDownloads = true,
        batterySavingOnly = true,
        chargingOnly = false,
        avoidRecentCount = avoidRecentCount,
        recentAppliedIds = recentAppliedIds,
        lastAppliedId = lastAppliedId,
        lastAppliedAt = 0L,
        nextApproximateRunAt = 0L,
    )

    @Test
    fun sequentialMode_followsManualOrderAndWrapsAround() {
        val playlist = RotationPlaylist(
            id = "p_seq",
            title = "Manual Order",
            isShuffle = false,
            itemIds = listOf("third", "first", "second"),
            excludedIds = emptySet(),
            createdAt = 0L,
        )

        val pick1 = RotationLogic.pickNextItemId(playlist, schedule("p_seq", lastAppliedId = null))
        assertEquals("third", pick1)

        val pick2 = RotationLogic.pickNextItemId(playlist, schedule("p_seq", lastAppliedId = "third"))
        assertEquals("first", pick2)

        val pick3 = RotationLogic.pickNextItemId(playlist, schedule("p_seq", lastAppliedId = "first"))
        assertEquals("second", pick3)

        val wrap = RotationLogic.pickNextItemId(playlist, schedule("p_seq", lastAppliedId = "second"))
        assertEquals("third", wrap)
    }

    @Test
    fun sequentialMode_skipsExcludedItemsAndHandlesEmptyPool() {
        val playlist = RotationPlaylist(
            id = "p_ex",
            title = "Filtered",
            isShuffle = false,
            itemIds = listOf("a", "b", "c"),
            excludedIds = setOf("b"),
            createdAt = 0L,
        )
        assertEquals("c", RotationLogic.pickNextItemId(playlist, schedule("p_ex", lastAppliedId = "a")))

        val allExcluded = playlist.copy(excludedIds = setOf("a", "b", "c"))
        assertNull(RotationLogic.pickNextItemId(allExcluded, schedule("p_ex")))
    }

    @Test
    fun shuffleMode_avoidsRecentItemsUntilPoolExhausted() {
        val playlist = RotationPlaylist(
            id = "p_shuf",
            title = "Shuffle",
            isShuffle = true,
            itemIds = listOf("x", "y", "z"),
            excludedIds = emptySet(),
            createdAt = 0L,
        )
        val picked = RotationLogic.pickNextItemId(
            playlist = playlist,
            schedule = schedule("p_shuf", recentAppliedIds = listOf("x", "y"), avoidRecentCount = 2),
            random = Random(7),
        )
        assertEquals("z", picked)
    }

    @Test
    fun multiplePlaylists_switchIndependentlyWithoutCrossTalk() {
        val morning = RotationPlaylist(
            id = "pl_morning",
            title = "Morning",
            isShuffle = false,
            itemIds = listOf("sun1", "sun2"),
            excludedIds = emptySet(),
            createdAt = 1L,
        )
        val night = RotationPlaylist(
            id = "pl_night",
            title = "Night",
            isShuffle = false,
            itemIds = listOf("moon1", "moon2"),
            excludedIds = emptySet(),
            createdAt = 2L,
        )

        assertEquals("sun2", RotationLogic.pickNextItemId(morning, schedule("pl_morning", lastAppliedId = "sun1")))
        assertEquals("moon1", RotationLogic.pickNextItemId(night, schedule("pl_night", lastAppliedId = null)))
    }

    @Test
    fun overnightScheduleWindow_evaluatesBoundariesAccurately() {
        assertTrue(RotationLogic.isWithinScheduleWindow(20, startHour = 20, endHour = 7))
        assertTrue(RotationLogic.isWithinScheduleWindow(2, startHour = 20, endHour = 7))
        assertFalse(RotationLogic.isWithinScheduleWindow(7, startHour = 20, endHour = 7))
        assertFalse(RotationLogic.isWithinScheduleWindow(15, startHour = 20, endHour = 7))
        assertTrue(RotationLogic.isWithinScheduleWindow(14, startHour = 0, endHour = 24))
    }
}
