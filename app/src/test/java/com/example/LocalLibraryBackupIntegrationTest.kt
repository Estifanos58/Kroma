package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.database.DownloadEntity
import com.example.core.database.HistoryEntity
import com.example.core.database.KromaDatabase
import com.example.core.database.LocalMediaEntity
import com.example.data.local.toEntity
import com.example.data.repository.LocalLibraryRepository
import com.example.domain.model.HistoryType
import com.example.domain.model.LicenseInfo
import com.example.domain.model.MediaType
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperOrientation
import com.example.platform.media.MediaInspectorAndImporter
import com.example.platform.wallpaper.WallpaperApplyManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LocalLibraryBackupIntegrationTest {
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

    @Test
    fun deleteLocalMedia_cleansUpAllRelatedRowsAndFiles() = runTest {
        val id = "local:test-delete-1"
        val managedFile = File(context.filesDir, "imports/local_test-delete-1.mp4").apply {
            parentFile?.mkdirs()
            writeBytes(byteArrayOf(1, 2, 3))
        }
        val origFile = WallpaperApplyManager.originalSiblingFileFor(managedFile).apply {
            writeBytes(byteArrayOf(4, 5, 6))
        }
        val posterFile = MediaInspectorAndImporter.posterFileFor(context, id).apply {
            writeBytes(byteArrayOf(7, 8, 9))
        }

        val entity = LocalMediaEntity(
            id = id,
            sourceUri = "content://picker/1",
            managedFilePath = managedFile.absolutePath,
            mediaType = "VIDEO",
            title = "Night Loop",
            mimeType = "video/mp4",
            width = 1080,
            height = 1920,
            durationMs = 5000L,
            sizeBytes = 3L,
            importedAt = 1L,
            lastModifiedAt = 1L,
            isManagedCopy = true,
            isFavorite = true,
            origin = "local",
            attributionText = "Private",
            sourcePageUri = "",
            availabilityState = "AVAILABLE",
        )
        repo.saveLocalMedia(entity)
        val colId = repo.createCollection("Loops")
        repo.addToCollection(colId, listOf(id))
        db.favoriteDao().insert(com.example.core.database.FavoriteEntity(id, "local", 1L))
        db.historyDao().insert(HistoryEntity(mediaId = id, type = HistoryType.VIEWED.name, timestamp = 1L))
        db.downloadDao().upsert(
            DownloadEntity("dl1", id, "Night Loop", "", managedFile.absolutePath, "COMPLETED", 100, 3L, 3L, 1L, 1L, null),
        )

        repo.deleteLocalMedia(id, deleteManagedFile = true)

        assertFalse(managedFile.exists())
        assertFalse(origFile.exists())
        assertFalse(posterFile.exists())
        assertNull(db.localMediaDao().getById(id))
        assertNull(db.wallpaperDao().getById(id))
        assertFalse(db.favoriteDao().isFavorite(id))
        assertTrue(db.collectionDao().getAllCrossRefs().none { it.mediaId == id })
        assertTrue(db.historyDao().observeByType(HistoryType.VIEWED.name).first().isEmpty())
        assertNull(db.downloadDao().getByMediaId(id))
    }

    @Test
    fun backupAndRestoreV2_roundTripsExistingMediaIdempotently() = runTest {
        val wp1 = sampleWallpaper("openverse:1", "Obsidian Peak")
        val wp2 = sampleWallpaper("nasa:2", "Carina Field")
        repo.toggleFavorite(wp1)
        db.wallpaperDao().upsert(wp2.toEntity())
        val colId = repo.createCollection("AMOLED Picks", "Curated dark gallery")
        repo.addToCollection(colId, listOf(wp1.id, wp2.id))

        val backupJson = repo.buildBackupJsonString()
        assertTrue(backupJson.contains("kroma-library-metadata-v2"))
        assertTrue(backupJson.contains("AMOLED Picks"))
        assertTrue(backupJson.contains("openverse:1"))

        // Clear collections and favorites while media rows remain present locally
        repo.deleteCollection(colId)
        db.favoriteDao().delete(wp1.id)
        assertTrue(db.collectionDao().getAllCollections().isEmpty())
        assertTrue(db.favoriteDao().getAll().isEmpty())

        val restore = repo.importCollectionsMetadataJson(backupJson).getOrThrow()
        assertEquals(1, restore.collectionsRestored)
        assertEquals(2, restore.itemsLinked)
        assertEquals(1, restore.favoritesRestored)
        assertTrue(restore.missingMediaIds.isEmpty())
        assertEquals(0, restore.missingFavoritesCount)

        val restoredCols = repo.collections.first()
        assertEquals(1, restoredCols.size)
        assertEquals("AMOLED Picks", restoredCols.first().name)
        assertEquals(2, restoredCols.first().itemCount)
        assertEquals(setOf(wp1.id), repo.favoriteIds.first())

        val secondRestore = repo.importCollectionsMetadataJson(backupJson).getOrThrow()
        assertEquals(0, secondRestore.collectionsRestored)
        assertEquals(0, secondRestore.itemsLinked)
        assertEquals(0, secondRestore.favoritesRestored)
        assertEquals(1, db.collectionDao().getAllCollections().size)
    }

    @Test
    fun importCollectionsMetadataJson_validatesReferencesAndReportsMissingMedia() = runTest {
        val existing = sampleWallpaper("wikimedia:42", "Alpine Sky")
        repo.toggleFavorite(existing)
        db.favoriteDao().delete(existing.id)

        val legacyV1 = """
            {
              "format": "kroma-library-metadata-v1",
              "favorites": ["wikimedia:42", "local:missing-photo"],
              "collections": [
                {
                  "id": "legacy_1",
                  "name": "Legacy Album",
                  "description": "From v1",
                  "itemIds": ["wikimedia:42", "local:missing-photo", "nasa:gone"]
                }
              ]
            }
        """.trimIndent()

        val res = repo.importCollectionsMetadataJson(legacyV1).getOrThrow()
        assertEquals(1, res.collectionsRestored)
        assertEquals(1, res.itemsLinked)
        assertEquals(1, res.favoritesRestored)
        assertEquals(1, res.missingFavoritesCount)
        assertEquals(setOf("local:missing-photo", "nasa:gone"), res.missingMediaIds.toSet())
        assertEquals("kroma-library-metadata-v1", res.format)
        assertEquals(setOf("wikimedia:42"), repo.favoriteIds.first())
        assertEquals(1, db.collectionDao().getAllCrossRefs().size)

        val badFormat = """{ "format": "unknown-format-v9" }"""
        assertTrue(repo.importCollectionsMetadataJson(badFormat).isFailure)
        assertTrue(repo.importCollectionsMetadataJson("not-json").isFailure)
    }

    private fun sampleWallpaper(id: String, title: String) = Wallpaper(
        id = id,
        providerId = id.substringBefore(":"),
        providerItemId = id.substringAfter(":"),
        mediaType = MediaType.IMAGE,
        title = title,
        previewUri = "https://example.org/$id.jpg",
        thumbnailUri = "https://example.org/$id-t.jpg",
        downloadUri = "https://example.org/$id.jpg",
        license = LicenseInfo("cc0", "CC0", "", "", "", true, true, true, false, false, false),
        orientation = WallpaperOrientation.PORTRAIT,
    )
}
