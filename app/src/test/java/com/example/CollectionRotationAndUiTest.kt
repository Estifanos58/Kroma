package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.app.CollectionRotationPlanner
import com.example.core.database.KromaDatabase
import com.example.data.local.toEntity
import com.example.data.repository.LocalLibraryRepository
import com.example.domain.model.LicenseInfo
import com.example.domain.model.MediaType
import com.example.domain.model.RotationInterval
import com.example.domain.model.RotationPlaylist
import com.example.domain.model.RotationSchedule
import com.example.domain.model.SourceBadge
import com.example.domain.model.ThemeMode
import com.example.domain.model.UserCollection
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperOrientation
import com.example.domain.model.WallpaperTarget
import com.example.feature.library.CollectionDetailScreen
import com.example.feature.library.LibraryScreen
import com.example.feature.rotation.AutoRotationScreen
import com.example.ui.theme.KromaTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CollectionRotationAndUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: KromaDatabase
    private lateinit var repo: LocalLibraryRepository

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
        localFilePath: String? = null,
        dominantColor: String? = "#101218",
        tags: List<String> = emptyList(),
        categoryIds: List<String> = emptyList(),
    ) = Wallpaper(
        id = id,
        providerId = "openverse",
        providerItemId = id,
        mediaType = MediaType.IMAGE,
        title = title,
        description = "Test artwork",
        creator = "Artist",
        thumbnailUri = "https://example.org/$id.jpg",
        previewUri = "https://example.org/$id.jpg",
        downloadUri = "https://example.org/$id.jpg",
        sourcePageUri = "https://example.org/$id",
        mimeType = "image/jpeg",
        width = 1440,
        height = 3120,
        orientation = WallpaperOrientation.PORTRAIT,
        fileSizeBytes = 1024L,
        dominantColor = dominantColor,
        tags = tags,
        categoryIds = categoryIds,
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
        localFilePath = localFilePath,
    )

    @Test
    fun addWallpapersToCollection_upsertsWallpaperAndPreservesAppendOrder() = runTest {
        val colId = repo.createCollection("Night Peaks", "Favorites")
        val wp1 = testWallpaper("wp_1", "First Ridge")
        val wp2 = testWallpaper("wp_2", "Second Ridge")

        // Add without ever pre-inserting into wallpaperDao
        repo.addWallpapersToCollection(colId, listOf(wp1))
        repo.addWallpapersToCollection(colId, listOf(wp2, wp1))

        val items = repo.observeCollectionMedia(colId).first()
        assertEquals(listOf("wp_1", "wp_2"), items.map { it.id })

        val col = repo.collections.first().first()
        assertEquals(2, col.itemCount)
        // Most recently added item becomes the collection cover thumbnail
        assertEquals("https://example.org/wp_2.jpg", col.coverUri)
    }

    @Test
    fun addWallpapersToCollection_preservesExistingLocalFilePath() = runTest {
        val colId = repo.createCollection("Downloaded Keep")
        val downloaded = testWallpaper("wp_dl", "Peak", localFilePath = "/data/user/0/kroma/files/downloads/wp_dl.jpg")
        db.wallpaperDao().upsert(downloaded.toEntity())

        // Re-add from an online feed card whose localFilePath is null
        val onlineCard = downloaded.copy(localFilePath = null)
        repo.addWallpapersToCollection(colId, listOf(onlineCard))

        val saved = db.wallpaperDao().getById("wp_dl")
        assertEquals("/data/user/0/kroma/files/downloads/wp_dl.jpg", saved?.localFilePath)
    }

    @Test
    fun collectionRotationPlanner_disablesAmoledOnlyWhenBrightPhotosIncluded() {
        val col = UserCollection(
            id = "c_bright",
            name = "Sunny Landscapes",
            description = "",
            createdAt = 1L,
            updatedAt = 1L,
            sortOrder = 0,
            isSystemCollection = false,
            itemCount = 2,
            coverUri = null,
        )
        val offlinePath = "/tmp/fake_local.jpg"
        val items = listOf(
            testWallpaper("b1", "Sunlit Meadow", localFilePath = offlinePath, dominantColor = "#F5E6A3"),
            testWallpaper("b2", "Coastal Cliff", localFilePath = null, dominantColor = "#DDEEFF"),
        )

        val plan = CollectionRotationPlanner.buildPlan(
            collection = col,
            items = items,
            existingPlaylist = null,
            existingSchedule = null,
            defaultTarget = WallpaperTarget.HOME,
            defaultWifiOnly = true,
            currentAmoledOnly = true,
            nowMs = 1000L,
            fileExists = { it == offlinePath },
        )

        assertEquals("col_c_bright", plan.playlist.id)
        assertEquals("Sunny Landscapes", plan.playlist.title)
        assertEquals(listOf("b1", "b2"), plan.playlist.itemIds)
        assertEquals("col_c_bright", plan.schedule.playlistId)
        assertEquals(1, plan.offlineReadyCount)
        assertEquals(1, plan.onlineOnlyCount)
        assertTrue(plan.shouldDisableAmoledOnly)
    }

    @Test
    fun collectionRotationPlanner_keepsAmoledOnlyForAllDarkCollection() {
        val col = UserCollection(
            id = "c_dark",
            name = "Void",
            description = "",
            createdAt = 1L,
            updatedAt = 1L,
            sortOrder = 0,
            isSystemCollection = false,
            itemCount = 1,
            coverUri = null,
        )
        val items = listOf(
            testWallpaper("d1", "True Black Dune", dominantColor = "#030305", categoryIds = listOf("dark_amoled")),
        )

        val plan = CollectionRotationPlanner.buildPlan(
            collection = col,
            items = items,
            existingPlaylist = null,
            existingSchedule = null,
            defaultTarget = WallpaperTarget.BOTH,
            defaultWifiOnly = true,
            currentAmoledOnly = true,
            nowMs = 1000L,
            fileExists = { false },
        )

        assertFalse(plan.shouldDisableAmoledOnly)
        assertEquals(0, plan.offlineReadyCount)
        assertEquals(1, plan.onlineOnlyCount)
    }

    @Test
    fun collectionDetailScreen_triggersSetRemoveDownloadAndRotate() {
        val col = UserCollection(
            id = "c1",
            name = "My Picks",
            description = "Curated album",
            createdAt = 1L,
            updatedAt = 1L,
            sortOrder = 0,
            isSystemCollection = false,
            itemCount = 1,
            coverUri = null,
        )
        val wp = testWallpaper("wp_online", "Alpine Dusk", localFilePath = null)
        var setClicked: Wallpaper? = null
        var removeId: String? = null
        var downloadAllClicked = false
        var rotateClicked = false

        composeRule.setContent {
            KromaTheme(themeMode = ThemeMode.AMOLED, dynamicColor = false) {
                CollectionDetailScreen(
                    collection = col,
                    items = listOf(wp),
                    availableCandidates = emptyList(),
                    rotationAmoledOnly = true,
                    isDownloadingAll = false,
                    onBack = {},
                    onWallpaperClick = {},
                    onPreviewAndSet = { setClicked = it },
                    onRemoveItem = { removeId = it },
                    onAddItems = {},
                    onDownloadAll = { downloadAllClicked = true },
                    onRotateCollection = { rotateClicked = true },
                )
            }
        }

        composeRule.onNodeWithText("My Picks").assertIsDisplayed()
        composeRule.onNodeWithTag("collection_download_all_button").performClick()
        assertTrue(downloadAllClicked)

        composeRule.onNodeWithTag("collection_rotate_button").performClick()
        assertTrue(rotateClicked)

        composeRule.onNodeWithTag("collection_detail_screen")
            .performScrollToNode(hasTestTag("collection_item_set_wp_online"))
        composeRule.onNodeWithTag("collection_item_set_wp_online").performClick()
        assertEquals("wp_online", setClicked?.id)

        composeRule.onNodeWithTag("collection_detail_screen")
            .performScrollToNode(hasTestTag("collection_item_remove_wp_online"))
        composeRule.onNodeWithTag("collection_item_remove_wp_online").performClick()
        assertEquals("wp_online", removeId)
    }

    @Test
    fun libraryCollectionsTab_opensCollectionAndTriggersRotate() {
        val col = UserCollection(
            id = "col_ui_1",
            name = "Desk Setups",
            description = "Minimalist",
            createdAt = 1L,
            updatedAt = 1L,
            sortOrder = 0,
            isSystemCollection = false,
            itemCount = 3,
            coverUri = null,
        )
        var opened: UserCollection? = null
        var rotated: UserCollection? = null

        composeRule.setContent {
            KromaTheme(themeMode = ThemeMode.AMOLED, dynamicColor = false) {
                LibraryScreen(
                    favorites = emptyList(),
                    downloads = emptyList(),
                    localMedia = emptyList(),
                    collections = listOf(col),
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
                    onOpenCollection = { opened = it },
                    onRotateCollection = { rotated = it },
                    onExportCollectionsToUri = {},
                    onRestoreCollectionsFromUri = {},
                    onOpenAutoRotation = {},
                    initialTab = 3,
                )
            }
        }

        composeRule.onNodeWithTag("collection_card_col_ui_1").assertIsDisplayed().performClick()
        assertEquals("col_ui_1", opened?.id)

        composeRule.onNodeWithTag("collection_rotate_col_ui_1").performClick()
        assertEquals("col_ui_1", rotated?.id)
    }

    @Test
    fun autoRotationScreen_preservesCollectionItemsAndShowsOnlineOnlyDownloadAction() {
        val colPlaylist = RotationPlaylist(
            id = "col_album1",
            title = "Album One",
            isShuffle = false,
            itemIds = listOf("local_a", "online_b"),
            excludedIds = emptySet(),
            createdAt = 1L,
        )
        val schedule = RotationSchedule(
            playlistId = "col_album1",
            enabled = true,
            paused = false,
            target = WallpaperTarget.BOTH,
            interval = RotationInterval.DAILY,
            wifiOnlyDownloads = true,
            batterySavingOnly = true,
            chargingOnly = false,
            avoidRecentCount = 2,
            recentAppliedIds = emptyList(),
            lastAppliedId = null,
            lastAppliedAt = null,
            nextApproximateRunAt = null,
        )
        val localItems = listOf(
            testWallpaper("local_a", "In Album"),
            testWallpaper("unrelated_c", "Unrelated Local"),
        )
        var savedPlaylist: RotationPlaylist? = null
        var downloadTriggeredFor: String? = null

        composeRule.setContent {
            KromaTheme(themeMode = ThemeMode.AMOLED, dynamicColor = false) {
                AutoRotationScreen(
                    localItems = localItems,
                    playlists = listOf(colPlaylist),
                    schedule = schedule,
                    amoledOnly = false,
                    autoFetchAmoled = false,
                    onSetAmoledOnly = {},
                    onSetAutoFetchAmoled = {},
                    onSave = { pl, _ -> savedPlaylist = pl },
                    onDeletePlaylist = {},
                    onAdvanceNow = {},
                    onTogglePause = {},
                    onBack = {},
                    onDownloadCollectionOffline = { downloadTriggeredFor = it },
                )
            }
        }

        composeRule.onNodeWithTag("auto_rotation_screen")
            .performScrollToNode(hasTestTag("auto_rotation_download_collection_button"))
        composeRule.onNodeWithTag("auto_rotation_download_collection_button").performClick()
        assertEquals("album1", downloadTriggeredFor)

        composeRule.onNodeWithTag("auto_rotation_screen")
            .performScrollToNode(hasTestTag("auto_rotation_save_button"))
        composeRule.onNodeWithTag("auto_rotation_save_button").performClick()

        // Must preserve collection membership (local_a + pending online_b) and NOT append unrelated_c
        assertEquals(listOf("local_a", "online_b"), savedPlaylist?.itemIds)
    }

    @Test
    fun collectionDetailScreen_showsRotateDifferentButtonWithTwoImages() {
        val col = UserCollection(
            id = "c2",
            name = "Dual Album",
            description = "",
            createdAt = 1L,
            updatedAt = 1L,
            sortOrder = 0,
            isSystemCollection = false,
            itemCount = 2,
            coverUri = null,
        )
        var distinctClicked = false
        composeRule.setContent {
            KromaTheme(themeMode = ThemeMode.AMOLED, dynamicColor = false) {
                CollectionDetailScreen(
                    collection = col,
                    items = listOf(testWallpaper("w1", "One"), testWallpaper("w2", "Two")),
                    availableCandidates = emptyList(),
                    rotationAmoledOnly = false,
                    isDownloadingAll = false,
                    onBack = {},
                    onWallpaperClick = {},
                    onPreviewAndSet = {},
                    onRemoveItem = {},
                    onAddItems = {},
                    onDownloadAll = {},
                    onRotateCollection = {},
                    onRotateCollectionDistinct = { distinctClicked = true },
                )
            }
        }

        composeRule.onNodeWithTag("collection_rotate_distinct_button").assertIsDisplayed().performClick()
        assertTrue(distinctClicked)
    }

    @Test
    fun autoRotationScreen_displaysIndependentHomeAndLockCardsWithPreviewsElapsedAndNextRun() {
        val now = 1_766_010_000_000L
        val homeWp = testWallpaper("w1", "Home Sunset", localFilePath = null)
        val lockWp = testWallpaper("w2", "Lock Nebula", localFilePath = null)
        val homePl = RotationPlaylist("pl_h", "Home Mix", false, listOf("w1", "w2"), emptySet(), 1L)
        val lockPl = RotationPlaylist("pl_l", "Lock Mix", true, listOf("w2", "w1"), emptySet(), 1L)
        val homeSchedule = RotationSchedule(
            slotId = com.example.platform.scheduling.RotationScheduler.SLOT_HOME,
            playlistId = "pl_h",
            enabled = true,
            paused = false,
            target = WallpaperTarget.HOME,
            interval = RotationInterval.DAILY,
            wifiOnlyDownloads = true,
            batterySavingOnly = true,
            chargingOnly = false,
            avoidRecentCount = 3,
            recentAppliedIds = listOf("w1"),
            lastAppliedId = "w1",
            lastAppliedAt = now - 2 * 3_600_000L,
            configuredAt = now - 2 * 3_600_000L,
            nextApproximateRunAt = now + 22 * 3_600_000L,
        )
        val lockSchedule = RotationSchedule(
            slotId = com.example.platform.scheduling.RotationScheduler.SLOT_LOCK,
            playlistId = "pl_l",
            enabled = true,
            paused = false,
            target = WallpaperTarget.LOCK,
            interval = RotationInterval.ONE_HOUR,
            wifiOnlyDownloads = true,
            batterySavingOnly = false,
            chargingOnly = false,
            avoidRecentCount = 2,
            recentAppliedIds = listOf("w2"),
            lastAppliedId = "w2",
            lastAppliedAt = now - 15 * 60_000L,
            configuredAt = now - 15 * 60_000L,
            nextApproximateRunAt = now + 45 * 60_000L,
        )

        composeRule.setContent {
            KromaTheme(themeMode = ThemeMode.AMOLED, dynamicColor = false) {
                AutoRotationScreen(
                    localItems = listOf(homeWp, lockWp),
                    playlists = listOf(homePl, lockPl),
                    schedule = homeSchedule,
                    lockSchedule = lockSchedule,
                    homeState = com.example.domain.model.ScreenWallpaperState(
                        screen = WallpaperTarget.HOME,
                        currentWallpaperId = "w1",
                        lastSetAt = now - 2 * 3_600_000L,
                    ),
                    lockState = com.example.domain.model.ScreenWallpaperState(
                        screen = WallpaperTarget.LOCK,
                        currentWallpaperId = "w2",
                        lastSetAt = now - 15 * 60_000L,
                    ),
                    allWallpapers = listOf(homeWp, lockWp),
                    nowMsProvider = { now },
                    amoledOnly = false,
                    autoFetchAmoled = false,
                    onSetAmoledOnly = {},
                    onSetAutoFetchAmoled = {},
                    onSave = { _, _ -> },
                    onDeletePlaylist = {},
                    onAdvanceNow = {},
                    onTogglePause = {},
                    onBack = {},
                )
            }
        }

        composeRule.onNodeWithTag("home_wallpaper_preview").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Home Sunset").assertIsDisplayed()
        composeRule.onNodeWithText("Last set: 2h ago").assertIsDisplayed()
        composeRule.onNodeWithTag("home_next_rotation").assertIsDisplayed()

        composeRule.onNodeWithTag("auto_rotation_screen")
            .performScrollToNode(hasTestTag("rotation_slot_lock"))
        composeRule.onNodeWithTag("lock_wallpaper_preview").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Lock Nebula").assertIsDisplayed()
        composeRule.onNodeWithText("Last set: 15m ago").assertIsDisplayed()
        composeRule.onNodeWithTag("lock_next_rotation").assertIsDisplayed()
    }

    @Test
    fun databaseMigration1To2_addsDistinctHomeAndLockColumns() {
        val dbName = "kroma_mig_test_${System.nanoTime()}.db"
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
                scheduleWindowEndHour INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        sqlite.execSQL(
            "INSERT INTO rotation_schedule VALUES (1, 'col_1', 1, 0, 'BOTH', 'DAILY', 1, 1, 0, 3, 'a', 'a', 100, 200, 0, 24)",
        )
        val supportDb = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory()
            .create(
                androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
                    .name(dbName)
                    .callback(
                        object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(2) {
                            override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {}
                            override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                        },
                    )
                    .build(),
            ).writableDatabase
        KromaDatabase.MIGRATION_1_2.migrate(supportDb)
        supportDb.query("SELECT playlistId, distinctHomeAndLock, lastHomeAppliedId, lastLockAppliedId FROM rotation_schedule WHERE id = 1").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("col_1", c.getString(0))
            assertEquals(0, c.getInt(1))
            assertTrue(c.isNull(2))
            assertTrue(c.isNull(3))
        }
        supportDb.close()
        sqlite.close()
        context.deleteDatabase(dbName)
    }

    @Test
    fun databaseMigration2To3_addsConfiguredAtColumn() {
        val dbName = "kroma_mig23_test_${System.nanoTime()}.db"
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
                lastLockAppliedId TEXT
            )
            """.trimIndent(),
        )
        sqlite.execSQL(
            "INSERT INTO rotation_schedule VALUES (1, 'col_home', 1, 0, 'HOME', 'DAILY', 1, 1, 0, 3, 'a', 'a', 100, 200, 0, 24, 0, 'a', NULL)",
        )
        sqlite.execSQL(
            "INSERT INTO rotation_schedule VALUES (2, 'col_lock', 1, 0, 'LOCK', 'ONE_HOUR', 1, 1, 0, 3, 'b', 'b', 300, 400, 0, 24, 0, NULL, 'b')",
        )
        val supportDb = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory()
            .create(
                androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
                    .name(dbName)
                    .callback(
                        object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(3) {
                            override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {}
                            override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                        },
                    )
                    .build(),
            ).writableDatabase
        KromaDatabase.MIGRATION_2_3.migrate(supportDb)
        supportDb.query("SELECT id, playlistId, target, configuredAt FROM rotation_schedule ORDER BY id ASC").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(1, c.getInt(0))
            assertEquals("col_home", c.getString(1))
            assertEquals("HOME", c.getString(2))
            assertTrue(c.isNull(3))

            assertTrue(c.moveToNext())
            assertEquals(2, c.getInt(0))
            assertEquals("col_lock", c.getString(1))
            assertEquals("LOCK", c.getString(2))
            assertTrue(c.isNull(3))
        }
        supportDb.close()
        sqlite.close()
        context.deleteDatabase(dbName)
    }

    @Test
    fun autoRotationScreen_switchesBetweenHomeAndLockSlotsWithIndependentIntervalsAndSetTimes() {
        val homePl = RotationPlaylist("pl_home", "Home Mix", false, listOf("w1", "w2"), emptySet(), 1L)
        val lockPl = RotationPlaylist("pl_lock", "Lock Mix", false, listOf("w3", "w4"), emptySet(), 2L)
        val homeSch = RotationSchedule(
            slotId = com.example.platform.scheduling.RotationScheduler.SLOT_HOME,
            playlistId = "pl_home",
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
            configuredAt = 1_766_000_000_000L,
            nextApproximateRunAt = 1_766_086_400_000L,
        )
        val lockSch = RotationSchedule(
            slotId = com.example.platform.scheduling.RotationScheduler.SLOT_LOCK,
            playlistId = "pl_lock",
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
            configuredAt = 1_766_003_600_000L,
            nextApproximateRunAt = 1_766_007_200_000L,
        )
        var savedSlotId: Int? = null
        var savedPlaylistId: String? = null
        var savedSchedule: RotationSchedule? = null
        var rotatedSlotId: Int? = null

        composeRule.setContent {
            KromaTheme(themeMode = ThemeMode.AMOLED, dynamicColor = false) {
                AutoRotationScreen(
                    localItems = listOf(
                        testWallpaper("w1", "One"),
                        testWallpaper("w2", "Two"),
                        testWallpaper("w3", "Three"),
                        testWallpaper("w4", "Four"),
                    ),
                    playlists = listOf(homePl, lockPl),
                    schedule = homeSch,
                    lockSchedule = lockSch,
                    amoledOnly = false,
                    autoFetchAmoled = false,
                    onSetAmoledOnly = {},
                    onSetAutoFetchAmoled = {},
                    onSave = { _, _ -> },
                    onSaveSlot = { slotId, pl, sch ->
                        savedSlotId = slotId
                        savedPlaylistId = pl.id
                        savedSchedule = sch
                    },
                    onDeletePlaylist = {},
                    onAdvanceNow = {},
                    onAdvanceSlotNow = { rotatedSlotId = it },
                    onTogglePause = {},
                    onToggleSlotPause = {},
                    onBack = {},
                )
            }
        }

        // Starts on Home Screen slot
        composeRule.onNodeWithTag("rotation_slot_home").assertIsDisplayed()
        composeRule.onNodeWithTag("auto_rotation_screen")
            .performScrollToNode(hasTestTag("rotation_slot_lock"))
        composeRule.onNodeWithTag("rotation_slot_lock").assertIsDisplayed()
        composeRule.onNodeWithTag("auto_rotation_screen")
            .performScrollToNode(hasTestTag("auto_rotation_save_button"))
        composeRule.onNodeWithText("Save Home Schedule").assertIsDisplayed()

        // Switch to Lock Screen slot
        composeRule.onNodeWithTag("auto_rotation_screen")
            .performScrollToNode(hasTestTag("rotation_slot_lock"))
        composeRule.onNodeWithTag("rotation_slot_lock").performClick()
        composeRule.onNodeWithTag("lock_counting_from").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("lock_rotate_now_button").performScrollTo().performClick()
        assertEquals(com.example.platform.scheduling.RotationScheduler.SLOT_LOCK, rotatedSlotId)

        // Change Lock interval to 3 hours and save ONLY Lock slot
        composeRule.onNodeWithTag("auto_rotation_screen")
            .performScrollToNode(hasTestTag("auto_rotation_interval_THREE_HOURS"))
        composeRule.onNodeWithTag("auto_rotation_interval_THREE_HOURS").performClick()

        composeRule.onNodeWithTag("auto_rotation_screen")
            .performScrollToNode(hasTestTag("auto_rotation_save_button"))
        composeRule.onNodeWithText("Save Lock Schedule").assertIsDisplayed()
        composeRule.onNodeWithTag("auto_rotation_save_button").performClick()

        assertEquals(com.example.platform.scheduling.RotationScheduler.SLOT_LOCK, savedSlotId)
        assertEquals("pl_lock", savedPlaylistId)
        assertEquals(WallpaperTarget.LOCK, savedSchedule?.target)
        assertEquals(RotationInterval.THREE_HOURS, savedSchedule?.interval)
        assertEquals(com.example.platform.scheduling.RotationScheduler.SLOT_LOCK, savedSchedule?.slotId)
        assertTrue((savedSchedule?.configuredAt ?: 0L) > 0L)
        assertTrue((savedSchedule?.nextApproximateRunAt ?: 0L) > (savedSchedule?.configuredAt ?: 0L))
    }
}
