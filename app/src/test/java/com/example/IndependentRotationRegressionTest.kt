package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.example.core.database.KromaDatabase
import com.example.data.local.toEntity
import com.example.data.repository.LocalLibraryRepository
import com.example.domain.model.AppSettings
import com.example.domain.model.LicenseInfo
import com.example.domain.model.MediaType
import com.example.domain.model.RotationInterval
import com.example.domain.model.RotationPlaylist
import com.example.domain.model.RotationSchedule
import com.example.domain.model.ThemeMode
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperOrientation
import com.example.domain.model.WallpaperTarget
import com.example.domain.policy.RotationLogic
import com.example.feature.rotation.AutoRotationScreen
import com.example.feature.settings.SettingsScreen
import com.example.platform.scheduling.RotationDependencies
import com.example.platform.scheduling.RotationExecutionOutcome
import com.example.platform.scheduling.RotationExecutor
import com.example.platform.scheduling.RotationScheduler
import com.example.platform.wallpaper.ApplyWallpaperResult
import com.example.ui.theme.KromaTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class IndependentRotationRegressionTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: KromaDatabase
    private lateinit var repo: LocalLibraryRepository

    private val utc = TimeZone.getTimeZone("UTC")
    private val baseMs = Calendar.getInstance(utc).apply {
        set(2026, Calendar.DECEMBER, 21, 10, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, KromaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = LocalLibraryRepository(
            context = context,
            wallpaperDao = db.wallpaperDao(),
            localMediaDao = db.localMediaDao(),
            collectionDao = db.collectionDao(),
            favoriteDao = db.favoriteDao(),
            historyDao = db.historyDao(),
            downloadDao = db.downloadDao(),
            screenWallpaperStateDao = db.screenWallpaperStateDao(),
            database = db,
        )
    }

    @After
    fun teardown() {
        db.close()
    }

    private fun testWallpaper(
        id: String,
        title: String,
        path: String = "/tmp/$id.jpg",
    ) = Wallpaper(
        id = id,
        providerId = "openverse",
        providerItemId = id,
        mediaType = MediaType.IMAGE,
        title = title,
        description = "Regression wallpaper",
        creator = "Artist",
        thumbnailUri = "file://$path",
        previewUri = "file://$path",
        downloadUri = "https://example.org/$id.jpg",
        sourcePageUri = "https://example.org/$id",
        mimeType = "image/jpeg",
        width = 1440,
        height = 3120,
        orientation = WallpaperOrientation.PORTRAIT,
        fileSizeBytes = 2048L,
        categoryIds = listOf("dark_amoled"),
        license = LicenseInfo(
            licenseId = "cc0",
            licenseName = "CC0",
            licenseUri = "https://creativecommons.org/publicdomain/zero/1.0/",
            attributionText = "CC0",
            rightsStatement = "Public domain",
            isDownloadAllowed = true,
            isEditableAllowed = true,
            isRedistributionAllowed = true,
            isAttributionRequired = false,
            isShareAlike = false,
            isNoDerivatives = false,
        ),
        localFilePath = path,
    )

    @Test
    fun migration3To4_createsScreenWallpaperStateAndBackfillsFromSchedules() {
        val dbName = "kroma_mig34_test_${System.nanoTime()}.db"
        val sqlite = context.openOrCreateDatabase(dbName, Context.MODE_PRIVATE, null)
        sqlite.execSQL(
            """
            CREATE TABLE rotation_schedule (
                id INTEGER NOT NULL PRIMARY KEY,
                playlistId TEXT NOT NULL,
                enabled INTEGER NOT NULL,
                paused INTEGER NOT NULL,
                target TEXT NOT NULL,
                intervalName TEXT NOT NULL,
                wifiOnlyDownloads INTEGER NOT NULL,
                batterySavingOnly INTEGER NOT NULL,
                chargingOnly INTEGER NOT NULL,
                avoidRecentCount INTEGER NOT NULL,
                recentAppliedIdsCsv TEXT NOT NULL,
                lastAppliedId TEXT,
                lastAppliedAt INTEGER,
                nextApproximateRunAt INTEGER,
                scheduleWindowStartHour INTEGER NOT NULL,
                scheduleWindowEndHour INTEGER NOT NULL,
                distinctHomeAndLock INTEGER NOT NULL DEFAULT 0,
                lastHomeAppliedId TEXT,
                lastLockAppliedId TEXT,
                configuredAt INTEGER
            )
            """.trimIndent(),
        )
        sqlite.execSQL(
            """
            CREATE TABLE history (
                rowId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                mediaId TEXT NOT NULL,
                type TEXT NOT NULL,
                target TEXT NOT NULL,
                timestamp INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        sqlite.execSQL(
            "INSERT INTO rotation_schedule VALUES (1, 'pl_h', 1, 0, 'HOME', 'DAILY', 1, 1, 0, 3, 'h1', 'h1', 1111, 2222, 0, 24, 0, 'h1', NULL, 1111)",
        )
        sqlite.execSQL(
            "INSERT INTO rotation_schedule VALUES (2, 'pl_l', 1, 0, 'LOCK', 'ONE_HOUR', 1, 1, 0, 3, 'l1', 'l1', 3333, 4444, 0, 24, 0, NULL, 'l1', 3333)",
        )

        val supportDb = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(3) {
                        override fun onCreate(db: SupportSQLiteDatabase) {}
                        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                    },
                )
                .build(),
        ).writableDatabase

        KromaDatabase.MIGRATION_3_4.migrate(supportDb)

        supportDb.query("SELECT screen, currentWallpaperId, lastSetAt FROM screen_wallpaper_state ORDER BY screen ASC").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("HOME", cursor.getString(0))
            assertEquals("h1", cursor.getString(1))
            assertEquals(1111L, cursor.getLong(2))

            assertTrue(cursor.moveToNext())
            assertEquals("LOCK", cursor.getString(0))
            assertEquals("l1", cursor.getString(1))
            assertEquals(3333L, cursor.getLong(2))
        }

        supportDb.close()
        sqlite.close()
        context.deleteDatabase(dbName)
    }

    @Test
    fun manualRecordApplied_updatesOnlyAffectedScreenWallpaperState() = runTest {
        val wpHome = testWallpaper("wp_home", "Home Forest")
        val wpLock = testWallpaper("wp_lock", "Lock Cosmos")
        val wpBoth = testWallpaper("wp_both", "Shared Horizon")

        repo.recordApplied(wpHome, WallpaperTarget.HOME, timestamp = 1_000L)
        var homeState = repo.getScreenWallpaperState(WallpaperTarget.HOME)
        var lockState = repo.getScreenWallpaperState(WallpaperTarget.LOCK)
        assertEquals("wp_home", homeState?.currentWallpaperId)
        assertEquals(1_000L, homeState?.lastSetAt)
        assertNull(lockState?.currentWallpaperId)
        assertNull(lockState?.lastSetAt)

        repo.recordApplied(wpLock, WallpaperTarget.LOCK, timestamp = 5_000L)
        homeState = repo.getScreenWallpaperState(WallpaperTarget.HOME)
        lockState = repo.getScreenWallpaperState(WallpaperTarget.LOCK)
        assertEquals("wp_home", homeState?.currentWallpaperId)
        assertEquals(1_000L, homeState?.lastSetAt)
        assertEquals("wp_lock", lockState?.currentWallpaperId)
        assertEquals(5_000L, lockState?.lastSetAt)

        repo.recordApplied(wpBoth, WallpaperTarget.BOTH, timestamp = 9_000L)
        homeState = repo.homeWallpaperState.first()
        lockState = repo.lockWallpaperState.first()
        assertEquals("wp_both", homeState.currentWallpaperId)
        assertEquals(9_000L, homeState.lastSetAt)
        assertEquals("wp_both", lockState.currentWallpaperId)
        assertEquals(9_000L, lockState.lastSetAt)
    }

    @Test
    fun manualRotateNow_resetsActiveTimerWithoutTouchingPausedOrDisabledSchedules() = runTest {
        val oldAnchor = baseMs - 10 * 3_600_000L
        var activeSchedule: RotationSchedule? = RotationSchedule(
            slotId = RotationScheduler.SLOT_HOME,
            playlistId = "pl_1",
            enabled = true,
            paused = false,
            target = WallpaperTarget.HOME,
            interval = RotationInterval.DAILY,
            wifiOnlyDownloads = true,
            batterySavingOnly = true,
            chargingOnly = false,
            avoidRecentCount = 2,
            recentAppliedIds = listOf("a"),
            lastAppliedId = "a",
            lastAppliedAt = oldAnchor,
            configuredAt = oldAnchor,
            nextApproximateRunAt = oldAnchor + 86_400_000L,
        )
        var resetCallbackSchedule: RotationSchedule? = null
        var recordedScreenTarget: WallpaperTarget? = null
        var recordedScreenId: String? = null
        var recordedScreenTs: Long? = null

        val activeExecutor = RotationExecutor(
            RotationDependencies(
                loadSchedule = { activeSchedule },
                saveSchedule = { activeSchedule = it },
                loadSettings = { AppSettings(rotationAmoledOnly = false, rotationAutoFetchAmoled = false) },
                loadPlaylist = { RotationPlaylist("pl_1", "Home", false, listOf("a", "b"), emptySet(), 1L) },
                loadLocalImages = { listOf(testWallpaper("a", "A"), testWallpaper("b", "B")) },
                fileExists = { true },
                isNetworkAllowed = { false },
                fetchAndDownloadAmoled = { null },
                applyWallpaper = { _, target -> ApplyWallpaperResult.Success("ok", target) },
                recordAppliedHistory = { _, _, _ -> },
                updateScreenState = { target, id, ts ->
                    recordedScreenTarget = target
                    recordedScreenId = id
                    recordedScreenTs = ts
                },
                onScheduleTimerReset = { schedule, _ -> resetCallbackSchedule = schedule },
                notifyApplied = { _, _ -> },
                refreshWidget = { _, _ -> },
                nowMs = { baseMs },
                timeZone = utc,
            ),
        )

        val outcome = activeExecutor.execute(
            ignoreScheduleWindow = true,
            ignoreEnabledState = true,
            persistSchedule = false,
            persistRotationProgress = true,
            resetActiveTimerOnManualRun = true,
        )
        assertTrue(outcome is RotationExecutionOutcome.Applied)
        assertEquals(WallpaperTarget.HOME, recordedScreenTarget)
        assertEquals("b", recordedScreenId)
        assertEquals(baseMs, recordedScreenTs)
        assertEquals(baseMs, activeSchedule?.configuredAt)
        assertEquals(baseMs + 86_400_000L, activeSchedule?.nextApproximateRunAt)
        assertEquals(baseMs, resetCallbackSchedule?.configuredAt)

        // Paused schedule should advance image & ScreenWallpaperState without resuming or resetting timer
        var pausedSchedule: RotationSchedule? = activeSchedule?.copy(
            slotId = RotationScheduler.SLOT_LOCK,
            target = WallpaperTarget.LOCK,
            paused = true,
            configuredAt = oldAnchor,
            nextApproximateRunAt = null,
        )
        var pausedResetCalled = false
        val pausedExecutor = RotationExecutor(
            RotationDependencies(
                loadSchedule = { pausedSchedule },
                saveSchedule = { pausedSchedule = it },
                loadSettings = { AppSettings(rotationAmoledOnly = false, rotationAutoFetchAmoled = false) },
                loadPlaylist = { RotationPlaylist("pl_1", "Lock", false, listOf("a", "b"), emptySet(), 1L) },
                loadLocalImages = { listOf(testWallpaper("a", "A"), testWallpaper("b", "B")) },
                fileExists = { true },
                isNetworkAllowed = { false },
                fetchAndDownloadAmoled = { null },
                applyWallpaper = { _, target -> ApplyWallpaperResult.Success("ok", target) },
                recordAppliedHistory = { _, _, _ -> },
                updateScreenState = { _, _, _ -> },
                onScheduleTimerReset = { _, _ -> pausedResetCalled = true },
                notifyApplied = { _, _ -> },
                refreshWidget = { _, _ -> },
                nowMs = { baseMs },
                timeZone = utc,
            ),
        )
        val pausedOutcome = pausedExecutor.execute(
            ignoreScheduleWindow = true,
            ignoreEnabledState = true,
            persistSchedule = false,
            persistRotationProgress = true,
            resetActiveTimerOnManualRun = true,
        )
        assertTrue(pausedOutcome is RotationExecutionOutcome.Applied)
        assertFalse(pausedResetCalled)
        assertTrue(pausedSchedule!!.paused)
        assertNull(pausedSchedule!!.nextApproximateRunAt)
    }

    @Test
    fun distinctBothPartialFailure_persistsHomeStateAndHistoryWhenLockFails() = runTest {
        var savedSchedule: RotationSchedule? = RotationSchedule(
            slotId = RotationScheduler.SLOT_HOME,
            playlistId = "pl_dual",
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
            distinctHomeAndLock = true,
            lastHomeAppliedId = "prev_home",
            lastLockAppliedId = "prev_lock",
        )
        val historyRecorded = mutableListOf<Pair<String, WallpaperTarget>>()
        val screenStatesRecorded = mutableListOf<Triple<WallpaperTarget, String, Long>>()
        var notifiedTitle: String? = null
        var widgetTitle: String? = null

        val executor = RotationExecutor(
            RotationDependencies(
                loadSchedule = { savedSchedule },
                saveSchedule = { savedSchedule = it },
                loadSettings = { AppSettings(rotationAmoledOnly = false, rotationAutoFetchAmoled = false) },
                loadPlaylist = { RotationPlaylist("pl_dual", "Dual", false, listOf("a", "b"), emptySet(), 1L) },
                loadLocalImages = { listOf(testWallpaper("a", "Home Alpha"), testWallpaper("b", "Lock Beta")) },
                fileExists = { true },
                isNetworkAllowed = { false },
                fetchAndDownloadAmoled = { null },
                applyWallpaper = { _, target ->
                    if (target == WallpaperTarget.HOME) {
                        ApplyWallpaperResult.Success("Home updated", WallpaperTarget.HOME)
                    } else {
                        ApplyWallpaperResult.Error("Lock screen locked by device policy")
                    }
                },
                recordAppliedHistory = { id, target, _ -> historyRecorded += id to target },
                updateScreenState = { target, id, ts -> screenStatesRecorded += Triple(target, id, ts) },
                notifyApplied = { _, title -> notifiedTitle = title },
                refreshWidget = { title, _ -> widgetTitle = title },
                nowMs = { baseMs },
                timeZone = utc,
            ),
        )

        val outcome = executor.execute()
        assertTrue(outcome is RotationExecutionOutcome.Applied)
        val applied = outcome as RotationExecutionOutcome.Applied
        assertEquals("a", applied.wallpaperId)
        assertNull(applied.secondaryWallpaperId)
        assertEquals(WallpaperTarget.HOME, applied.appliedTarget)
        assertEquals("Lock screen locked by device policy", applied.partialError)

        // Home persisted, Lock untouched
        assertEquals(listOf("a" to WallpaperTarget.HOME), historyRecorded)
        assertEquals(listOf(Triple(WallpaperTarget.HOME, "a", baseMs)), screenStatesRecorded)
        assertEquals("a", savedSchedule?.lastHomeAppliedId)
        assertEquals("prev_lock", savedSchedule?.lastLockAppliedId)
        assertEquals("a", savedSchedule?.lastAppliedId)
        assertEquals(baseMs, savedSchedule?.lastAppliedAt)
        assertEquals("Home Alpha", notifiedTitle)
        assertEquals("Home Alpha", widgetTitle)
    }

    @Test
    fun resolveScheduleForSave_preservesTimerOnUnrelatedEditsAndResetsOnIntervalChange() {
        val t0 = baseMs
        val t1 = baseMs + 3 * 3_600_000L
        val original = RotationSchedule(
            slotId = RotationScheduler.SLOT_HOME,
            playlistId = "pl_1",
            enabled = true,
            paused = false,
            target = WallpaperTarget.HOME,
            interval = RotationInterval.DAILY,
            wifiOnlyDownloads = true,
            batterySavingOnly = true,
            chargingOnly = false,
            avoidRecentCount = 3,
            recentAppliedIds = emptyList(),
            lastAppliedId = null,
            lastAppliedAt = null,
            configuredAt = t0,
            nextApproximateRunAt = t0 + 86_400_000L,
        )

        // Editing playlist, wifiOnly, chargingOnly, avoidRecentCount keeps t0 & nextRun intact
        val unrelatedEdit = RotationLogic.resolveScheduleForSave(
            previous = original,
            incoming = original.copy(
                playlistId = "pl_2",
                wifiOnlyDownloads = false,
                chargingOnly = true,
                avoidRecentCount = 5,
            ),
            nowMs = t1,
            timeZone = utc,
        )
        assertEquals(t0, unrelatedEdit.configuredAt)
        assertEquals(t0 + 86_400_000L, unrelatedEdit.nextApproximateRunAt)
        assertEquals("pl_2", unrelatedEdit.playlistId)

        // Changing interval resets anchor to t1 and recalculates next run
        val intervalEdit = RotationLogic.resolveScheduleForSave(
            previous = original,
            incoming = original.copy(interval = RotationInterval.ONE_HOUR),
            nowMs = t1,
            timeZone = utc,
        )
        assertEquals(t1, intervalEdit.configuredAt)
        assertEquals(t1 + 3_600_000L, intervalEdit.nextApproximateRunAt)
    }

    @Test
    fun autoRotationScreen_savePreservesTimerWhenEditingUnrelatedSettings() {
        val t0 = baseMs
        val t1 = baseMs + 2 * 3_600_000L
        val homePl = RotationPlaylist("pl_1", "OLED", false, listOf("w1"), emptySet(), 1L)
        val existingSchedule = RotationSchedule(
            slotId = RotationScheduler.SLOT_HOME,
            playlistId = "pl_1",
            enabled = true,
            paused = false,
            target = WallpaperTarget.HOME,
            interval = RotationInterval.DAILY,
            wifiOnlyDownloads = true,
            batterySavingOnly = true,
            chargingOnly = false,
            avoidRecentCount = 3,
            recentAppliedIds = emptyList(),
            lastAppliedId = "w1",
            lastAppliedAt = t0,
            configuredAt = t0,
            nextApproximateRunAt = t0 + 86_400_000L,
        )
        var savedSchedule: RotationSchedule? = null

        composeRule.setContent {
            KromaTheme(themeMode = ThemeMode.AMOLED, dynamicColor = false) {
                AutoRotationScreen(
                    localItems = listOf(testWallpaper("w1", "OLED Void")),
                    playlists = listOf(homePl),
                    schedule = existingSchedule,
                    nowMsProvider = { t1 },
                    amoledOnly = false,
                    autoFetchAmoled = false,
                    onSetAmoledOnly = {},
                    onSetAutoFetchAmoled = {},
                    onSave = { _, _ -> },
                    onSaveSlot = { _, _, sch -> savedSchedule = sch },
                    onDeletePlaylist = {},
                    onAdvanceNow = {},
                    onTogglePause = {},
                    onBack = {},
                )
            }
        }

        // Toggle unrelated Wi-Fi switch and save
        composeRule.onNodeWithTag("auto_rotation_screen")
            .performScrollToNode(hasTestTag("auto_rotation_wifi_switch"))
        composeRule.onNodeWithTag("auto_rotation_wifi_switch").performClick()

        composeRule.onNodeWithTag("auto_rotation_screen")
            .performScrollToNode(hasTestTag("auto_rotation_save_button"))
        composeRule.onNodeWithTag("auto_rotation_save_button").performClick()

        assertNotNull(savedSchedule)
        assertFalse(savedSchedule!!.wifiOnlyDownloads)
        assertEquals(t0, savedSchedule!!.configuredAt)
        assertEquals(t0 + 86_400_000L, savedSchedule!!.nextApproximateRunAt)
    }

    @Test
    fun workManagerScheduling_enqueuesAndCancelsHomeAndLockIndependently() {
        if (!WorkManager.isInitialized()) {
            WorkManager.initialize(context, Configuration.Builder().build())
        }
        val wm = WorkManager.getInstance(context)

        val homeSchedule = RotationSchedule(
            slotId = RotationScheduler.SLOT_HOME,
            playlistId = "pl_h",
            enabled = true,
            paused = false,
            target = WallpaperTarget.HOME,
            interval = RotationInterval.DAILY,
            wifiOnlyDownloads = true,
            batterySavingOnly = false,
            chargingOnly = false,
            avoidRecentCount = 3,
            recentAppliedIds = emptyList(),
            lastAppliedId = null,
            lastAppliedAt = null,
            configuredAt = baseMs,
            nextApproximateRunAt = baseMs + 86_400_000L,
        )
        val lockSchedule = RotationSchedule(
            slotId = RotationScheduler.SLOT_LOCK,
            playlistId = "pl_l",
            enabled = true,
            paused = false,
            target = WallpaperTarget.LOCK,
            interval = RotationInterval.ONE_HOUR,
            wifiOnlyDownloads = true,
            batterySavingOnly = false,
            chargingOnly = false,
            avoidRecentCount = 2,
            recentAppliedIds = emptyList(),
            lastAppliedId = null,
            lastAppliedAt = null,
            configuredAt = baseMs,
            nextApproximateRunAt = baseMs + 3_600_000L,
        )

        RotationScheduler.scheduleOrUpdate(context, homeSchedule, RotationScheduler.SLOT_HOME, nowMs = baseMs)
        RotationScheduler.scheduleOrUpdate(context, lockSchedule, RotationScheduler.SLOT_LOCK, nowMs = baseMs)

        val homeInfos = wm.getWorkInfosForUniqueWork(RotationScheduler.UNIQUE_WORK_HOME).get()
        val lockInfos = wm.getWorkInfosForUniqueWork(RotationScheduler.UNIQUE_WORK_LOCK).get()
        assertEquals(WorkInfo.State.ENQUEUED, homeInfos.first().state)
        assertEquals(WorkInfo.State.ENQUEUED, lockInfos.first().state)

        // Disabling Lock must cancel only Lock work, keeping Home enqueued
        RotationScheduler.scheduleOrUpdate(
            context,
            lockSchedule.copy(enabled = false, nextApproximateRunAt = null),
            RotationScheduler.SLOT_LOCK,
            nowMs = baseMs,
        )

        val homeAfter = wm.getWorkInfosForUniqueWork(RotationScheduler.UNIQUE_WORK_HOME).get()
        val lockAfter = wm.getWorkInfosForUniqueWork(RotationScheduler.UNIQUE_WORK_LOCK).get()
        assertEquals(WorkInfo.State.ENQUEUED, homeAfter.first().state)
        assertEquals(WorkInfo.State.CANCELLED, lockAfter.first().state)
    }

    @Test
    fun settingsScreen_displaysHomeAndLockRotationSummariesWithoutLegacyInlineSwitches() {
        var openClicked = false
        val homeSchedule = RotationSchedule(
            slotId = RotationScheduler.SLOT_HOME,
            playlistId = "pl_h",
            enabled = true,
            paused = false,
            target = WallpaperTarget.HOME,
            interval = RotationInterval.DAILY,
            wifiOnlyDownloads = true,
            batterySavingOnly = true,
            chargingOnly = false,
            avoidRecentCount = 3,
            recentAppliedIds = emptyList(),
            lastAppliedId = null,
            lastAppliedAt = null,
            configuredAt = baseMs,
            nextApproximateRunAt = baseMs + 86_400_000L,
        )
        val lockSchedule = RotationSchedule(
            slotId = RotationScheduler.SLOT_LOCK,
            playlistId = "pl_l",
            enabled = true,
            paused = true,
            target = WallpaperTarget.LOCK,
            interval = RotationInterval.ONE_HOUR,
            wifiOnlyDownloads = true,
            batterySavingOnly = true,
            chargingOnly = false,
            avoidRecentCount = 2,
            recentAppliedIds = emptyList(),
            lastAppliedId = null,
            lastAppliedAt = null,
            configuredAt = baseMs,
            nextApproximateRunAt = null,
        )

        composeRule.setContent {
            KromaTheme(themeMode = ThemeMode.AMOLED, dynamicColor = false) {
                SettingsScreen(
                    settings = AppSettings(),
                    schedule = homeSchedule,
                    lockSchedule = lockSchedule,
                    cacheBytes = 0L,
                    managedStorageBytes = 0L,
                    communityConfigured = false,
                    onSetThemeMode = {},
                    onSetDynamicColor = {},
                    onSetGridDensity = {},
                    onSetDownloadQuality = {},
                    onSetWifiOnly = {},
                    onSetPreferredTarget = {},
                    onOpenAutoChanger = { openClicked = true },
                    onSetNotificationDownloads = {},
                    onSetNotificationDaily = {},
                    onSetNotificationRotation = {},
                    onSetQuietHours = { _, _, _ -> },
                    onSetParallax = { _, _, _ -> },
                    onClearCache = {},
                    onOpenCommunity = {},
                )
            }
        }

        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("open_auto_changer_button"))
        composeRule.onNodeWithText("Home Screen").assertIsDisplayed()
        composeRule.onNodeWithText("Lock Screen").assertIsDisplayed()
        composeRule.onNodeWithText("Paused · 1 hour").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_rotation_ONE_HOUR").assertDoesNotExist()

        composeRule.onNodeWithTag("open_auto_changer_button").performClick()
        assertTrue(openClicked)
    }

    @Test
    fun collectionRotationPlanner_createsDistinctSlotOwnedPlaylistsForHomeAndLock() {
        val collection = com.example.domain.model.UserCollection(
            id = "album_42",
            name = "Deep Space",
            description = "",
            createdAt = baseMs,
            updatedAt = baseMs,
            sortOrder = 0,
            itemCount = 2,
        )
        val items = listOf(testWallpaper("a", "A"), testWallpaper("b", "B"))
        val homePlan = com.example.app.CollectionRotationPlanner.buildPlan(
            collection = collection,
            items = items,
            existingPlaylist = null,
            existingSchedule = null,
            defaultTarget = WallpaperTarget.HOME,
            defaultWifiOnly = true,
            currentAmoledOnly = false,
            nowMs = baseMs,
            fileExists = { true },
            slotId = RotationScheduler.SLOT_HOME,
        )
        val lockPlan = com.example.app.CollectionRotationPlanner.buildPlan(
            collection = collection,
            items = items,
            existingPlaylist = null,
            existingSchedule = null,
            defaultTarget = WallpaperTarget.LOCK,
            defaultWifiOnly = true,
            currentAmoledOnly = false,
            nowMs = baseMs,
            fileExists = { true },
            slotId = RotationScheduler.SLOT_LOCK,
        )

        assertTrue(homePlan.playlist.id != lockPlan.playlist.id)
        assertEquals("album_42", RotationScheduler.collectionIdFromPlaylistId(homePlan.playlist.id))
        assertEquals("album_42", RotationScheduler.collectionIdFromPlaylistId(lockPlan.playlist.id))
        assertEquals(RotationScheduler.SLOT_HOME, RotationScheduler.ownerSlotForPlaylistId(homePlan.playlist.id))
        assertEquals(RotationScheduler.SLOT_LOCK, RotationScheduler.ownerSlotForPlaylistId(lockPlan.playlist.id))
        assertEquals(WallpaperTarget.HOME, homePlan.schedule.target)
        assertEquals(WallpaperTarget.LOCK, lockPlan.schedule.target)
        assertFalse(homePlan.schedule.distinctHomeAndLock)
        assertFalse(lockPlan.schedule.distinctHomeAndLock)
    }

    @Test
    fun autoRotationScreen_editingHomeWhenSharingLegacyPlaylist_forksHomePlaylistLeavingLockUntouched() {
        val sharedLegacy = RotationPlaylist(
            id = "col_shared",
            title = "Shared Album",
            isShuffle = false,
            itemIds = listOf("w1", "w2"),
            excludedIds = emptySet(),
            createdAt = baseMs,
        )
        val homeSchedule = RotationSchedule(
            slotId = RotationScheduler.SLOT_HOME,
            playlistId = "col_shared",
            enabled = true,
            paused = false,
            target = WallpaperTarget.HOME,
            interval = RotationInterval.DAILY,
            wifiOnlyDownloads = true,
            batterySavingOnly = true,
            chargingOnly = false,
            avoidRecentCount = 3,
            recentAppliedIds = emptyList(),
            lastAppliedId = "w1",
            lastAppliedAt = baseMs,
            configuredAt = baseMs,
            nextApproximateRunAt = baseMs + 86_400_000L,
        )
        val lockSchedule = homeSchedule.copy(
            slotId = RotationScheduler.SLOT_LOCK,
            target = WallpaperTarget.LOCK,
            interval = RotationInterval.ONE_HOUR,
            nextApproximateRunAt = baseMs + 3_600_000L,
        )
        var savedSlotId: Int? = null
        var savedPlaylist: RotationPlaylist? = null
        var savedSchedule: RotationSchedule? = null

        composeRule.setContent {
            KromaTheme(themeMode = ThemeMode.AMOLED, dynamicColor = false) {
                AutoRotationScreen(
                    localItems = listOf(testWallpaper("w1", "One"), testWallpaper("w2", "Two")),
                    playlists = listOf(sharedLegacy),
                    schedule = homeSchedule,
                    lockSchedule = lockSchedule,
                    nowMsProvider = { baseMs + 1_000L },
                    amoledOnly = false,
                    autoFetchAmoled = false,
                    onSetAmoledOnly = {},
                    onSetAutoFetchAmoled = {},
                    onSave = { _, _ -> },
                    onSaveSlot = { slotId, pl, sch ->
                        savedSlotId = slotId
                        savedPlaylist = pl
                        savedSchedule = sch
                    },
                    onDeletePlaylist = {},
                    onAdvanceNow = {},
                    onTogglePause = {},
                    onBack = {},
                )
            }
        }

        // Switch Home from sequential to shuffle and save
        composeRule.onNodeWithTag("auto_rotation_screen")
            .performScrollToNode(hasTestTag("auto_rotation_mode_shuffle"))
        composeRule.onNodeWithTag("auto_rotation_mode_shuffle").performClick()

        composeRule.onNodeWithTag("auto_rotation_screen")
            .performScrollToNode(hasTestTag("auto_rotation_save_button"))
        composeRule.onNodeWithTag("auto_rotation_save_button").performClick()

        assertEquals(RotationScheduler.SLOT_HOME, savedSlotId)
        assertNotNull(savedPlaylist)
        assertEquals(RotationScheduler.slotPlaylistId("col_shared", RotationScheduler.SLOT_HOME), savedPlaylist!!.id)
        assertTrue(savedPlaylist!!.isShuffle)
        assertEquals(savedPlaylist!!.id, savedSchedule!!.playlistId)
        assertEquals(WallpaperTarget.HOME, savedSchedule!!.target)
        assertFalse(savedSchedule!!.distinctHomeAndLock)
        // Lock's legacy playlist object remains untouched (sequential)
        assertEquals("col_shared", lockSchedule.playlistId)
        assertFalse(sharedLegacy.isShuffle)
    }

    @Test
    fun rotationNotifications_areDisabledAndNeverPosted() {
        assertFalse(AppSettings().notificationsRotation)

        val helper = com.example.platform.notification.KromaNotificationHelper(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        val beforeCount = nm.activeNotifications.size
        helper.notifyRotationApplied(AppSettings(notificationsRotation = true, quietHoursEnabled = false), "Aurora")
        assertEquals(beforeCount, nm.activeNotifications.size)

        composeRule.setContent {
            KromaTheme(themeMode = ThemeMode.AMOLED, dynamicColor = false) {
                SettingsScreen(
                    settings = AppSettings(),
                    schedule = null,
                    cacheBytes = 0L,
                    managedStorageBytes = 0L,
                    communityConfigured = false,
                    onSetThemeMode = {},
                    onSetDynamicColor = {},
                    onSetGridDensity = {},
                    onSetDownloadQuality = {},
                    onSetWifiOnly = {},
                    onSetPreferredTarget = {},
                    onOpenAutoChanger = {},
                    onSetNotificationDownloads = {},
                    onSetNotificationDaily = {},
                    onSetNotificationRotation = {},
                    onSetQuietHours = { _, _, _ -> },
                    onSetParallax = { _, _, _ -> },
                    onClearCache = {},
                    onOpenCommunity = {},
                )
            }
        }
        composeRule.onNodeWithText("Auto-changer updates").assertDoesNotExist()
    }
}
