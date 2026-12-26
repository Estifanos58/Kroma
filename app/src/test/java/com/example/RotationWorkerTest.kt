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
        assertEquals(3_600_000L, dailyReq.workSpec.intervalDuration)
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
    fun `executor skips outside active schedule window without advancing nextApproximateRunAt`() = runTest {
        val originalNextRun = noonMs
        var savedSchedule: RotationSchedule? = sampleSchedule(
            interval = RotationInterval.ONE_HOUR,
            windowStartHour = 8,
            windowEndHour = 20,
        ).copy(nextApproximateRunAt = originalNextRun)
        var applyCalled = false
        var saveCalled = false
        val nightMs = Calendar.getInstance(utc).apply {
            set(2026, Calendar.DECEMBER, 21, 22, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val executor = RotationExecutor(
            RotationDependencies(
                loadSchedule = { savedSchedule },
                saveSchedule = {
                    saveCalled = true
                    savedSchedule = it
                },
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
        assertFalse(saveCalled)
        assertTrue(outcome is RotationExecutionOutcome.Skipped)
        assertEquals(originalNextRun, savedSchedule?.nextApproximateRunAt)
    }

    @Test
    fun `executor skips when not due yet or trigger unsatisfied without advancing nextApproximateRunAt`() = runTest {
        val futureNextRun = noonMs + 3 * 3_600_000L
        var savedSchedule: RotationSchedule? = sampleSchedule(interval = RotationInterval.DAILY)
            .copy(nextApproximateRunAt = futureNextRun)
        var saveCalled = false
        var applyCalled = false

        val notDueExecutor = RotationExecutor(
            RotationDependencies(
                loadSchedule = { savedSchedule },
                saveSchedule = {
                    saveCalled = true
                    savedSchedule = it
                },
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
                nowMs = { noonMs },
                timeZone = utc,
            ),
        )
        val notDueOutcome = notDueExecutor.execute()
        assertTrue(notDueOutcome is RotationExecutionOutcome.Skipped)
        assertFalse(applyCalled)
        assertFalse(saveCalled)
        assertEquals(futureNextRun, savedSchedule?.nextApproximateRunAt)

        // Trigger unsatisfied (DARK_MODE_ONLY when light mode is active)
        val dueSchedule = savedSchedule!!.copy(nextApproximateRunAt = noonMs - 60_000L)
        savedSchedule = dueSchedule
        val triggerExecutor = RotationExecutor(
            RotationDependencies(
                loadSchedule = { savedSchedule },
                saveSchedule = {
                    saveCalled = true
                    savedSchedule = it
                },
                loadSettings = { AppSettings(rotationTriggerMode = com.example.domain.model.RotationTriggerMode.DARK_MODE_ONLY) },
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
                nowMs = { noonMs },
                timeZone = utc,
                isSystemDarkMode = { false },
            ),
        )
        val triggerOutcome = triggerExecutor.execute()
        assertTrue(triggerOutcome is RotationExecutionOutcome.Skipped)
        assertFalse(applyCalled)
        assertFalse(saveCalled)
        assertEquals(noonMs - 60_000L, savedSchedule.nextApproximateRunAt)
    }

    @Test
    fun `amoledOnly expands single-image pool via auto-fetch and skips rather than repeating single image`() = runTest {
        val existingAmoled = sampleWallpaper("amoled_1", "Obsidian", categoryIds = listOf("dark_amoled"), path = "/tmp/a1.jpg")
        val brightWp = sampleWallpaper("bright_1", "Meadow", dominantColor = "#FFFFFF", path = "/tmp/b1.jpg")
        val fetchedAmoled = sampleWallpaper("amoled_2", "Midnight Star", categoryIds = listOf("dark_amoled"), path = "/tmp/a2.jpg")
        var fetchCalled = false
        var excludedPassed: Set<String> = emptySet()

        var savedSchedule: RotationSchedule? = sampleSchedule(interval = RotationInterval.DAILY)
            .copy(lastAppliedId = "amoled_1", recentAppliedIds = listOf("amoled_1"))

        val expandExecutor = RotationExecutor(
            RotationDependencies(
                loadSchedule = { savedSchedule },
                saveSchedule = { savedSchedule = it },
                loadSettings = { AppSettings(rotationAmoledOnly = true, rotationAutoFetchAmoled = true, wifiOnlyDownloads = false) },
                loadPlaylist = { null },
                loadLocalImages = { listOf(existingAmoled, brightWp) },
                fileExists = { true },
                isNetworkAllowed = { true },
                fetchAndDownloadAmoled = { excluded ->
                    fetchCalled = true
                    excludedPassed = excluded
                    fetchedAmoled
                },
                applyWallpaper = { _, target -> ApplyWallpaperResult.Success("ok", target) },
                recordAppliedHistory = { _, _, _ -> },
                notifyApplied = { _, _ -> },
                refreshWidget = { _, _ -> },
                nowMs = { noonMs },
                timeZone = utc,
            ),
        )
        val expanded = expandExecutor.execute()
        assertTrue(fetchCalled)
        assertTrue(excludedPassed.contains("amoled_1"))
        assertTrue(expanded is RotationExecutionOutcome.Applied)
        assertEquals("amoled_2", (expanded as RotationExecutionOutcome.Applied).wallpaperId)

        // When offline/auto-fetch disabled and only 1 AMOLED image already applied, do NOT repeat it
        var applyCalled = false
        val singleRepeatExecutor = RotationExecutor(
            RotationDependencies(
                loadSchedule = { sampleSchedule(interval = RotationInterval.DAILY).copy(lastAppliedId = "amoled_1") },
                saveSchedule = {},
                loadSettings = { AppSettings(rotationAmoledOnly = true, rotationAutoFetchAmoled = false) },
                loadPlaylist = { null },
                loadLocalImages = { listOf(existingAmoled, brightWp) },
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
                nowMs = { noonMs },
                timeZone = utc,
            ),
        )
        val skipped = singleRepeatExecutor.execute()
        assertFalse(applyCalled)
        assertTrue(skipped is RotationExecutionOutcome.Skipped)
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
    fun `consecutive manual rotations with persistRotationProgress true advance sequential playlist without enabling schedule`() = runTest {
        var savedSchedule: RotationSchedule? = sampleSchedule(
            enabled = false,
            paused = true,
        ).copy(nextApproximateRunAt = 999L)
        val playlist = RotationPlaylist(
            id = "default_rotation",
            title = "My Sequence",
            isShuffle = false,
            itemIds = listOf("img_1", "img_2", "img_3"),
            excludedIds = emptySet(),
            createdAt = 1L,
        )
        val images = listOf(
            sampleWallpaper("img_1", "One", path = "/tmp/1.jpg"),
            sampleWallpaper("img_2", "Two", path = "/tmp/2.jpg"),
            sampleWallpaper("img_3", "Three", path = "/tmp/3.jpg"),
        )
        val executor = RotationExecutor(
            RotationDependencies(
                loadSchedule = { savedSchedule },
                saveSchedule = { savedSchedule = it },
                loadSettings = { AppSettings(rotationAmoledOnly = false, rotationAutoFetchAmoled = false) },
                loadPlaylist = { playlist },
                loadLocalImages = { images },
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

        val first = executor.execute(ignoreScheduleWindow = true, ignoreEnabledState = true, persistSchedule = false, persistRotationProgress = true) as RotationExecutionOutcome.Applied
        val second = executor.execute(ignoreScheduleWindow = true, ignoreEnabledState = true, persistSchedule = false, persistRotationProgress = true) as RotationExecutionOutcome.Applied
        val third = executor.execute(ignoreScheduleWindow = true, ignoreEnabledState = true, persistSchedule = false, persistRotationProgress = true) as RotationExecutionOutcome.Applied
        val fourth = executor.execute(ignoreScheduleWindow = true, ignoreEnabledState = true, persistSchedule = false, persistRotationProgress = true) as RotationExecutionOutcome.Applied

        assertEquals(listOf("img_1", "img_2", "img_3", "img_1"), listOf(first.wallpaperId, second.wallpaperId, third.wallpaperId, fourth.wallpaperId))
        // Schedule enabled/paused/nextApproximateRunAt stay untouched
        assertFalse(savedSchedule!!.enabled)
        assertTrue(savedSchedule!!.paused)
        assertEquals(999L, savedSchedule!!.nextApproximateRunAt)
        assertEquals("img_1", savedSchedule!!.lastAppliedId)
        assertEquals(listOf("img_2", "img_3", "img_1"), savedSchedule!!.recentAppliedIds)
    }

    @Test
    fun `consecutive manual shuffle rotations avoid repeating the previous image`() = runTest {
        var savedSchedule: RotationSchedule? = sampleSchedule(enabled = false, paused = false)
        val playlist = RotationPlaylist(
            id = "default_rotation",
            title = "Two Photos",
            isShuffle = true,
            itemIds = listOf("a", "b"),
            excludedIds = emptySet(),
            createdAt = 1L,
        )
        val images = listOf(
            sampleWallpaper("a", "Alpha", path = "/tmp/a.jpg"),
            sampleWallpaper("b", "Beta", path = "/tmp/b.jpg"),
        )
        val executor = RotationExecutor(
            RotationDependencies(
                loadSchedule = { savedSchedule },
                saveSchedule = { savedSchedule = it },
                loadSettings = { AppSettings(rotationAmoledOnly = false, rotationAutoFetchAmoled = false) },
                loadPlaylist = { playlist },
                loadLocalImages = { images },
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

        val first = executor.execute(ignoreScheduleWindow = true, ignoreEnabledState = true, persistSchedule = false, persistRotationProgress = true) as RotationExecutionOutcome.Applied
        val second = executor.execute(ignoreScheduleWindow = true, ignoreEnabledState = true, persistSchedule = false, persistRotationProgress = true) as RotationExecutionOutcome.Applied
        val third = executor.execute(ignoreScheduleWindow = true, ignoreEnabledState = true, persistSchedule = false, persistRotationProgress = true) as RotationExecutionOutcome.Applied

        assertTrue(first.wallpaperId != second.wallpaperId)
        assertTrue(second.wallpaperId != third.wallpaperId)
    }

    @Test
    fun `distinct home and lock rotation on 4-item sequential collection never repeats previous pair`() = runTest {
        var savedSchedule: RotationSchedule? = sampleSchedule(
            enabled = true,
            paused = false,
            target = WallpaperTarget.BOTH,
        ).copy(distinctHomeAndLock = true, avoidRecentCount = 4)
        val playlist = RotationPlaylist(
            id = "default_rotation",
            title = "Quad",
            isShuffle = false,
            itemIds = listOf("a", "b", "c", "d"),
            excludedIds = emptySet(),
            createdAt = 1L,
        )
        val images = listOf(
            sampleWallpaper("a", "A", path = "/tmp/a.jpg"),
            sampleWallpaper("b", "B", path = "/tmp/b.jpg"),
            sampleWallpaper("c", "C", path = "/tmp/c.jpg"),
            sampleWallpaper("d", "D", path = "/tmp/d.jpg"),
        )
        val appliedTargets = mutableListOf<Pair<String, WallpaperTarget>>()
        val historyCalls = mutableListOf<Pair<String, WallpaperTarget>>()
        var currentMs = noonMs
        val executor = RotationExecutor(
            RotationDependencies(
                loadSchedule = { savedSchedule },
                saveSchedule = { savedSchedule = it },
                loadSettings = { AppSettings(rotationAmoledOnly = false, rotationAutoFetchAmoled = false) },
                loadPlaylist = { playlist },
                loadLocalImages = { images },
                fileExists = { true },
                isNetworkAllowed = { false },
                fetchAndDownloadAmoled = { null },
                applyWallpaper = { file, target ->
                    appliedTargets += file.nameWithoutExtension to target
                    ApplyWallpaperResult.Success("ok", target)
                },
                recordAppliedHistory = { id, target, _ -> historyCalls += id to target },
                notifyApplied = { _, _ -> },
                refreshWidget = { _, _ -> },
                nowMs = { currentMs },
                timeZone = utc,
            ),
        )

        val r1 = executor.execute() as RotationExecutionOutcome.Applied
        assertEquals("a", r1.wallpaperId)
        assertEquals("b", r1.secondaryWallpaperId)
        assertEquals("a", savedSchedule!!.lastHomeAppliedId)
        assertEquals("b", savedSchedule!!.lastLockAppliedId)

        currentMs = r1.nextRunAt
        val r2 = executor.execute() as RotationExecutionOutcome.Applied
        assertEquals("c", r2.wallpaperId)
        assertEquals("d", r2.secondaryWallpaperId)
        assertTrue(setOf(r1.wallpaperId, r1.secondaryWallpaperId).intersect(setOf(r2.wallpaperId, r2.secondaryWallpaperId)).isEmpty())

        currentMs = r2.nextRunAt
        val r3 = executor.execute() as RotationExecutionOutcome.Applied
        assertEquals("a", r3.wallpaperId)
        assertEquals("b", r3.secondaryWallpaperId)
        assertTrue(setOf(r2.wallpaperId, r2.secondaryWallpaperId).intersect(setOf(r3.wallpaperId, r3.secondaryWallpaperId)).isEmpty())

        assertEquals(
            listOf(
                "a" to WallpaperTarget.HOME,
                "b" to WallpaperTarget.LOCK,
                "c" to WallpaperTarget.HOME,
                "d" to WallpaperTarget.LOCK,
                "a" to WallpaperTarget.HOME,
                "b" to WallpaperTarget.LOCK,
            ),
            appliedTargets,
        )
        assertEquals(6, historyCalls.size)
    }

    @Test
    fun `distinct home and lock shuffle never repeats previous pair for 4+ items even with high avoidRecentCount`() = runTest {
        var savedSchedule: RotationSchedule? = sampleSchedule(
            enabled = true,
            paused = false,
            target = WallpaperTarget.BOTH,
        ).copy(distinctHomeAndLock = true, avoidRecentCount = 20)
        val playlist = RotationPlaylist(
            id = "default_rotation",
            title = "Shuffle Quad",
            isShuffle = true,
            itemIds = listOf("a", "b", "c", "d"),
            excludedIds = emptySet(),
            createdAt = 1L,
        )
        val images = listOf("a", "b", "c", "d").map { sampleWallpaper(it, it.uppercase(), path = "/tmp/$it.jpg") }
        var currentMs = noonMs
        val executor = RotationExecutor(
            RotationDependencies(
                loadSchedule = { savedSchedule },
                saveSchedule = { savedSchedule = it },
                loadSettings = { AppSettings(rotationAmoledOnly = false, rotationAutoFetchAmoled = false) },
                loadPlaylist = { playlist },
                loadLocalImages = { images },
                fileExists = { true },
                isNetworkAllowed = { false },
                fetchAndDownloadAmoled = { null },
                applyWallpaper = { _, target -> ApplyWallpaperResult.Success("ok", target) },
                recordAppliedHistory = { _, _, _ -> },
                notifyApplied = { _, _ -> },
                refreshWidget = { _, _ -> },
                nowMs = { currentMs },
                timeZone = utc,
            ),
        )

        var prevPair = emptySet<String>()
        repeat(10) {
            val res = executor.execute() as RotationExecutionOutcome.Applied
            val curPair = setOf(res.wallpaperId, res.secondaryWallpaperId!!)
            assertEquals(2, curPair.size)
            assertTrue("Expected disjoint consecutive pairs, prev=$prevPair cur=$curPair", prevPair.intersect(curPair).isEmpty())
            prevPair = curPair
            currentMs = res.nextRunAt
        }
    }

    @Test
    fun `distinct home and lock swaps on 2 items and shifts both screens on 3 items`() {
        val twoList = RotationPlaylist("p2", "Two", false, listOf("a", "b"), emptySet(), 1L)
        var sch = sampleSchedule(target = WallpaperTarget.BOTH).copy(distinctHomeAndLock = true)
        val p1 = com.example.domain.policy.RotationLogic.pickNextPair(twoList, sch)!!
        assertEquals("a" to "b", p1.homeId to p1.lockId)
        sch = sch.copy(lastHomeAppliedId = p1.homeId, lastLockAppliedId = p1.lockId, recentAppliedIds = listOf(p1.homeId, p1.lockId))
        val p2 = com.example.domain.policy.RotationLogic.pickNextPair(twoList, sch)!!
        assertEquals("b" to "a", p2.homeId to p2.lockId)

        val threeList = RotationPlaylist("p3", "Three", false, listOf("a", "b", "c"), emptySet(), 1L)
        var sch3 = sampleSchedule(target = WallpaperTarget.BOTH).copy(distinctHomeAndLock = true)
        val t1 = com.example.domain.policy.RotationLogic.pickNextPair(threeList, sch3)!!
        assertTrue(t1.homeId != t1.lockId)
        sch3 = sch3.copy(lastHomeAppliedId = t1.homeId, lastLockAppliedId = t1.lockId, recentAppliedIds = listOf(t1.homeId, t1.lockId))
        val t2 = com.example.domain.policy.RotationLogic.pickNextPair(threeList, sch3)!!
        assertTrue(t2.homeId != t2.lockId)
        assertTrue(t2.homeId !in setOf(t1.homeId, t1.lockId))
        assertTrue(t2.lockId != t1.lockId)
    }

    @Test
    fun `overnight window and 15m 3h intervals compute accurately`() {
        val req15 = RotationScheduler.buildPeriodicRequest(sampleSchedule(interval = RotationInterval.FIFTEEN_MINUTES))
        assertEquals(15 * 60_000L, req15.workSpec.intervalDuration)
        val req3h = RotationScheduler.buildPeriodicRequest(sampleSchedule(interval = RotationInterval.THREE_HOURS))
        assertEquals(60 * 60_000L, req3h.workSpec.intervalDuration)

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

    @Test
    fun `buildPeriodicRequest sets independent initial delays and slot metadata for Home and Lock`() {
        val homeSetAt = noonMs
        val lockSetAt = noonMs + 10 * 60_000L
        val homeSchedule = sampleSchedule(
            interval = RotationInterval.ONE_HOUR,
            target = WallpaperTarget.HOME,
        ).copy(
            slotId = RotationScheduler.SLOT_HOME,
            configuredAt = homeSetAt,
            nextApproximateRunAt = homeSetAt + 60 * 60_000L,
        )
        val lockSchedule = sampleSchedule(
            interval = RotationInterval.THREE_HOURS,
            target = WallpaperTarget.LOCK,
        ).copy(
            slotId = RotationScheduler.SLOT_LOCK,
            configuredAt = lockSetAt,
            nextApproximateRunAt = lockSetAt + 180 * 60_000L,
        )

        val homeDelay = RotationScheduler.computeInitialDelayMs(homeSchedule, nowMs = noonMs + 15 * 60_000L)
        val lockDelay = RotationScheduler.computeInitialDelayMs(lockSchedule, nowMs = noonMs + 15 * 60_000L)
        assertEquals(45 * 60_000L, homeDelay)
        assertEquals(175 * 60_000L, lockDelay)

        val homeReq = RotationScheduler.buildPeriodicRequest(homeSchedule, nowMs = noonMs + 15 * 60_000L)
        val lockReq = RotationScheduler.buildPeriodicRequest(lockSchedule, nowMs = noonMs + 15 * 60_000L)

        assertEquals(RotationScheduler.SLOT_HOME, homeReq.workSpec.input.getInt(RotationScheduler.KEY_SLOT_ID, -1))
        assertEquals(RotationScheduler.SLOT_LOCK, lockReq.workSpec.input.getInt(RotationScheduler.KEY_SLOT_ID, -1))
        assertTrue(homeReq.tags.contains("slot_home"))
        assertTrue(lockReq.tags.contains("slot_lock"))
        assertEquals(45 * 60_000L, homeReq.workSpec.initialDelay)
        assertEquals(175 * 60_000L, lockReq.workSpec.initialDelay)
        assertEquals(60 * 60_000L, homeReq.workSpec.intervalDuration)
        assertEquals(60 * 60_000L, lockReq.workSpec.intervalDuration)
        assertEquals(RotationScheduler.UNIQUE_WORK_HOME, RotationScheduler.uniqueWorkNameForSlot(RotationScheduler.SLOT_HOME))
        assertEquals(RotationScheduler.UNIQUE_WORK_LOCK, RotationScheduler.uniqueWorkNameForSlot(RotationScheduler.SLOT_LOCK))
    }

    @Test
    fun `executor avoids other screen current image when pool has 2+ items and falls back on 1 item`() = runTest {
        val twoPlaylist = RotationPlaylist("col_shared", "Shared", false, listOf("a", "b"), emptySet(), 1L)
        val twoImages = listOf(
            sampleWallpaper("a", "Alpha", path = "/tmp/a.jpg"),
            sampleWallpaper("b", "Beta", path = "/tmp/b.jpg"),
        )
        var lockSchedule: RotationSchedule? = sampleSchedule(target = WallpaperTarget.LOCK).copy(
            slotId = RotationScheduler.SLOT_LOCK,
            playlistId = "col_shared",
        )
        val lockExecutor = RotationExecutor(
            RotationDependencies(
                loadSchedule = { lockSchedule },
                saveSchedule = { lockSchedule = it },
                loadSettings = { AppSettings(rotationAmoledOnly = false, rotationAutoFetchAmoled = false) },
                loadPlaylist = { twoPlaylist },
                loadLocalImages = { twoImages },
                fileExists = { true },
                isNetworkAllowed = { false },
                fetchAndDownloadAmoled = { null },
                applyWallpaper = { _, target -> ApplyWallpaperResult.Success("ok", target) },
                recordAppliedHistory = { _, _, _ -> },
                notifyApplied = { _, _ -> },
                refreshWidget = { _, _ -> },
                nowMs = { noonMs },
                timeZone = utc,
                avoidOtherScreenId = { "a" },
            ),
        )
        val lockOutcome = lockExecutor.execute() as RotationExecutionOutcome.Applied
        assertEquals("b", lockOutcome.wallpaperId)
        assertEquals(WallpaperTarget.LOCK, lockOutcome.appliedTarget)

        val singlePlaylist = RotationPlaylist("col_one", "Single", false, listOf("a"), emptySet(), 1L)
        val singleExecutor = RotationExecutor(
            RotationDependencies(
                loadSchedule = { lockSchedule?.copy(playlistId = "col_one") },
                saveSchedule = { lockSchedule = it },
                loadSettings = { AppSettings(rotationAmoledOnly = false, rotationAutoFetchAmoled = false) },
                loadPlaylist = { singlePlaylist },
                loadLocalImages = { listOf(sampleWallpaper("a", "Alpha", path = "/tmp/a.jpg")) },
                fileExists = { true },
                isNetworkAllowed = { false },
                fetchAndDownloadAmoled = { null },
                applyWallpaper = { _, target -> ApplyWallpaperResult.Success("ok", target) },
                recordAppliedHistory = { _, _, _ -> },
                notifyApplied = { _, _ -> },
                refreshWidget = { _, _ -> },
                nowMs = { lockOutcome.nextRunAt },
                timeZone = utc,
                avoidOtherScreenId = { "a" },
            ),
        )
        val singleOutcome = singleExecutor.execute() as RotationExecutionOutcome.Applied
        assertEquals("a", singleOutcome.wallpaperId)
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
