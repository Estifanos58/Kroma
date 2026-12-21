package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.database.KromaDatabase
import com.example.data.repository.DownloadManagerRepository
import com.example.domain.model.LicenseInfo
import com.example.domain.model.MediaType
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperOrientation
import com.example.platform.media.MediaSignatureValidator
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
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
class MediaSignatureAndDownloadTest {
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
    fun mediaSignatureValidator_detectsSupportedHeadersAndRejectsGarbage() {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0, 0, 0, 0, 0, 0, 0, 0)
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0)
        val webp = "RIFF".toByteArray() + byteArrayOf(0, 0, 0, 0) + "WEBP".toByteArray()
        val mp4 = byteArrayOf(0, 0, 0, 24) + "ftypmp42".toByteArray()
        val webm = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte(), 0, 0, 0, 0, 0, 0, 0, 0)
        val html = "<html><body>not media</body></html>".toByteArray()

        assertEquals("image/jpeg", MediaSignatureValidator.detectFromBytes(jpeg)?.mimeType)
        assertEquals("image/png", MediaSignatureValidator.detectFromBytes(png)?.mimeType)
        assertEquals("image/webp", MediaSignatureValidator.detectFromBytes(webp)?.mimeType)
        assertEquals("video/mp4", MediaSignatureValidator.detectFromBytes(mp4)?.mimeType)
        assertEquals("video/webm", MediaSignatureValidator.detectFromBytes(webm)?.mimeType)
        assertNull(MediaSignatureValidator.detectFromBytes(html))
        assertFalse(MediaSignatureValidator.isSupportedMime("text/html"))
        assertTrue(MediaSignatureValidator.isSupportedMime("image/jpeg"))
    }

    @Test
    fun downloadManager_failsCleanlyOnEmptyBodyAndRemovesTempFiles() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "image/jpeg")
                .setBody(Buffer()),
        )

        val repo = DownloadManagerRepository(
            context = context,
            httpClient = OkHttpClient(),
            downloadDao = db.downloadDao(),
            wallpaperDao = db.wallpaperDao(),
        )
        val wp = sampleWp(server.url("/empty.jpg").toString(), "empty_1")
        var failedMessage: String? = null
        val res = repo.downloadWallpaper(wp, onFailed = { failedMessage = it })

        assertTrue(res.isFailure)
        assertNotNull(failedMessage)
        val record = db.downloadDao().getByMediaId(wp.id)
        assertNotNull(record)
        assertEquals("FAILED", record!!.state)
        val dlDir = File(context.filesDir, "downloads")
        val leftovers = dlDir.listFiles()?.filter { it.name.endsWith(".part") }.orEmpty()
        assertTrue("No .part temp files should remain", leftovers.isEmpty())
    }

    @Test
    fun downloadManager_rejectsInvalidMagicBytesHtmlPayload() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "image/jpeg")
                .setBody("<html>rate limited</html>"),
        )

        val repo = DownloadManagerRepository(
            context = context,
            httpClient = OkHttpClient(),
            downloadDao = db.downloadDao(),
            wallpaperDao = db.wallpaperDao(),
        )
        val wp = sampleWp(server.url("/fake.jpg").toString(), "fake_1")
        val res = repo.downloadWallpaper(wp)

        assertTrue(res.isFailure)
        val record = db.downloadDao().getByMediaId(wp.id)
        assertEquals("FAILED", record?.state)
    }

    private fun sampleWp(url: String, itemId: String) = Wallpaper(
        id = "openverse:$itemId",
        providerId = "openverse",
        providerItemId = itemId,
        mediaType = MediaType.IMAGE,
        title = "Test Image",
        mimeType = "image/jpeg",
        previewUri = url,
        thumbnailUri = url,
        downloadUri = url,
        license = LicenseInfo("cc0", "CC0", "", "", "", true, true, true, false, false, false),
        orientation = WallpaperOrientation.PORTRAIT,
    )
}
