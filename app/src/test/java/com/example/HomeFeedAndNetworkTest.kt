package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.database.KromaDatabase
import com.example.core.network.NetworkClientFactory
import com.example.core.network.ProviderCircuitBreaker
import com.example.data.provider.WallpaperProvider
import com.example.data.repository.WallpaperDiscoveryRepository
import com.example.domain.model.LicenseInfo
import com.example.domain.model.MediaType
import com.example.domain.model.ProviderPage
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperOrientation
import com.example.domain.model.WallpaperQuery
import com.example.domain.policy.LicensePolicy
import kotlinx.coroutines.test.runTest
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HomeFeedAndNetworkTest {
    private lateinit var context: Context
    private lateinit var db: KromaDatabase
    private lateinit var server: MockWebServer

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, KromaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        server = MockWebServer()
        server.start()
    }

    @After
    fun teardown() {
        server.shutdown()
        db.close()
    }

    @Test
    fun apiAndMediaHttpClients_sendCorrectAcceptHeaders() {
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("img"))

        val apiClient = NetworkClientFactory.createApiOkHttpClient()
        val mediaClient = NetworkClientFactory.createMediaOkHttpClient()

        apiClient.newCall(Request.Builder().url(server.url("/api")).build()).execute().use { /* consume */ }
        val apiReq = server.takeRequest()
        assertEquals("application/json", apiReq.getHeader("Accept"))

        mediaClient.newCall(Request.Builder().url(server.url("/image.jpg")).build()).execute().use { /* consume */ }
        val mediaReq = server.takeRequest()
        val mediaAccept = mediaReq.getHeader("Accept") ?: ""
        assertFalse("mediaHttpClient must not force Accept: application/json", mediaAccept.contains("application/json"))
        assertTrue(mediaAccept.contains("image/*"))
    }

    @Test
    fun licensePolicy_normalizeMediaUrl_handlesHttpsKnownHostsLoopbackAndUnknownHttp() {
        assertEquals(
            "https://upload.wikimedia.org/wikipedia/commons/a/ab/Test.jpg",
            LicensePolicy.normalizeMediaUrl("https://upload.wikimedia.org/wikipedia/commons/a/ab/Test.jpg"),
        )
        assertEquals(
            "https://upload.wikimedia.org/wikipedia/commons/a/ab/Test.jpg",
            LicensePolicy.normalizeMediaUrl("http://upload.wikimedia.org/wikipedia/commons/a/ab/Test.jpg"),
        )
        assertEquals(
            "https://images-assets.nasa.gov/image/1/1.jpg",
            LicensePolicy.normalizeMediaUrl("http://images-assets.nasa.gov/image/1/1.jpg"),
        )
        assertEquals(
            "http://127.0.0.1:8080/test.jpg",
            LicensePolicy.normalizeMediaUrl("http://127.0.0.1:8080/test.jpg"),
        )
        assertNull(LicensePolicy.normalizeMediaUrl("http://unknown-cleartext.example/photo.jpg"))
        assertNull(LicensePolicy.normalizeMediaUrl("javascript:alert(1)"))
    }

    @Test
    fun partialProviderFailure_preservesHealthyItemsAndClearsOfflineFlag() = runTest {
        val healthy = fakeProvider("wikimedia", "Wikimedia") { q ->
            ProviderPage(
                items = listOf(sampleWp("wikimedia:1", "wikimedia", "Alpine Night")),
                page = q.page,
                hasMore = false,
                providerId = "wikimedia",
            )
        }
        val failing = fakeProvider("openverse", "Openverse") {
            throw IOException("Network unreachable")
        }

        val repo = WallpaperDiscoveryRepository(listOf(healthy, failing), db.wallpaperDao())
        val page = repo.search(WallpaperQuery(text = "Alpine"))

        assertEquals(1, page.items.size)
        assertEquals("wikimedia:1", page.items.first().id)
        val openverseIssue = page.errors.firstOrNull { it.providerId == "openverse" }
        assertNotNull(openverseIssue)
        assertFalse("Partial failure must not classify app offline", openverseIssue!!.isOffline)
        assertEquals(1, repo.getCachedWallpapers(10).size)
    }

    @Test
    fun forceRetry_resetsCircuitBreakerAndRecoversProvider() = runTest {
        var shouldFail = true
        val flaky = fakeProvider("openverse", "Openverse") { q ->
            if (shouldFail) throw IOException("Timeout")
            ProviderPage(
                items = listOf(sampleWp("openverse:99", "openverse", "Recovered Sky")),
                page = q.page,
                hasMore = false,
                providerId = "openverse",
            )
        }
        val breaker = ProviderCircuitBreaker(failureThreshold = 1)
        val repo = WallpaperDiscoveryRepository(listOf(flaky), db.wallpaperDao(), breaker)

        val first = repo.search(WallpaperQuery(text = "Sky"))
        assertTrue(first.items.isEmpty())
        assertTrue(first.errors.first().isOffline)
        assertFalse(breaker.isAllowed("openverse"))

        shouldFail = false
        val cooling = repo.search(WallpaperQuery(text = "Sky"), forceRetry = false)
        assertTrue(cooling.items.isEmpty())
        assertTrue(cooling.errors.first().isRateLimited)

        val recovered = repo.search(WallpaperQuery(text = "Sky"), forceRetry = true)
        assertEquals(1, recovered.items.size)
        assertTrue(recovered.errors.isEmpty())
    }

    private fun fakeProvider(
        id: String,
        name: String,
        block: suspend (WallpaperQuery) -> ProviderPage<Wallpaper>,
    ) = object : WallpaperProvider {
        override val providerId: String = id
        override val displayName: String = name
        override val supportsVideo: Boolean = false
        override val requiresApiKey: Boolean = false
        override val isConfigured: Boolean = true
        override suspend fun search(query: WallpaperQuery) = block(query)
        override suspend fun getDetails(providerItemId: String): Wallpaper? = null
    }

    private fun sampleWp(id: String, provider: String, title: String) = Wallpaper(
        id = id,
        providerId = provider,
        providerItemId = id.substringAfter(":"),
        mediaType = MediaType.IMAGE,
        title = title,
        previewUri = "https://upload.wikimedia.org/sample.jpg",
        thumbnailUri = "https://upload.wikimedia.org/sample_t.jpg",
        downloadUri = "https://upload.wikimedia.org/sample.jpg",
        license = LicenseInfo("cc0", "CC0", "", "", "", true, true, true, false, false, false),
        orientation = WallpaperOrientation.PORTRAIT,
    )
}
