package com.example

import com.example.core.network.ProviderCircuitBreaker
import com.example.domain.model.LicenseInfo
import com.example.domain.model.MediaType
import com.example.domain.model.RotationInterval
import com.example.domain.model.RotationPlaylist
import com.example.domain.model.RotationSchedule
import com.example.domain.model.SortOption
import com.example.domain.model.UploadQuotaStatus
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperOrientation
import com.example.domain.model.WallpaperQuery
import com.example.domain.model.WallpaperTarget
import com.example.domain.policy.DiscoveryLogic
import com.example.domain.policy.LicensePolicy
import com.example.domain.policy.MediaPolicy
import com.example.domain.policy.RotationLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone
import kotlin.random.Random

class KromaDomainPolicyTest {

    @Test
    fun `license allow-list accepts PD CC0 BY and BY-SA`() {
        assertEquals("cc0", LicensePolicy.evaluate("cc0")?.licenseId)
        assertEquals("pdm", LicensePolicy.evaluate("pdm")?.licenseId)
        assertEquals("by", LicensePolicy.evaluate("by", creator = "Alice", title = "Peak")?.licenseId)
        val bySa = LicensePolicy.evaluate("by-sa", rawName = "CC BY-SA 4.0")
        assertNotNull(bySa)
        assertTrue(bySa!!.isShareAlike)
        assertTrue(bySa.isAttributionRequired)
    }

    @Test
    fun `license allow-list rejects NC ND and unknown licenses`() {
        assertNull(LicensePolicy.evaluate("by-nc"))
        assertNull(LicensePolicy.evaluate("by-nc-sa"))
        assertNull(LicensePolicy.evaluate("by-nd"))
        assertNull(LicensePolicy.evaluate("all rights reserved"))
        assertNull(LicensePolicy.evaluate(""))
        assertNull(LicensePolicy.evaluate(null))
    }

    @Test
    fun `safe URL check blocks javascript and data schemes`() {
        assertTrue(LicensePolicy.isSafeHttpUrl("https://images.nasa.gov/details/123"))
        assertFalse(LicensePolicy.isSafeHttpUrl("javascript:alert(1)"))
        assertFalse(LicensePolicy.isSafeHttpUrl("data:image/png;base64,abc"))
        assertFalse(LicensePolicy.isSafeHttpUrl("file:///etc/passwd"))
    }

    @Test
    fun `daily wallpaper selection is deterministic for same date`() {
        val sample = (1..10).map { dummyWallpaper("id_$it") }
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            set(2026, Calendar.DECEMBER, 21, 10, 0, 0)
        }
        val first = DiscoveryLogic.selectWallpaperOfTheDay(sample, cal)
        val second = DiscoveryLogic.selectWallpaperOfTheDay(sample, cal)
        assertEquals(first?.id, second?.id)
    }

    @Test
    fun `filterAndSort filters by media type and text`() {
        val items = listOf(
            dummyWallpaper("1", title = "Alpine Night", type = MediaType.IMAGE),
            dummyWallpaper("2", title = "Nebula Loop", type = MediaType.VIDEO),
        )
        val res = DiscoveryLogic.filterAndSort(
            items,
            WallpaperQuery(text = "nebula", mediaType = MediaType.VIDEO, sort = SortOption.NEWEST),
        )
        assertEquals(1, res.size)
        assertEquals("2", res.first().id)
    }

    @Test
    fun `rotation shuffle avoids recently applied items and exclusions`() {
        val playlist = RotationPlaylist(
            id = "p1",
            title = "Test",
            isShuffle = true,
            itemIds = listOf("a", "b", "c", "d"),
            excludedIds = setOf("d"),
            createdAt = 0L,
        )
        val schedule = RotationSchedule(
            playlistId = "p1",
            enabled = true,
            paused = false,
            target = WallpaperTarget.BOTH,
            interval = RotationInterval.SIX_HOURS,
            wifiOnlyDownloads = true,
            batterySavingOnly = true,
            chargingOnly = false,
            avoidRecentCount = 2,
            recentAppliedIds = listOf("a", "b"),
            lastAppliedId = "b",
            lastAppliedAt = 0L,
            nextApproximateRunAt = 0L,
        )
        val picked = RotationLogic.pickNextItemId(playlist, schedule, Random(42))
        assertEquals("c", picked)
    }

    @Test
    fun `quiet hours handles overnight wraparound`() {
        assertTrue(RotationLogic.isInQuietHours(23, startHour = 22, endHour = 7))
        assertTrue(RotationLogic.isInQuietHours(3, startHour = 22, endHour = 7))
        assertFalse(RotationLogic.isInQuietHours(12, startHour = 22, endHour = 7))
        assertFalse(RotationLogic.isInQuietHours(7, startHour = 22, endHour = 7))
    }

    @Test
    fun `upload validation enforces size mime terms rights and quota`() {
        val disabled = MediaPolicy.validateCommunityUpload(
            MediaType.IMAGE, "image/jpeg", 1024, 800, 600, 0, "Sky", true, true,
            UploadQuotaStatus(isEnabled = false),
        )
        assertFalse(disabled.isValid)

        val oversized = MediaPolicy.validateCommunityUpload(
            MediaType.IMAGE, "image/jpeg", 25L * 1024 * 1024, 1920, 1080, 0, "Sky", true, true,
            UploadQuotaStatus(isEnabled = true),
        )
        assertFalse(oversized.isValid)

        val ok = MediaPolicy.validateCommunityUpload(
            MediaType.IMAGE, "image/webp", 2L * 1024 * 1024, 1920, 1080, 0, "Aurora", true, true,
            UploadQuotaStatus(isEnabled = true),
        )
        assertTrue(ok.isValid)
    }

    @Test
    fun `circuit breaker opens on rate limit and resets on success`() {
        val cb = ProviderCircuitBreaker(failureThreshold = 3, baseCooldownMs = 1_000L)
        assertTrue(cb.isAllowed("openverse", nowMs = 0L))
        cb.recordFailure("openverse", isRateLimit = true, nowMs = 100L)
        assertFalse(cb.isAllowed("openverse", nowMs = 200L))
        cb.recordSuccess("openverse")
        assertTrue(cb.isAllowed("openverse", nowMs = 200L))
    }

    @Test
    fun `amoled candidate check matches dark colors categories keywords and rejects bright or video items`() {
        val darkHex = dummyWallpaper("d1", title = "Minimal Ridge").copy(dominantColor = "#050608")
        val byCat = dummyWallpaper("d2", title = "Horizon").copy(categoryIds = listOf("dark_amoled"))
        val byKeyword = dummyWallpaper("d3", title = "Obsidian Night Sky")
        val bright = dummyWallpaper("b1", title = "Sunny Beach Day").copy(dominantColor = "#F0F4F8")
        val video = dummyWallpaper("v1", title = "AMOLED Nebula", type = MediaType.VIDEO).copy(categoryIds = listOf("dark_amoled"))

        assertTrue(RotationLogic.isAmoledCandidate(darkHex))
        assertTrue(RotationLogic.isAmoledCandidate(byCat))
        assertTrue(RotationLogic.isAmoledCandidate(byKeyword))
        assertFalse(RotationLogic.isAmoledCandidate(bright))
        assertFalse(RotationLogic.isAmoledCandidate(video))
        assertEquals(0.0, RotationLogic.parseRelativeLuminance("#000000")!!, 0.001)
        assertEquals(1.0, RotationLogic.parseRelativeLuminance("#FFFFFF")!!, 0.001)
        assertTrue(RotationLogic.parseRelativeLuminance("#020")!! < 0.05)
        assertTrue(RotationLogic.parseRelativeLuminance("#0A0")!! > 0.20)
        assertNull(RotationLogic.parseRelativeLuminance("not-a-color"))
    }

    @Test
    fun `effective pool respects amoledOnly exclusions and falls back when playlist is empty`() {
        val amoled1 = dummyWallpaper("a1", title = "AMOLED Void").copy(dominantColor = "#000000")
        val amoled2 = dummyWallpaper("a2", title = "Midnight Dunes").copy(categoryIds = listOf("dark_amoled"))
        val bright = dummyWallpaper("b1", title = "Bright Meadow").copy(dominantColor = "#EAEAEA")
        val video = dummyWallpaper("v1", title = "Dark Loop", type = MediaType.VIDEO).copy(categoryIds = listOf("dark_amoled"))

        val playlist = RotationPlaylist(
            id = "p1",
            title = "AMOLED",
            isShuffle = false,
            itemIds = listOf("bright", "a2", "a1"),
            excludedIds = setOf("a2"),
            createdAt = 0L,
        )
        val filtered = RotationLogic.buildEffectivePool(playlist, listOf(amoled1, amoled2, bright, video), amoledOnly = true)
        assertEquals(listOf("a1"), filtered)

        val fallback = RotationLogic.buildEffectivePool(null, listOf(amoled1, amoled2, bright, video), amoledOnly = true)
        assertEquals(listOf("a1", "a2"), fallback)

        val allowAll = RotationLogic.buildEffectivePool(null, listOf(amoled1, amoled2, bright, video), amoledOnly = false)
        assertEquals(listOf("a1", "a2", "b1"), allowAll)
    }

    @Test
    fun `schedule window and next run calculation support hourly daily and overnight windows`() {
        val utc = TimeZone.getTimeZone("UTC")
        val startMs = Calendar.getInstance(utc).apply {
            set(2026, Calendar.DECEMBER, 21, 10, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val nextHour = RotationLogic.calculateNextRunAt(startMs, RotationInterval.ONE_HOUR, timeZone = utc)
        assertEquals(startMs + 3_600_000L, nextHour)

        val nextDay = RotationLogic.calculateNextRunAt(startMs, RotationInterval.DAILY, timeZone = utc)
        assertEquals(startMs + 86_400_000L, nextDay)

        val eveningMs = Calendar.getInstance(utc).apply {
            set(2026, Calendar.DECEMBER, 21, 21, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val clampedMorning = RotationLogic.calculateNextRunAt(
            eveningMs,
            RotationInterval.ONE_HOUR,
            windowStartHour = 8,
            windowEndHour = 22,
            timeZone = utc,
        )
        val expectedMorning = Calendar.getInstance(utc).apply {
            set(2026, Calendar.DECEMBER, 22, 8, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        assertEquals(expectedMorning, clampedMorning)

        assertTrue(RotationLogic.isWithinScheduleWindow(23, startHour = 22, endHour = 6))
        assertTrue(RotationLogic.isWithinScheduleWindow(3, startHour = 22, endHour = 6))
        assertFalse(RotationLogic.isWithinScheduleWindow(12, startHour = 22, endHour = 6))
    }

    private fun dummyWallpaper(
        id: String,
        title: String = "Title $id",
        type: MediaType = MediaType.IMAGE,
    ) = Wallpaper(
        id = id,
        providerId = "openverse",
        providerItemId = id,
        mediaType = type,
        title = title,
        previewUri = "https://example.org/$id.jpg",
        thumbnailUri = "https://example.org/$id-thumb.jpg",
        downloadUri = "https://example.org/$id.jpg",
        license = LicenseInfo("cc0", "CC0", "https://creativecommons.org/publicdomain/zero/1.0/", "", "", true, true, true, false, false, false),
        orientation = WallpaperOrientation.PORTRAIT,
    )
}
