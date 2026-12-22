package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.test.core.app.ApplicationProvider
import com.example.core.database.DownloadEntity
import com.example.core.database.KromaDatabase
import com.example.data.repository.DownloadManagerRepository
import com.example.domain.model.DownloadState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase2PerformanceOptimizationTest {
    private lateinit var context: Context
    private lateinit var db: KromaDatabase
    private lateinit var cacheDir: File

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, KromaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        cacheDir = File(context.filesDir, "phase2_lru_test").apply { mkdirs() }
    }

    @After
    fun teardown() {
        cacheDir.deleteRecursively()
        db.close()
    }

    @Test
    fun enforceLruCacheCap_evictsOldestUnprotectedAndKeepsProtectedAndExcluded() = runTest {
        val protectedFile = File(cacheDir, "protected.jpg").apply { writeBytes(ByteArray(40)) }
        val oldestFile = File(cacheDir, "oldest.jpg").apply { writeBytes(ByteArray(40)) }
        val newerFile = File(cacheDir, "newer.jpg").apply { writeBytes(ByteArray(40)) }
        val activeFile = File(cacheDir, "active.jpg").apply { writeBytes(ByteArray(40)) }

        db.downloadDao().upsert(
            DownloadEntity(
                id = "dl_protected",
                mediaId = "m_protected",
                title = "Protected",
                thumbnailUri = "",
                destinationPath = protectedFile.absolutePath,
                state = DownloadState.COMPLETED.name,
                progress = 100,
                totalBytes = 40L,
                downloadedBytes = 40L,
                startedAt = 100L,
                completedAt = 100L,
                errorCode = null,
            ),
        )
        db.downloadDao().upsert(
            DownloadEntity(
                id = "dl_oldest",
                mediaId = "m_oldest",
                title = "Oldest",
                thumbnailUri = "",
                destinationPath = oldestFile.absolutePath,
                state = DownloadState.COMPLETED.name,
                progress = 100,
                totalBytes = 40L,
                downloadedBytes = 40L,
                startedAt = 200L,
                completedAt = 200L,
                errorCode = null,
            ),
        )
        db.downloadDao().upsert(
            DownloadEntity(
                id = "dl_newer",
                mediaId = "m_newer",
                title = "Newer",
                thumbnailUri = "",
                destinationPath = newerFile.absolutePath,
                state = DownloadState.COMPLETED.name,
                progress = 100,
                totalBytes = 40L,
                downloadedBytes = 40L,
                startedAt = 300L,
                completedAt = 300L,
                errorCode = null,
            ),
        )
        db.downloadDao().upsert(
            DownloadEntity(
                id = "dl_active",
                mediaId = "m_active",
                title = "Active",
                thumbnailUri = "",
                destinationPath = activeFile.absolutePath,
                state = DownloadState.COMPLETED.name,
                progress = 100,
                totalBytes = 40L,
                downloadedBytes = 40L,
                startedAt = 400L,
                completedAt = 400L,
                errorCode = null,
            ),
        )

        val repo = DownloadManagerRepository(
            context = context,
            httpClient = OkHttpClient(),
            downloadDao = db.downloadDao(),
            wallpaperDao = db.wallpaperDao(),
            maxCacheBytes = 120L,
            protectedMediaIds = { setOf("m_protected") },
        )

        val evicted = repo.enforceLruCacheCap(excludedMediaId = "m_active")

        assertEquals(1, evicted)
        assertTrue("Protected download should remain", protectedFile.exists())
        assertFalse("Oldest unprotected download should be evicted", oldestFile.exists())
        assertTrue("Newer download should remain once under cap", newerFile.exists())
        assertTrue("Excluded active download should remain", activeFile.exists())

        val remainingIds = db.downloadDao().observeAll().first().map { it.mediaId }.toSet()
        assertEquals(setOf("m_protected", "m_newer", "m_active"), remainingIds)
    }

    @Test
    fun migration4To5_createsAllExpectedIndexes() {
        val dbFile = context.getDatabasePath("migration_4_5_test.db")
        dbFile.delete()
        val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        sqlite.execSQL("CREATE TABLE wallpapers (id TEXT PRIMARY KEY, retrievedAt INTEGER, localFilePath TEXT)")
        sqlite.execSQL("CREATE TABLE local_media (id TEXT PRIMARY KEY, origin TEXT, importedAt INTEGER)")
        sqlite.execSQL("CREATE TABLE collections (id TEXT PRIMARY KEY, sortOrder INTEGER, updatedAt INTEGER)")
        sqlite.execSQL("CREATE TABLE favorites (mediaId TEXT PRIMARY KEY, savedAt INTEGER)")
        sqlite.execSQL("CREATE TABLE downloads (id TEXT PRIMARY KEY, mediaId TEXT, startedAt INTEGER)")
        sqlite.execSQL("CREATE TABLE playlists (id TEXT PRIMARY KEY, createdAt INTEGER)")
        sqlite.close()

        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbFile.name)
            .callback(
                object : SupportSQLiteOpenHelper.Callback(5) {
                    override fun onCreate(db: SupportSQLiteDatabase) = Unit
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                },
            )
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        val supportDb = helper.writableDatabase
        KromaDatabase.MIGRATION_4_5.migrate(supportDb)

        val createdIndexes = mutableSetOf<String>()
        supportDb.query("SELECT name FROM sqlite_master WHERE type='index'").use { cursor ->
            while (cursor.moveToNext()) {
                createdIndexes += cursor.getString(0)
            }
        }
        helper.close()
        dbFile.delete()

        val expected = setOf(
            "index_wallpapers_retrievedAt",
            "index_wallpapers_localFilePath",
            "index_local_media_origin",
            "index_local_media_importedAt",
            "index_collections_sortOrder_updatedAt",
            "index_favorites_savedAt",
            "index_downloads_mediaId",
            "index_downloads_startedAt",
            "index_playlists_createdAt",
        )
        assertTrue(
            "Missing expected indexes: ${expected - createdIndexes}",
            createdIndexes.containsAll(expected),
        )
    }
}
