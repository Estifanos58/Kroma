package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.database.KromaDatabase
import com.example.data.repository.CommunityRepository
import com.example.data.repository.PublishRequest
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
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
class CommunityRepositoryTest {
    private lateinit var server: MockWebServer
    private lateinit var db: KromaDatabase
    private lateinit var repo: CommunityRepository

    @Before
    fun setup() {
        server = MockWebServer()
        server.start()
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, KromaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val baseUrl = server.url("").toString().trimEnd('/')
        repo = CommunityRepository(
            httpClient = OkHttpClient(),
            moderationDao = db.moderationDao(),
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
    fun signInAndRefreshStatus_updatesAuthRoleAndQuota() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "access_token": "jwt_123",
                  "refresh_token": "ref_456",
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
        server.enqueue(
            MockResponse().setBody(
                """
                { "maxImageMb": 20, "maxVideoMb": 100, "dailyUploadLimit": 5, "storageThresholdGb": 8.0, "communityUploadsEnabled": true }
                """.trimIndent(),
            ),
        )

        val auth = repo.signInWithEmail("mod@example.org", "password123").getOrThrow()
        assertTrue(auth.isSignedIn)
        assertTrue(auth.isModerator)
        assertEquals("Alex", auth.displayName)
        assertEquals(2, repo.getQuotaStatus().uploadsUsedToday)

        val quota = repo.refreshBackendStatus().getOrThrow()
        assertTrue(quota.isEnabled)
        assertEquals(20, quota.maxImageMb)
    }

    @Test
    fun publishWallpaperWithProgress_executesSessionPutAndFinalize() = runTest {
        // Sign in
        server.enqueue(MockResponse().setBody("""{ "access_token": "jwt_abc", "user": { "id": "u1", "email": "u@example.org" } }"""))
        server.enqueue(MockResponse().setBody("""{ "id": "u1", "role": "user", "uploadsUsedToday": 0, "dailyUploadLimit": 5 }"""))
        repo.signInWithEmail("u@example.org", "password123").getOrThrow()

        val uploadUrl = server.url("/api/uploads/sess-1").toString()
        // Step 1: session
        server.enqueue(MockResponse().setBody("""{ "sessionId": "sess-1", "uploadUrl": "$uploadUrl" }"""))
        // Step 2: binary PUT
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{ "ok": true }"""))
        // Step 3: finalize
        server.enqueue(MockResponse().setBody("""{ "id": "post-99", "status": "PENDING_REVIEW" }"""))
        // Post-upload profile refresh
        server.enqueue(MockResponse().setBody("""{ "id": "u1", "role": "user", "uploadsUsedToday": 1, "dailyUploadLimit": 5 }"""))

        val temp = File.createTempFile("kroma_upload_", ".jpg")
        try {
            temp.writeBytes(ByteArray(1024) { 42 })
            val progressSteps = mutableListOf<Int>()
            val postId = repo.publishWallpaperWithProgress(
                request = PublishRequest(
                    file = temp,
                    mimeType = "image/jpeg",
                    title = "Sunset Ridge",
                    description = "Original capture",
                    categoryId = "nature",
                    width = 1080,
                    height = 2400,
                    rightsAccepted = true,
                ),
                onProgress = { progressSteps.add(it) },
            ).getOrThrow()

            assertEquals("post-99", postId)
            assertTrue(progressSteps.contains(100))
            assertEquals(1, repo.getQuotaStatus().uploadsUsedToday)
        } finally {
            temp.delete()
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
