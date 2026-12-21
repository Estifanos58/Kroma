package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.database.KromaDatabase
import com.example.data.repository.CommunityAuthState
import com.example.data.repository.CommunityRepository
import com.example.data.repository.InMemorySessionTokenStore
import com.example.data.repository.PublishRequest
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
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
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CommunityRepositoryTest {
    private lateinit var server: MockWebServer
    private lateinit var db: KromaDatabase
    private lateinit var tokenStore: InMemorySessionTokenStore
    private lateinit var repo: CommunityRepository

    @Before
    fun setup() {
        server = MockWebServer()
        server.start()
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, KromaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        tokenStore = InMemorySessionTokenStore()
        val baseUrl = server.url("").toString().trimEnd('/')
        repo = CommunityRepository(
            httpClient = OkHttpClient(),
            moderationDao = db.moderationDao(),
            tokenStore = tokenStore,
            workerBaseUrlOverride = baseUrl,
            supabaseUrlOverride = baseUrl,
            supabaseAnonKeyOverride = "test-anon-key",
            uploadsEnabledOverride = true,
        )
    }

    @After
    fun teardown() {
        db.close()
        server.shutdown()
    }

    @Test
    fun authState_doesNotExposeRawTokens() {
        val fields = CommunityAuthState::class.java.declaredFields.map { it.name.lowercase() }
        assertFalse(fields.any { it.contains("accesstoken") || it.contains("refreshtoken") })
    }

    @Test
    fun signInPersistsSession_andRestoreRefreshesExpiredTokenOn401() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "access_token": "jwt_initial",
                  "refresh_token": "ref_1",
                  "expires_in": 3600,
                  "user": { "id": "user-1", "email": "mod@example.org", "user_metadata": { "display_name": "Alex" } }
                }
                """.trimIndent(),
            ),
        )
        server.enqueue(
            MockResponse().setBody(
                """
                { "id": "user-1", "displayName": "Alex", "role": "moderator", "uploadsUsedToday": 2, "dailyUploadLimit": 5 }
                """.trimIndent(),
            ),
        )

        val auth = repo.signInWithEmail("mod@example.org", "password123").getOrThrow()
        assertTrue(auth.isSignedIn)
        assertTrue(auth.isModerator)
        assertNotNull(tokenStore.load())
        assertEquals("jwt_initial", tokenStore.load()?.accessToken)

        // Create a fresh repository backed by the same tokenStore to simulate app restart
        val baseUrl = server.url("").toString().trimEnd('/')
        val restoredRepo = CommunityRepository(
            httpClient = OkHttpClient(),
            moderationDao = db.moderationDao(),
            tokenStore = tokenStore,
            workerBaseUrlOverride = baseUrl,
            supabaseUrlOverride = baseUrl,
            supabaseAnonKeyOverride = "test-anon-key",
            uploadsEnabledOverride = true,
        )

        // /api/me returns 401 -> refresh_token -> retry /api/me succeeds
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(
            MockResponse().setBody("""{ "access_token": "jwt_renewed", "refresh_token": "ref_2", "expires_in": 3600 }"""),
        )
        server.enqueue(
            MockResponse().setBody("""{ "id": "user-1", "displayName": "Alex", "role": "moderator", "uploadsUsedToday": 2, "dailyUploadLimit": 5 }"""),
        )

        assertTrue(restoredRepo.restoreSession())
        assertEquals("jwt_renewed", tokenStore.load()?.accessToken)
        assertEquals("ref_2", tokenStore.load()?.refreshToken)

        server.enqueue(MockResponse().setResponseCode(200))
        restoredRepo.signOut()
        assertFalse(restoredRepo.authState.value.isSignedIn)
        assertNull(tokenStore.load())
    }

    @Test
    fun publishVideoWithPoster_executesSessionPutPosterAndFinalizeWithTerms() = runTest {
        server.enqueue(MockResponse().setBody("""{ "access_token": "jwt_abc", "refresh_token": "r", "user": { "id": "u1", "email": "u@example.org" } }"""))
        server.enqueue(MockResponse().setBody("""{ "id": "u1", "role": "user", "uploadsUsedToday": 0, "dailyUploadLimit": 5 }"""))
        repo.signInWithEmail("u@example.org", "password123").getOrThrow()

        val videoTemp = File.createTempFile("kroma_video_", ".mp4")
        val posterTemp = File.createTempFile("kroma_poster_", ".jpg")
        try {
            videoTemp.writeBytes(ByteArray(1024) { 42 })
            posterTemp.writeBytes(ByteArray(256) { 9 })

            // Missing terms must fail before hitting network
            val missingTerms = repo.publishWallpaperWithProgress(
                request = PublishRequest(
                    file = videoTemp,
                    mimeType = "video/mp4",
                    title = "Aurora Loop",
                    description = "Motion loop",
                    categoryId = "nature",
                    rightsAccepted = true,
                    termsAccepted = false,
                ),
            )
            assertTrue(missingTerms.isFailure)

            val uploadUrl = server.url("/api/uploads/sess-1").toString()
            val posterUrl = server.url("/api/uploads/sess-1/poster").toString()
            server.enqueue(MockResponse().setBody("""{ "sessionId": "sess-1", "uploadUrl": "$uploadUrl", "posterUploadUrl": "$posterUrl" }"""))
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{ "ok": true }"""))
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{ "ok": true }"""))
            server.enqueue(MockResponse().setBody("""{ "id": "post-99", "status": "PENDING_REVIEW" }"""))
            server.enqueue(MockResponse().setBody("""{ "id": "u1", "role": "user", "uploadsUsedToday": 1, "dailyUploadLimit": 5 }"""))

            val progressSteps = mutableListOf<Int>()
            val postId = repo.publishWallpaperWithProgress(
                request = PublishRequest(
                    file = videoTemp,
                    mimeType = "video/mp4",
                    title = "Aurora Loop",
                    description = "Motion loop",
                    categoryId = "nature",
                    width = 1080,
                    height = 1920,
                    durationMs = 5000L,
                    rightsAccepted = true,
                    termsAccepted = true,
                    termsVersion = PublishRequest.CURRENT_TERMS_VERSION,
                    posterFile = posterTemp,
                    posterMimeType = "image/jpeg",
                ),
                onProgress = { progressSteps.add(it) },
            ).getOrThrow()

            assertEquals("post-99", postId)
            assertTrue(progressSteps.contains(76))
            assertTrue(progressSteps.contains(100))
            assertEquals(1, repo.getQuotaStatus().uploadsUsedToday)

            // Drain sign-in + profile requests, inspect session/put/poster/finalize
            server.takeRequest() // token
            server.takeRequest() // /api/me
            val sessionReq = server.takeRequest()
            val sessionJson = org.json.JSONObject(sessionReq.body.readUtf8())
            assertTrue(sessionJson.getBoolean("terms_accepted"))
            assertEquals("image/jpeg", sessionJson.getString("poster_mime"))
            assertEquals("PUT", server.takeRequest().method) // main video
            val posterReq = server.takeRequest()
            assertEquals("PUT", posterReq.method)
            assertTrue(posterReq.path!!.endsWith("/poster"))
            val finalizeJson = org.json.JSONObject(server.takeRequest().body.readUtf8())
            assertTrue(finalizeJson.getBoolean("terms_accepted"))
        } finally {
            videoTemp.delete()
            posterTemp.delete()
        }
    }

    @Test
    fun feedModerationReportAndHttpErrorHandling_workCleanly() = runTest {
        server.enqueue(MockResponse().setBody("""{ "access_token": "jwt_mod", "user": { "id": "m1", "email": "m@example.org" } }"""))
        server.enqueue(MockResponse().setBody("""{ "id": "m1", "role": "moderator" }"""))
        repo.signInWithEmail("m@example.org", "password123").getOrThrow()

        server.enqueue(
            MockResponse().setBody(
                """
                [
                  {
                    "id": "p1",
                    "owner_id": "u1",
                    "owner_name": "Creator One",
                    "title": "Alpine Glow",
                    "media_type": "IMAGE",
                    "preview_url": "https://cdn.example.org/p1.jpg",
                    "moderation_status": "APPROVED",
                    "likes_count": 4
                  }
                ]
                """.trimIndent(),
            ),
        )
        val feed = repo.fetchApprovedFeed().getOrThrow()
        assertEquals(1, feed.size)
        assertEquals("Alpine Glow", feed.first().title)

        server.enqueue(MockResponse().setBody("""{ "newStatus": "APPROVED" }"""))
        assertEquals("APPROVED", repo.performModerationAction("p1", "APPROVE", "Looks clean").getOrThrow())

        server.enqueue(MockResponse().setBody("""{ "liked": true }"""))
        assertTrue(repo.toggleLike("p1").getOrThrow())

        server.enqueue(MockResponse().setResponseCode(201).setBody("""{ "id": "rep-1" }"""))
        val report = repo.submitReport("p1", "wallpaper", "Copyright", "Details")
        assertEquals("SUBMITTED", report.status)

        server.enqueue(MockResponse().setResponseCode(502).setBody("""{ "error": "Upstream error" }"""))
        val failedFeed = repo.fetchApprovedFeed()
        assertTrue(failedFeed.isFailure)

        server.enqueue(MockResponse().setResponseCode(200))
        repo.deleteOwnPost("p1").getOrThrow()

        repo.signOut()
        assertFalse(repo.authState.value.isSignedIn)
    }
}
