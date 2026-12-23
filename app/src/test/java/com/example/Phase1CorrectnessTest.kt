package com.example

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.database.KromaDatabase
import com.example.data.local.toEntity
import com.example.data.provider.WallpaperProvider
import com.example.data.repository.WallpaperDiscoveryRepository
import com.example.domain.model.LicenseInfo
import com.example.domain.model.MediaType
import com.example.domain.model.ProviderPage
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperQuery
import com.example.domain.policy.DiscoveryLogic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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
class Phase1CorrectnessTest {

    private lateinit var db: KromaDatabase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            KromaDatabase::class.java,
        ).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun sampleWallpaper(
        id: String = "openverse:1",
        providerId: String = "openverse",
        title: String = "Alpine Ridge at Dawn",
        dominantColor: String? = null,
        localFilePath: String? = null,
        width: Int = 1920,
        height: Int = 1080,
        tags: List<String> = listOf("mountain", "dawn"),
    ): Wallpaper = Wallpaper(
        id = id,
        providerId = providerId,
        providerItemId = id.substringAfter(':'),
        mediaType = MediaType.IMAGE,
        title = title,
        description = "High resolution scenic view",
        creator = "Test Artist",
        tags = tags,
        previewUri = "https://example.com/$id-preview.jpg",
        thumbnailUri = "https://example.com/$id-thumb.jpg",
        downloadUri = "https://example.com/$id-full.jpg",
        sourcePageUri = "https://example.com/$id",
        license = LicenseInfo(
            licenseId = "cc0",
            licenseName = "CC0",
            licenseUri = "https://creativecommons.org/publicdomain/zero/1.0/",
            rightsStatement = "Public domain",
            attributionText = "Test",
            isDownloadAllowed = true,
            isEditableAllowed = true,
            isRedistributionAllowed = true,
            isAttributionRequired = false,
            isShareAlike = false,
            isNoDerivatives = false,
        ),
        width = width,
        height = height,
        aspectRatio = if (height > 0) width.toFloat() / height.toFloat() else 0f,
        dominantColor = dominantColor,
        localFilePath = localFilePath,
    )

    private class FakeProvider(
        override val providerId: String,
        override val displayName: String = providerId,
        private val onSearch: suspend (WallpaperQuery) -> ProviderPage<Wallpaper>,
    ) : WallpaperProvider {
        override val supportsVideo: Boolean = false
        override val requiresApiKey: Boolean = false
        override val isConfigured: Boolean = true
        var lastQuery: WallpaperQuery? = null

        override suspend fun search(query: WallpaperQuery): ProviderPage<Wallpaper> {
            lastQuery = query
            return onSearch(query)
        }

        override suspend fun getDetails(providerItemId: String): Wallpaper? = null
    }

    @Test
    fun task1_remoteSearchSkipsExactPhraseSubstringFilter_whileFilterAndSortStaysStrict() = runTest {
        val remoteItem = sampleWallpaper(
            id = "openverse:ridge",
            title = "Alpine Ridge at Dawn",
            tags = listOf("alps", "sunrise"),
        )
        val provider = FakeProvider("openverse") {
            ProviderPage(items = listOf(remoteItem), page = 1, hasMore = false, providerId = "openverse")
        }
        val repo = WallpaperDiscoveryRepository(listOf(provider), db.wallpaperDao())
        val query = WallpaperQuery(text = "minimalist architecture nature")

        val result = repo.search(query)
        assertEquals(listOf("openverse:ridge"), result.items.map { it.id })

        // Local filterAndSort remains unchanged and still enforces substring matching
        assertTrue(DiscoveryLogic.filterAndSort(listOf(remoteItem), query).isEmpty())
    }

    @Test
    fun task2_colorFilterAppendsSearchTerms_andKeepsUnknownColorRemoteResults() = runTest {
        val unknownColor = sampleWallpaper(id = "openverse:unknown", dominantColor = null)
        val matchingEmerald = sampleWallpaper(id = "openverse:green", dominantColor = "#10B981")
        val conflictingCrimson = sampleWallpaper(id = "openverse:red", dominantColor = "#EF4444")
        val provider = FakeProvider("openverse") {
            ProviderPage(
                items = listOf(unknownColor, matchingEmerald, conflictingCrimson),
                page = 1,
                hasMore = false,
                providerId = "openverse",
            )
        }
        val repo = WallpaperDiscoveryRepository(listOf(provider), db.wallpaperDao())

        val result = repo.search(WallpaperQuery(text = "forest", dominantColor = "emerald"))
        val sentQuery = provider.lastQuery?.text.orEmpty()
        assertTrue(sentQuery.contains("forest"))
        assertTrue(sentQuery.contains("emerald"))
        assertTrue(sentQuery.contains("green"))
        assertEquals(listOf("openverse:unknown", "openverse:green"), result.items.map { it.id })

        // Strict local filterAndSort still excludes unknown dominantColor
        assertEquals(
            listOf("openverse:green"),
            DiscoveryLogic.filterAndSort(listOf(unknownColor, matchingEmerald, conflictingCrimson), WallpaperQuery(dominantColor = "emerald"))
                .map { it.id },
        )
    }

    @Test
    fun task3_upsertPreservingLocal_keepsDownloadedMetadata_andUpdateLocalPathStillClears() = runTest {
        val dao = db.wallpaperDao()
        val downloaded = sampleWallpaper(
            id = "openverse:dl1",
            title = "Old Remote Title",
            dominantColor = "#0F766E",
            localFilePath = "/data/user/0/app/files/downloads/openverse_dl1.jpg",
            width = 3840,
            height = 2160,
        )
        dao.upsert(downloaded.toEntity())

        val incomingRemote = sampleWallpaper(
            id = "openverse:dl1",
            title = "Fresh Remote Title",
            dominantColor = null,
            localFilePath = null,
            width = 800,
            height = 600,
        )
        dao.upsertAllPreservingLocal(listOf(incomingRemote.toEntity()))

        val afterUpsert = dao.getById("openverse:dl1")!!
        assertEquals("Fresh Remote Title", afterUpsert.title)
        assertEquals("/data/user/0/app/files/downloads/openverse_dl1.jpg", afterUpsert.localFilePath)
        assertEquals("#0F766E", afterUpsert.dominantColor)
        assertEquals(3840, afterUpsert.width)
        assertEquals(2160, afterUpsert.height)

        // Explicit removal must still clear localFilePath
        dao.updateLocalPath("openverse:dl1", null)
        assertEquals(null, dao.getById("openverse:dl1")!!.localFilePath)
    }

    @Test
    fun task4_providerSearchCancellation_isRethrownAndNotRecordedAsFailure() = runTest {
        val breaker = com.example.core.network.ProviderCircuitBreaker()
        val cancellingProvider = FakeProvider("openverse") {
            throw kotlinx.coroutines.CancellationException("cancelled")
        }
        val repo = WallpaperDiscoveryRepository(listOf(cancellingProvider), db.wallpaperDao(), breaker)

        var threwCancellation = false
        try {
            repo.search(WallpaperQuery(text = "mountains"))
        } catch (ce: kotlinx.coroutines.CancellationException) {
            threwCancellation = true
        }
        assertTrue("Expected CancellationException to propagate", threwCancellation)
        assertTrue("Circuit breaker must remain open/allowed after cancellation", breaker.isAllowed("openverse"))
    }

    @Test
    fun task5_concurrentDownloadsOfSameWallpaper_areSerialized() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val jpegBytes = java.io.ByteArrayOutputStream().use { out ->
            val bmp = android.graphics.Bitmap.createBitmap(4, 4, android.graphics.Bitmap.Config.ARGB_8888)
            bmp.eraseColor(android.graphics.Color.rgb(16, 185, 129))
            bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, out)
            bmp.recycle()
            out.toByteArray()
        }
        val inFlight = java.util.concurrent.atomic.AtomicInteger(0)
        val maxInFlight = java.util.concurrent.atomic.AtomicInteger(0)
        val requestCount = java.util.concurrent.atomic.AtomicInteger(0)
        val client = okhttp3.OkHttpClient.Builder()
            .addInterceptor { chain ->
                val active = inFlight.incrementAndGet()
                maxInFlight.updateAndGet { prev -> maxOf(prev, active) }
                requestCount.incrementAndGet()
                try {
                    Thread.sleep(150L)
                    okhttp3.Response.Builder()
                        .request(chain.request())
                        .protocol(okhttp3.Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "image/jpeg")
                        .body(with(okhttp3.ResponseBody.Companion) { jpegBytes.toResponseBody(null) })
                        .build()
                } finally {
                    inFlight.decrementAndGet()
                }
            }
            .build()

        val repo = com.example.data.repository.DownloadManagerRepository(
            context = context,
            httpClient = client,
            downloadDao = db.downloadDao(),
            wallpaperDao = db.wallpaperDao(),
        )
        val item = sampleWallpaper(id = "openverse:concurrent_1")
        val (r1, r2) = coroutineScope {
            val d1 = async(Dispatchers.IO) { repo.downloadWallpaper(item) }
            val d2 = async(Dispatchers.IO) { repo.downloadWallpaper(item) }
            d1.await() to d2.await()
        }

        assertTrue("First download failed: ${r1.exceptionOrNull()}", r1.isSuccess)
        assertTrue("Second download failed: ${r2.exceptionOrNull()}", r2.isSuccess)
        assertEquals(r1.getOrThrow().absolutePath, r2.getOrThrow().absolutePath)
        assertEquals(1, maxInFlight.get())
        assertEquals(1, requestCount.get())
        assertEquals(jpegBytes.size, r1.getOrThrow().readBytes().size)
    }
}
