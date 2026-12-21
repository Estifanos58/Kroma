package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.database.KromaDatabase
import com.example.data.repository.LocalLibraryRepository
import com.example.domain.model.LicenseInfo
import com.example.domain.model.MediaType
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperOrientation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LocalLibraryBackupIntegrationTest {
    private lateinit var db: KromaDatabase
    private lateinit var repo: LocalLibraryRepository

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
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
        )
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun backupAndRestoreV2_roundTripsCollectionsItemsAndFavoritesIdempotently() = runTest {
        val wp1 = sampleWallpaper("openverse:1", "Obsidian Peak")
        val wp2 = sampleWallpaper("nasa:2", "Carina Field")
        repo.toggleFavorite(wp1)
        val colId = repo.createCollection("AMOLED Picks", "Curated dark gallery")
        repo.addToCollection(colId, listOf(wp1.id, wp2.id))

        val backupJson = repo.buildBackupJsonString()
        assertTrue(backupJson.contains("kroma-library-metadata-v2"))
        assertTrue(backupJson.contains("AMOLED Picks"))
        assertTrue(backupJson.contains("openverse:1"))

        // Clear collections and favorites to simulate restoring onto a clean library
        repo.deleteCollection(colId)
        db.favoriteDao().delete(wp1.id)
        assertTrue(db.collectionDao().getAllCollections().isEmpty())
        assertTrue(db.favoriteDao().getAll().isEmpty())

        val restore = repo.importCollectionsMetadataJson(backupJson).getOrThrow()
        assertEquals(1, restore.collectionsRestored)
        assertEquals(2, restore.itemsLinked)
        assertEquals(1, restore.favoritesRestored)

        val restoredCols = repo.collections.first()
        assertEquals(1, restoredCols.size)
        assertEquals("AMOLED Picks", restoredCols.first().name)
        assertEquals(2, restoredCols.first().itemCount)
        assertEquals(setOf(wp1.id), repo.favoriteIds.first())

        // Restoring again should be idempotent (no duplicate collections)
        val secondRestore = repo.importCollectionsMetadataJson(backupJson).getOrThrow()
        assertEquals(0, secondRestore.collectionsRestored)
        assertEquals(0, secondRestore.favoritesRestored)
        assertEquals(1, db.collectionDao().getAllCollections().size)
    }

    @Test
    fun importCollectionsMetadataJson_supportsLegacyV1AndRejectsInvalidFormat() = runTest {
        val legacyV1 = """
            {
              "format": "kroma-library-metadata-v1",
              "favorites": ["wikimedia:42"],
              "collections": [
                { "id": "legacy_1", "name": "Legacy Album", "description": "From v1" }
              ]
            }
        """.trimIndent()

        val res = repo.importCollectionsMetadataJson(legacyV1).getOrThrow()
        assertEquals(1, res.collectionsRestored)
        assertEquals(1, res.favoritesRestored)
        assertEquals("kroma-library-metadata-v1", res.format)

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
