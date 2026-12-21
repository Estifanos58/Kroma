package com.example

import androidx.work.NetworkType
import com.example.domain.model.AppSettings
import com.example.domain.model.LicenseInfo
import com.example.domain.model.MediaType
import com.example.domain.model.RotationInterval
import com.example.domain.model.RotationPlaylist
import com.example.domain.model.RotationSchedule
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperOrientation
import com.example.domain.model.WallpaperTarget
import com.example.platform.scheduling.RotationDependencies
import com.example.platform.scheduling.RotationExecutionOutcome
import com.example.platform.scheduling.RotationExecutor
import com.example.platform.scheduling.RotationScheduler
import com.example.platform.wallpaper.ApplyWallpaperResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RotationWorkerTest {

    private val utc = TimeZone.getTimeZone("UTC")
    private val noonMs = Calendar.getInstance(utc).apply {
        set(2026, Calendar.DECEMBER, 21, 12, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    @Test
    fun `buildPeriodicRequest configures daily and hourly WorkManager intervals and constraints`() {
        val dailySchedule = sampleSchedule(interval = RotationInterval.DAILY, batterySavingOnly = true, chargingOnly = false)
        val dailyReq = RotationScheduler.buildPeriodicRequest(dailySchedule)
        assertEquals(86_400_000L, dailyReq.workSpec.intervalDuration)
        assertEquals(NetworkType.NOT_REQUIRED, dailyReq.workSpec.constraints.requiredNetworkType)
        assertTrue(dailyReq.workSpec.constraints.requiresBatteryNotLow())
        assertFalse(dailyReq.workSpec.constraints.requiresCharging())
        assertTrue(dailyReq.tags.contains("interval_daily"))

        val hourlySchedule = sampleSchedule(interval = RotationInterval.ONE_HOUR, batterySavingOnly = false, chargingOnly = true)
        val hourlyReq = RotationScheduler.buildPeriodicRequest(hourlySchedule)
        assertEquals(3_600_000L, hourlyReq.workSpec.intervalDuration)
        assertFalse(hourlyReq.workSpec.constraints.requiresBatteryNotLow())
        assertTrue(hourlyReq.workSpec.constraints.requiresCharging())
        assertTrue(hourlyReq.tags.contains("interval_one_hour"))
    }

    @Test
    fun `executor switches only AMOLED wallpapers and updates schedule history notification and widget`() = runTest {
        var savedSchedule: RotationSchedule? = sampleSchedule(interval = RotationInterval.DAILY, target = WallpaperTarget.HOME)
        val historyCalls = mutableListOf<Triple<String, WallpaperTarget, Long>>()
        var notifiedTitle: String? = null
        var widgetTitle: String? = null

        val brightWp = sampleWallpaper("bright_1", "Sunny Meadow", dominantColor = "#F4F6F8", path = "/tmp/bright.jpg")
        val amoledWp = sampleWallpaper("amoled_1", "Obsidian Void", categoryIds = listOf("dark_amoled"), path = "/tmp/amoled1.jpg")

        val executor = RotationExecutor(
            RotationDependencies(
                loadSchedule = { savedSchedule },
                saveSchedule = { savedSchedule = it },
                loadSettings = { AppSettings(rotationAmoledOnly = true, rotationAutoFetchAmoled = false) },
                loadPlaylist = { null },
                loadLocalImages = { listOf(brightWp, amoledWp) },
                fileExists = { true },
                isNetworkAllowed = { false },
                fetchAndDownloadAmoled = { null },
                applyWallpaper = { _, target -> ApplyWallpaperResult.Success("ok", target) },
                recordAppliedHistory = { id, target, ts -> historyCalls += Triple(id, target, ts) },
                notifyApplied = { _, title -> notifiedTitle = title },
                refreshWidget = { title, _ -> widgetTitle = title },
                nowMs = { noonMs },
                timeZone = utc,
            ),
        )

        val outcome = executor.execute()
        assertTrue(outcome is RotationExecutionOutcome.Applied)
        val applied = outcome as RotationExecutionOutcome.Applied
        assertEquals("amoled_1", applied.wallpaperId)
        assertEquals(noonMs + 86_400_000L, applied.nextRunAt)
        assertFalse(applied.autoFetched)
        assertEquals("amoled_1", savedSchedule?.lastAppliedId)
        assertEquals(noonMs, savedSchedule?.lastAppliedAt)
        assertEquals(listOf("amoled_1"), savedSchedule?.recentAppliedIds)
        assertEquals(listOf(Triple("amoled_1", WallpaperTarget.HOME, noonMs)), historyCalls)
        assertEquals("Obsidian Void", notifiedTitle)
        assertEquals("Obsidian Void", widgetTitle)
    }

    @Test
    fun `executor auto-fetches AMOLED wallpaper when local pool is empty and network allowed`() = runTest {
        var savedSchedule: RotationSchedule? = sampleSchedule(interval = RotationInterval.ONE_HOUR)
        var fetchCalled = false
        val fetchedWp = sampleWallpaper("nasa_dark", "Deep Space Nebula", categoryIds = listOf("dark_amoled"), path = "/tmp/nasa.jpg")

        val executor = RotationExecutor(
            RotationDependencies(
                loadSchedule = { savedSchedule },
                saveSchedule = { savedSchedule = it },
                loadSettings = { AppSettings(rotationAmoledOnly = true, rotationAutoFetchAmoled = true, wifiOnlyDownloads = true) },
                loadPlaylist = { null },
                loadLocalImages = { listOf(sampleWallpaper("bright", "White Sand", dominantColor = "#FFFFFF", path = "/tmp/white.jpg")) },
                fileExists = { true },
                isNetworkAllowed = { wifiOnly -> wifiOnly },
                fetchAndDownloadAmoled = {
                    fetchCalled = true
                    fetchedWp
                },
                applyWallpaper = { _, target -> ApplyWallpaperResult.Success("ok", target) },
                recordAppliedHistory = { _, _, _ -> },
                notifyApplied = { _, _ -> },
                refreshWidget = { _, _ -> },
                nowMs = { noonMs },
                timeZone = utc,
            ),
        )

        val outcome = executor.execute()
        assertTrue(fetchCalled)
        assertTrue(outcome is RotationExecutionOutcome.Applied)
        val applied = outcome as RotationExecutionOutcome.Applied
        assertEquals("nasa_dark", applied.wallpaperId)
        assertTrue(applied.autoFetched)
        assertEquals(noonMs + 3_600_000L, applied.nextRunAt)
    }

    @Test
    fun `executor skips auto-fetch when wifiOnly blocks network and no local AMOLED wallpaper exists`() = runTest {
        var fetchCalled = false
        val executor = RotationExecutor(
            RotationDependencies(
                loadSchedule = { sampleSchedule(interval = RotationInterval.DAILY, wifiOnlyDownloads = true) },
                saveSchedule = {},
                loadSettings = { AppSettings(rotationAmoledOnly = true, rotationAutoFetchAmoled = true, wifiOnlyDownloads = true) },
                loadPlaylist = { null },
                loadLocalImages = { emptyList() },
                fileExists = { true },
                isNetworkAllowed = { false },
                fetchAndDownloadAmoled = {
                    fetchCalled = true
                    null
                },
                applyWallpaper = { _, target -> ApplyWallpaperResult.Success("ok", target) },
                recordAppliedHistory = { _, _, _ -> },
                notifyApplied = { _, _ -> },
                refreshWidget = { _, _ -> },
                nowMs = { noonMs },
                timeZone = utc,
            ),
        )

        val outcome = executor.execute()
        assertFalse(fetchCalled)
        assertTrue(outcome is RotationExecutionOutcome.Skipped)
    }

    @Test
    fun `executor skips outside active schedule window and clamps nextApproximateRunAt`() = runTest {
        var savedSchedule: RotationSchedule? = sampleSchedule(
            interval = RotationInterval.ONE_HOUR,
            windowStartHour = 8,
            windowEndHour = 20,
        )
        var applyCalled = false
        val nightMs = Calendar.getInstance(utc).apply {
            set(2026, Calendar.DECEMBER, 21, 22, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val executor = RotationExecutor(
            RotationDependencies(
                loadSchedule = { savedSchedule },
                saveSchedule = { savedSchedule = it },
                loadSettings = { AppSettings() },
                loadPlaylist = { null },
                loadLocalImages = { listOf(sampleWallpaper("a1", "AMOLED", categoryIds = listOf("dark_amoled"), path = "/tmp/a1.jpg")) },
                fileExists = { true },
                isNetworkAllowed = { false },
                fetchAndDownloadAmoled = { null },
                applyWallpaper = { _, target ->
                    applyCalled = true
                    ApplyWallpaperResult.Success("ok", target)
                },
                recordAppliedHistory = { _, _, _ -> },
                notifyApplied = { _, _ -> },
                refreshWidget = { _, _ -> },
                nowMs = { nightMs },
                timeZone = utc,
            ),
        )

        val outcome = executor.execute()
        assertFalse(applyCalled)
        assertTrue(outcome is RotationExecutionOutcome.Skipped)
        val expectedMorning = Calendar.getInstance(utc).apply {
            set(2026, Calendar.DECEMBER, 22, 8, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        assertEquals(expectedMorning, savedSchedule?.nextApproximateRunAt)
    }

    @Test
    fun `executor skips when disabled or paused and retries when apply fails`() = runTest {
        val pausedExecutor = RotationExecutor(
            RotationDependencies(
                loadSchedule = { sampleSchedule(enabled = true, paused = true) },
                saveSchedule = {},
                loadSettings = { AppSettings() },
                loadPlaylist = { RotationPlaylist("p1", "AMOLED", true, listOf("a1"), emptySet(), 0L) },
                loadLocalImages = { listOf(sampleWallpaper("a1", "AMOLED", categoryIds = listOf("dark_amoled"), path = "/tmp/a1.jpg")) },
                fileExists = { true },
                isNetworkAllowed = { false },
                fetchAndDownloadAmoled = { null },
                applyWallpaper = { _, target -> ApplyWallpaperResult.Success("ok", target) },
                recordAppliedHistory = { _, _, _ -> },
                notifyApplied = { _, _ -> },
                refreshWidget = { _, _ -> },
                nowMs = { noonMs },
                timeZone = utc,
            ),
        )
        assertTrue(pausedExecutor.execute() is RotationExecutionOutcome.Skipped)

        val errorExecutor = RotationExecutor(
            RotationDependencies(
                loadSchedule = { sampleSchedule(enabled = true, paused = false) },
                saveSchedule = {},
                loadSettings = { AppSettings() },
                loadPlaylist = { null },
                loadLocalImages = { listOf(sampleWallpaper("a1", "AMOLED", categoryIds = listOf("dark_amoled"), path = "/tmp/a1.jpg")) },
                fileExists = { true },
                isNetworkAllowed = { false },
                fetchAndDownloadAmoled = { null },
                applyWallpaper = { _, _ -> ApplyWallpaperResult.Error("Temporary system error") },
                recordAppliedHistory = { _, _, _ -> },
                notifyApplied = { _, _ -> },
                refreshWidget = { _, _ -> },
                nowMs = { noonMs },
                timeZone = utc,
            ),
        )
        assertTrue(errorExecutor.execute() is RotationExecutionOutcome.RetryLater)
    }

    @Test
    fun `executor rotates for Quick Settings even when paused and maps tile states`() = runTest {
        val qsExecutor = RotationExecutor(
            RotationDependencies(
                loadSchedule = { sampleSchedule(enabled = false, paused = true, windowStartHour = 8, windowEndHour = 9) },
                saveSchedule = {},
                loadSettings = { AppSettings() },
                loadPlaylist = { RotationPlaylist("p1", "AMOLED", true, listOf("a1"), emptySet(), 0L) },
                loadLocalImages = { listOf(sampleWallpaper("a1", "Midnight Peak With Very Long Title", categoryIds = listOf("dark_amoled"), path = "/tmp/a1.jpg")) },
                fileExists = { true },
                isNetworkAllowed = { false },
                fetchAndDownloadAmoled = { null },
                applyWallpaper = { _, target -> ApplyWallpaperResult.Success("ok", target) },
                recordAppliedHistory = { _, _, _ -> },
                notifyApplied = { _, _ -> },
                refreshWidget = { _, _ -> },
                nowMs = { noonMs },
                timeZone = utc,
            ),
        )
        val outcome = qsExecutor.execute(ignoreScheduleWindow = true, ignoreEnabledState = true)
        assertTrue(outcome is RotationExecutionOutcome.Applied)

        val (appliedState, appliedSub) = com.example.platform.tile.KromaRotateTileService.resolveTileSubtitleForOutcome(
            outcome = outcome,
            emptyLabel = "Empty",
            errorLabel = "Error",
        )
        assertEquals(android.service.quicksettings.Tile.STATE_ACTIVE, appliedState)
        assertTrue(appliedSub.length <= 26)

        val (skipState, skipSub) = com.example.platform.tile.KromaRotateTileService.resolveTileSubtitleForOutcome(
            outcome = RotationExecutionOutcome.Skipped("none"),
            emptyLabel = "No local wallpapers",
            errorLabel = "Error",
        )
        assertEquals(android.service.quicksettings.Tile.STATE_INACTIVE, skipState)
        assertEquals("No local wallpapers", skipSub)

        val (errState, errSub) = com.example.platform.tile.KromaRotateTileService.resolveTileSubtitleForOutcome(
            outcome = RotationExecutionOutcome.RetryLater("boom"),
            emptyLabel = "Empty",
            errorLabel = "Could not rotate",
        )
        assertEquals(android.service.quicksettings.Tile.STATE_INACTIVE, errState)
        assertEquals("Could not rotate", errSub)
    }

    @Test
    fun `manual rotation with persistSchedule false never creates or mutates saved schedule`() = runTest {
        var saveCalled = false
        val executor = RotationExecutor(
            RotationDependencies(
                loadSchedule = { sampleSchedule(enabled = false, paused = true) },
                saveSchedule = { saveCalled = true },
                loadSettings = { AppSettings() },
                loadPlaylist = { RotationPlaylist("p1", "AMOLED", true, listOf("a1"), emptySet(), 0L) },
                loadLocalImages = { listOf(sampleWallpaper("a1", "Night", categoryIds = listOf("dark_amoled"), path = "/tmp/a1.jpg")) },
                fileExists = { true },
                isNetworkAllowed = { false },
                fetchAndDownloadAmoled = { null },
                applyWallpaper = { _, target -> ApplyWallpaperResult.Success("ok", target) },
                recordAppliedHistory = { _, _, _ -> },
                notifyApplied = { _, _ -> },
                refreshWidget = { _, _ -> },
                nowMs = { noonMs },
                timeZone = utc,
            ),
        )
        val outcome = executor.execute(
            ignoreScheduleWindow = true,
            ignoreEnabledState = true,
            persistSchedule = false,
        )
        assertTrue(outcome is RotationExecutionOutcome.Applied)
        assertFalse(saveCalled)
    }

    @Test
    fun `overnight window and 15m 3h intervals compute accurately`() {
        val req15 = RotationScheduler.buildPeriodicRequest(sampleSchedule(interval = RotationInterval.FIFTEEN_MINUTES))
        assertEquals(15 * 60_000L, req15.workSpec.intervalDuration)
        val req3h = RotationScheduler.buildPeriodicRequest(sampleSchedule(interval = RotationInterval.THREE_HOURS))
        assertEquals(180 * 60_000L, req3h.workSpec.intervalDuration)

        assertTrue(com.example.domain.policy.RotationLogic.isWithinScheduleWindow(23, 22, 7))
        assertTrue(com.example.domain.policy.RotationLogic.isWithinScheduleWindow(2, 22, 7))
        assertFalse(com.example.domain.policy.RotationLogic.isWithinScheduleWindow(12, 22, 7))

        val nextFromNoon = com.example.domain.policy.RotationLogic.calculateNextRunAt(
            nowMs = noonMs,
            interval = RotationInterval.ONE_HOUR,
            windowStartHour = 22,
            windowEndHour = 7,
            timeZone = utc,
        )
        val expected22 = Calendar.getInstance(utc).apply {
            set(2026, Calendar.DECEMBER, 21, 22, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        assertEquals(expected22, nextFromNoon)
    }

    private fun sampleSchedule(
        enabled: Boolean = true,
        paused: Boolean = false,
        interval: RotationInterval = RotationInterval.DAILY,
        target: WallpaperTarget = WallpaperTarget.BOTH,
        wifiOnlyDownloads: Boolean = true,
        batterySavingOnly: Boolean = true,
        chargingOnly: Boolean = false,
        windowStartHour: Int = 0,
        windowEndHour: Int = 24,
    ) = RotationSchedule(
        playlistId = "default_rotation",
        enabled = enabled,
        paused = paused,
        target = target,
        interval = interval,
        wifiOnlyDownloads = wifiOnlyDownloads,
        batterySavingOnly = batterySavingOnly,
        chargingOnly = chargingOnly,
        avoidRecentCount = 3,
        recentAppliedIds = emptyList(),
        lastAppliedId = null,
        lastAppliedAt = null,
        nextApproximateRunAt = null,
        scheduleWindowStartHour = windowStartHour,
        scheduleWindowEndHour = windowEndHour,
    )

    private fun sampleWallpaper(
        id: String,
        title: String,
        categoryIds: List<String> = emptyList(),
        dominantColor: String? = null,
        path: String,
    ) = Wallpaper(
        id = id,
        providerId = "openverse",
        providerItemId = id,
        mediaType = MediaType.IMAGE,
        title = title,
        categoryIds = categoryIds,
        dominantColor = dominantColor,
        localFilePath = path,
        previewUri = "file://$path",
        thumbnailUri = "file://$path",
        downloadUri = "https://example.org/$id.jpg",
        license = LicenseInfo("cc0", "CC0", "https://creativecommons.org/publicdomain/zero/1.0/", "", "", true, true, true, false, false, false),
        orientation = WallpaperOrientation.PORTRAIT,
    )
}
