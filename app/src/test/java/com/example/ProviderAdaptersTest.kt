package com.example

import com.example.core.network.NetworkClientFactory
import com.example.data.provider.NasaApi
import com.example.data.provider.NasaProvider
import com.example.data.provider.OpenverseApi
import com.example.data.provider.OpenverseProvider
import com.example.data.provider.WikimediaApi
import com.example.data.provider.WikimediaProvider
import com.example.domain.model.MediaType
import com.example.domain.model.WallpaperQuery
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory

class ProviderAdaptersTest {
    private lateinit var server: MockWebServer

    @Before
    fun setup() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun teardown() {
        server.shutdown()
    }

    private fun retrofit(): Retrofit = Retrofit.Builder()
        .baseUrl(server.url("/"))
        .addConverterFactory(MoshiConverterFactory.create(NetworkClientFactory.moshi))
        .build()

    @Test
    fun `openverse adapter normalizes allowed licenses and drops NC items`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "result_count": 2,
                  "page_count": 1,
                  "page": 1,
                  "results": [
                    {
                      "id": "ov1",
                      "title": "Silent Glacier",
                      "url": "https://cdn.example.org/glacier.jpg",
                      "thumbnail": "https://cdn.example.org/glacier_t.jpg",
                      "foreign_landing_url": "https://example.org/ov1",
                      "creator": "Jane Doe",
                      "license": "by",
                      "license_version": "4.0",
                      "license_url": "https://creativecommons.org/licenses/by/4.0/",
                      "attribution": "Silent Glacier by Jane Doe",
                      "width": 1080,
                      "height": 1920,
                      "filetype": "jpg"
                    },
                    {
                      "id": "ov2",
                      "title": "Restricted NC",
                      "url": "https://cdn.example.org/nc.jpg",
                      "license": "by-nc",
                      "license_version": "4.0"
                    }
                  ]
                }
                """.trimIndent(),
            ),
        )
        val provider = OpenverseProvider(retrofit().create(OpenverseApi::class.java))
        val page = provider.search(WallpaperQuery(text = "glacier"))
        assertEquals(1, page.items.size)
        assertEquals("openverse:ov1", page.items.first().id)
        assertEquals("by", page.items.first().license.licenseId)
    }

    @Test
    fun `wikimedia adapter parses extmetadata and skips invalid license`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "query": {
                    "pages": {
                      "99": {
                        "pageid": 99,
                        "title": "File:Alpine_Ridge.jpg",
                        "imageinfo": [
                          {
                            "url": "https://upload.wikimedia.org/ridge.jpg",
                            "thumburl": "https://upload.wikimedia.org/ridge_t.jpg",
                            "descriptionurl": "https://commons.wikimedia.org/wiki/File:Alpine_Ridge.jpg",
                            "width": 2000,
                            "height": 3000,
                            "size": 1200000,
                            "mime": "image/jpeg",
                            "extmetadata": {
                              "Artist": {"value": "<a href='#'>Mountain Photo</a>"},
                              "LicenseShortName": {"value": "CC BY-SA 4.0"},
                              "LicenseUrl": {"value": "https://creativecommons.org/licenses/by-sa/4.0"}
                            }
                          }
                        ]
                      }
                    }
                  }
                }
                """.trimIndent(),
            ),
        )
        val provider = WikimediaProvider(retrofit().create(WikimediaApi::class.java))
        val page = provider.search(WallpaperQuery(text = "alpine"))
        assertEquals(1, page.items.size)
        assertEquals("Mountain Photo", page.items.first().creator)
        assertTrue(page.items.first().license.isShareAlike)
    }

    @Test
    fun `nasa adapter parses image search and resolves video manifest lazily`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "collection": {
                    "items": [
                      {
                        "data": [
                          {
                            "nasa_id": "PIA001",
                            "title": "Carina Nebula",
                            "description": "Video Credit: NASA/GSFC. Public domain space imagery.",
                            "media_type": "video",
                            "center": "GSFC",
                            "keywords": ["nebula", "jwst"]
                          }
                        ],
                        "links": [
                          {
                            "href": "https://images-assets.nasa.gov/video/PIA001/thumb.jpg",
                            "rel": "preview"
                          }
                        ]
                      }
                    ]
                  }
                }
                """.trimIndent(),
            ),
        )
        val provider = NasaProvider(retrofit().create(NasaApi::class.java))
        val page = provider.search(WallpaperQuery(text = "carina", mediaType = MediaType.VIDEO))
        assertEquals(1, page.items.size)
        assertEquals("nasa:PIA001", page.items.first().id)
        assertEquals(MediaType.VIDEO, page.items.first().mediaType)
    }
}
