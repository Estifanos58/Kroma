package com.example

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.database.CollectionEntity
import com.example.core.database.CollectionItemCrossRef
import com.example.core.database.DownloadEntity
import com.example.core.database.EditRecipeEntity
import com.example.core.database.FavoriteEntity
import com.example.core.database.HistoryEntity
import com.example.core.database.KromaDatabase
import com.example.core.database.LocalMediaEntity
import com.example.core.database.PlaylistEntity
import com.example.core.database.ScreenWallpaperStateEntity
import com.example.data.local.toEntity
import com.example.data.repository.LocalLibraryRepository
import com.example.domain.model.LicenseInfo
import com.example.domain.model.MediaType
import com.example.domain.model.Wallpaper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase2ResponsivenessTest {

    private lateinit var db: KromaDatabase
    private lateinit var libraryRepo: LocalLibraryRepository

    @Before
    fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, KromaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        libraryRepo = LocalLibraryRepository(
            context = ctx,
            database = db,
            wallpaperDao = db.wallpaperDao(),
            localMediaDao = db.localMediaDao(),
            collectionDao = db.collectionDao(),
            favoriteDao = db.favoriteDao(),
            historyDao = db.historyDao(),
            downloadDao = db.downloadDao(),
            screenWallpaperStateDao = db.screenWallpaperStateDao(),
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun wp(id: String, retrievedAt: Long, localPath: String? = null) = Wallpaper(
        id = id,
        providerId = "openverse",
        providerItemId = id.substringAfter(':'),
        mediaType = MediaType.IMAGE,
        title = "Title $id",
        description = "",
        creator = "Author",
        previewUri = "https://example.com/$id.jpg",
        thumbnailUri = "https://example.com/$id-t.jpg",
        downloadUri = "https://example.com/$id-d.jpg",
        sourcePageUri = "https://example.com/$id",
        license = LicenseInfo(
            licenseId = "cc0",
            licenseName = "CC0",
            licenseUri = "https://creativecommons.org/publicdomain/zero/1.0/",
            rightsStatement = "",
            attributionText = "",
            isDownloadAllowed = true,
            isEditableAllowed = true,
            isRedistributionAllowed = true,
            isAttributionRequired = false,
            isShareAlike = false,
            isNoDerivatives = false,
        ),
        localFilePath = localPath,
        retrievedAt = retrievedAt,
    )

    @Test
    fun task7_pruneUnreferencedWallpapers_preservesAllEightReferenceTypes() = runTest {
        val oldTs = 1_000L
        val cutoffTs = 5_000L
        val ids = listOf(
            "w:unreferenced",
            "w:fav",
            "w:col",
            "w:hist",
            "w:playlist",
            "w:dl",
            "w:local",
            "w:screen",
            "w:recipe",
            "w:recent",
        )
        db.wallpaperDao().upsertAll(
            ids.map { id ->
                wp(id, retrievedAt = if (id == "w:recent") 10_000L else oldTs).toEntity()
            },
        )
        db.favoriteDao().insert(FavoriteEntity("w:fav", "openverse", oldTs))
        db.collectionDao().upsertCollection(CollectionEntity("c1", "Col", "", oldTs, oldTs, 0, false))
        db.collectionDao().addItem(CollectionItemCrossRef("c1", "w:col", oldTs, 0))
        db.historyDao().insert(HistoryEntity(mediaId = "w:hist", type = "VIEWED", timestamp = oldTs))
        db.playlistDao().upsert(PlaylistEntity("p1", "PL", false, "w:playlist", "", oldTs))
        db.downloadDao().upsert(DownloadEntity("d1", "w:dl", "DL", "", "/tmp/dl.jpg", "COMPLETED", 100, 10, 10, oldTs, oldTs, null))
        db.localMediaDao().upsert(
            LocalMediaEntity("w:local", "content://1", "/tmp/l.jpg", "IMAGE", "Local", "image/jpeg", 10, 10, 0, 10, oldTs, oldTs, true, false, "IMPORT", "", "", "AVAILABLE"),
        )
        db.screenWallpaperStateDao().upsert(ScreenWallpaperStateEntity("HOME", "w:screen", oldTs))
        db.editRecipeDao().upsert(EditRecipeEntity("w:recipe", "{}", oldTs))

        val deleted = libraryRepo.pruneUnreferencedWallpapers(cutoffTs)
        assertEquals(1, deleted)
        assertNull(db.wallpaperDao().getById("w:unreferenced"))
        ids.filter { it != "w:unreferenced" }.forEach { kept ->
            assertNotNull("Expected $kept to be preserved", db.wallpaperDao().getById(kept))
        }

        // Targeted JOIN queries return the expected items
        assertEquals(listOf("w:fav"), libraryRepo.favoriteWallpapers.first().map { it.id })
        assertEquals(listOf("w:col"), libraryRepo.observeCollectionMedia("c1").first().map { it.id })
        assertEquals(listOf("w:hist"), libraryRepo.recentlyViewed.first().map { it.id })
        val cols = libraryRepo.collections.first()
        assertEquals(1, cols.single().itemCount)
        assertEquals("https://example.com/w:col-t.jpg", cols.single().coverUri)
    }

    @Test
    fun task10_searchProgressiveEmitsAsEachProviderFinishes_andSearchClientHas8sTimeout() = runTest {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val fastProvider = object : com.example.data.provider.WallpaperProvider {
            override val providerId = "fast"
            override val displayName = "Fast"
            override val supportsVideo = false
            override val requiresApiKey = false
            override val isConfigured = true
            override suspend fun search(query: com.example.domain.model.WallpaperQuery) =
                com.example.domain.model.ProviderPage(
                    items = listOf(wp("fast:1", 100L).copy(providerId = "fast")),
                    page = 1,
                    hasMore = false,
                    providerId = "fast",
                )
            override suspend fun getDetails(providerItemId: String): Wallpaper? = null
        }
        val slowProvider = object : com.example.data.provider.WallpaperProvider {
            override val providerId = "slow"
            override val displayName = "Slow"
            override val supportsVideo = false
            override val requiresApiKey = false
            override val isConfigured = true
            override suspend fun search(query: com.example.domain.model.WallpaperQuery): com.example.domain.model.ProviderPage<Wallpaper> {
                gate.await()
                return com.example.domain.model.ProviderPage(
                    items = listOf(wp("slow:1", 100L).copy(providerId = "slow")),
                    page = 1,
                    hasMore = false,
                    providerId = "slow",
                )
            }
            override suspend fun getDetails(providerItemId: String): Wallpaper? = null
        }
        val repo = com.example.data.repository.WallpaperDiscoveryRepository(
            listOf(fastProvider, slowProvider),
            db.wallpaperDao(),
        )

        val emissions = mutableListOf<List<String>>()
        val job = launch {
            repo.searchProgressive(com.example.domain.model.WallpaperQuery(text = "landscape")).collect { page ->
                emissions += page.items.map { it.id }
                if (emissions.size == 1) {
                    gate.complete(Unit)
                }
            }
        }
        job.join()

        assertEquals(2, emissions.size)
        assertEquals(listOf("fast:1"), emissions[0])
        assertEquals(setOf("fast:1", "slow:1"), emissions[1].toSet())

        val apiClient = com.example.core.network.NetworkClientFactory.createApiOkHttpClient()
        val searchClient = com.example.core.network.NetworkClientFactory.createSearchOkHttpClient(apiClient)
        val mediaClient = com.example.core.network.NetworkClientFactory.createMediaOkHttpClient()
        assertEquals(8_000, searchClient.callTimeoutMillis)
        assertEquals(0, mediaClient.callTimeoutMillis)
    }

    @Test
    fun task11_nasaSearchPassesPageSize_andAlignsHasMore() = runTest {
        var capturedPageSize: Int? = null
        val fakeApi = object : com.example.data.provider.NasaApi {
            override suspend fun search(query: String, mediaType: String, page: Int, pageSize: Int): com.example.data.provider.NasaSearchResponse {
                capturedPageSize = pageSize
                val items = (1..pageSize).map { idx ->
                    com.example.data.provider.NasaItemDto(
                        data = listOf(
                            com.example.data.provider.NasaDataDto(
                                nasaId = "nasa_$idx",
                                title = "Nebula $idx",
                                description = "Public domain image by NASA",
                                center = "GSFC",
                                mediaType = "image",
                            ),
                        ),
                        links = listOf(
                            com.example.data.provider.NasaLinkDto(
                                href = "https://images-assets.nasa.gov/image/nasa_$idx/thumb.jpg",
                                rel = "preview",
                            ),
                        ),
                    )
                }
                return com.example.data.provider.NasaSearchResponse(com.example.data.provider.NasaCollectionDto(items))
            }

            override suspend fun getAssetManifest(nasaId: String) = com.example.data.provider.NasaAssetResponse()
        }
        val provider = com.example.data.provider.NasaProvider(fakeApi)
        val page = provider.search(com.example.domain.model.WallpaperQuery(text = "nebula", page = 2, pageSize = 12))
        assertEquals(12, capturedPageSize)
        assertEquals(true, page.hasMore)
        assertEquals(12, page.items.size)
    }
}
