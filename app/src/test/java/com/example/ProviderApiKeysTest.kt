package com.example

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.database.KromaDatabase
import com.example.core.network.NetworkClientFactory
import com.example.data.provider.EuropeanaApi
import com.example.data.provider.EuropeanaProvider
import com.example.data.provider.SmithsonianApi
import com.example.data.provider.SmithsonianProvider
import com.example.data.repository.InMemoryProviderApiKeyStore
import com.example.data.repository.KeyedProviderType
import com.example.data.repository.ProviderApiKeysStatus
import com.example.data.repository.WallpaperDiscoveryRepository
import com.example.domain.model.AppSettings
import com.example.domain.model.ThemeMode
import com.example.domain.model.WallpaperQuery
import com.example.feature.settings.SettingsScreen
import com.example.ui.theme.KromaTheme
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ProviderApiKeysTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var server: MockWebServer
    private lateinit var db: KromaDatabase

    @Before
    fun setup() {
        server = MockWebServer()
        server.start()
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, KromaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun teardown() {
        db.close()
        server.shutdown()
    }

    private fun retrofit(): Retrofit = Retrofit.Builder()
        .baseUrl(server.url("/"))
        .addConverterFactory(MoshiConverterFactory.create(NetworkClientFactory.moshi))
        .build()

    @Test
    fun `api key store trims keys, masks hints, and updates status flow without exposing raw secrets`() {
        val store = InMemoryProviderApiKeyStore()
        assertFalse(store.statusFlow.value.smithsonianConfigured)
        assertFalse(store.statusFlow.value.europeanaConfigured)
        assertNull(store.getKey(KeyedProviderType.SMITHSONIAN))

        assertTrue(store.setKey(KeyedProviderType.SMITHSONIAN, "  si-secret-9876  "))
        assertEquals("si-secret-9876", store.getKey(KeyedProviderType.SMITHSONIAN))
        assertTrue(store.statusFlow.value.smithsonianConfigured)
        assertEquals("••••9876", store.statusFlow.value.smithsonianHint)
        assertFalse(store.statusFlow.value.toString().contains("si-secret-9876"))

        // Short keys do not leak characters in hint
        assertTrue(store.setKey(KeyedProviderType.EUROPEANA, "abc"))
        assertEquals("Configured", store.statusFlow.value.europeanaHint)

        // Blank overwrite removes key
        assertFalse(store.setKey(KeyedProviderType.SMITHSONIAN, "   "))
        assertFalse(store.statusFlow.value.smithsonianConfigured)
        assertNull(store.getKey(KeyedProviderType.SMITHSONIAN))

        store.removeKey(KeyedProviderType.EUROPEANA)
        assertFalse(store.statusFlow.value.europeanaConfigured)
        assertNull(store.getKey(KeyedProviderType.EUROPEANA))
    }

    @Test
    fun `smithsonian and europeana providers dynamically enable, update key, and disable when removed`() = runTest {
        val store = InMemoryProviderApiKeyStore()
        val smithsonian = SmithsonianProvider(
            api = retrofit().create(SmithsonianApi::class.java),
            apiKeyProvider = { store.getKey(KeyedProviderType.SMITHSONIAN) },
        )
        val europeana = EuropeanaProvider(
            api = retrofit().create(EuropeanaApi::class.java),
            apiKeyProvider = { store.getKey(KeyedProviderType.EUROPEANA) },
        )
        val repo = WallpaperDiscoveryRepository(listOf(smithsonian, europeana), db.wallpaperDao())

        // Disabled when keys are absent; no HTTP requests made
        assertFalse(smithsonian.isConfigured)
        assertFalse(europeana.isConfigured)
        val missingPage = smithsonian.search(WallpaperQuery(text = "landscape"))
        assertTrue(missingPage.items.isEmpty())
        assertTrue(missingPage.errors.first().isNotConfigured)
        val repoDisabled = repo.search(WallpaperQuery(text = "landscape", providerFilter = "smithsonian"))
        assertTrue(repoDisabled.errors.first().isNotConfigured)
        assertEquals(0, server.requestCount)

        // Add keys at runtime -> immediately enabled
        store.setKey(KeyedProviderType.SMITHSONIAN, "  si-live-1234  ")
        store.setKey(KeyedProviderType.EUROPEANA, "eu-live-5678")
        assertTrue(smithsonian.isConfigured)
        assertTrue(europeana.isConfigured)

        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "response": {
                    "rowCount": 1,
                    "rows": [
                      {
                        "id": "si-1",
                        "title": "Blue Ridge",
                        "content": {
                          "descriptiveNonRepeating": {
                            "record_link": "https://www.si.edu/object/si-1",
                            "data_source": "Smithsonian American Art Museum",
                            "online_media": {
                              "media": [
                                {
                                  "type": "Images",
                                  "content": "https://ids.si.edu/ids/deliveryService?id=1",
                                  "thumbnail": "https://ids.si.edu/ids/deliveryService?id=1t",
                                  "usage": { "access": "CC0" }
                                }
                              ]
                            }
                          }
                        }
                      }
                    ]
                  }
                }
                """.trimIndent(),
            ),
        )
        val siResult = repo.search(WallpaperQuery(text = "ridge", providerFilter = "smithsonian"))
        assertEquals(1, siResult.items.size)
        val siReq = server.takeRequest()
        assertTrue(siReq.path!!.contains("api_key=si-live-1234"))

        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "totalResults": 1,
                  "items": [
                    {
                      "id": "/eu/1",
                      "title": ["Alpine Sketch"],
                      "dcCreator": ["Museum Archive"],
                      "edmPreview": ["https://api.europeana.eu/thumbnail/1.jpg"],
                      "edmIsShownBy": ["https://api.europeana.eu/full/1.jpg"],
                      "guid": "https://www.europeana.eu/item/eu/1",
                      "rights": ["http://creativecommons.org/publicdomain/zero/1.0/"]
                    }
                  ]
                }
                """.trimIndent(),
            ),
        )
        val euResult = repo.search(WallpaperQuery(text = "alpine", providerFilter = "europeana"))
        assertEquals(1, euResult.items.size)
        val euReq = server.takeRequest()
        assertEquals("eu-live-5678", euReq.getHeader("X-Api-Key"))
        assertFalse("Europeana must not send deprecated wskey query parameter", euReq.path!!.contains("wskey="))

        // Update Europeana key -> new key sent via X-Api-Key header on next call
        store.setKey(KeyedProviderType.EUROPEANA, "eu-rotated-9999")
        server.enqueue(MockResponse().setBody("""{"success": true, "totalResults": 0, "items": []}"""))
        europeana.search(WallpaperQuery(text = "sky"))
        val rotatedReq = server.takeRequest()
        assertEquals("eu-rotated-9999", rotatedReq.getHeader("X-Api-Key"))
        assertFalse(rotatedReq.path!!.contains("wskey="))

        // Remove keys -> both integrations disabled again without restart
        store.removeKey(KeyedProviderType.SMITHSONIAN)
        store.removeKey(KeyedProviderType.EUROPEANA)
        assertFalse(smithsonian.isConfigured)
        assertFalse(europeana.isConfigured)
        val afterRemoval = repo.search(WallpaperQuery(text = "ridge", providerFilter = "europeana"))
        assertTrue(afterRemoval.errors.first().isNotConfigured)
    }

    @Test
    fun `settings screen Provider API Keys allows saving updating and removing keys`() {
        val store = InMemoryProviderApiKeyStore()
        var status by mutableStateOf(store.statusFlow.value)

        composeRule.setContent {
            KromaTheme(themeMode = ThemeMode.AMOLED, dynamicColor = false) {
                SettingsScreen(
                    settings = AppSettings(),
                    schedule = null,
                    cacheBytes = 0L,
                    managedStorageBytes = 0L,
                    communityConfigured = false,
                    providerKeysStatus = status,
                    onSaveProviderApiKey = { provider, key ->
                        store.setKey(provider, key)
                        status = store.statusFlow.value
                    },
                    onRemoveProviderApiKey = { provider ->
                        store.removeKey(provider)
                        status = store.statusFlow.value
                    },
                    onSetThemeMode = {},
                    onSetDynamicColor = {},
                    onSetGridDensity = {},
                    onSetDownloadQuality = {},
                    onSetWifiOnly = {},
                    onSetPreferredTarget = {},
                    onOpenAutoChanger = {},
                    onSetNotificationDownloads = {},
                    onSetNotificationDaily = {},
                    onSetNotificationRotation = {},
                    onSetQuietHours = { _, _, _ -> },
                    onSetParallax = { _, _, _ -> },
                    onClearCache = {},
                    onOpenCommunity = {},
                )
            }
        }

        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_provider_api_keys_card"))
        composeRule.onNodeWithTag("settings_provider_api_keys_card").assertIsDisplayed()
        composeRule.onNodeWithTag("smithsonian_api_key_status").assertTextContains("Disabled")
        composeRule.onNodeWithTag("smithsonian_api_key_save").assertIsNotEnabled()
        composeRule.onNodeWithTag("smithsonian_api_key_remove").assertIsNotEnabled()

        // Enter Smithsonian key and save
        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("smithsonian_api_key_remove"))
        composeRule.onNodeWithTag("smithsonian_api_key_input").performTextInput("demo-si-key-5678")
        composeRule.onNodeWithTag("smithsonian_api_key_save").assertIsEnabled().performClick()

        assertEquals("demo-si-key-5678", store.getKey(KeyedProviderType.SMITHSONIAN))
        composeRule.onNodeWithTag("smithsonian_api_key_status").assertTextContains("Configured · ••••5678")
        composeRule.onNodeWithTag("smithsonian_api_key_remove").assertIsEnabled()

        // Update key to new value
        composeRule.onNodeWithTag("smithsonian_api_key_input").performTextInput("updated-si-key-4321")
        composeRule.onNodeWithTag("smithsonian_api_key_save").performClick()
        assertEquals("updated-si-key-4321", store.getKey(KeyedProviderType.SMITHSONIAN))
        composeRule.onNodeWithTag("smithsonian_api_key_status").assertTextContains("Configured · ••••4321")

        // Remove key
        composeRule.onNodeWithTag("smithsonian_api_key_remove").performClick()
        assertNull(store.getKey(KeyedProviderType.SMITHSONIAN))
        composeRule.onNodeWithTag("smithsonian_api_key_status").assertTextContains("Disabled")
        composeRule.onNodeWithTag("smithsonian_api_key_remove").assertIsNotEnabled()

        // Save and remove Europeana key
        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("europeana_api_key_remove"))
        composeRule.onNodeWithTag("europeana_api_key_input").performTextInput("eu-key-9012")
        composeRule.onNodeWithTag("europeana_api_key_save").performClick()
        assertEquals("eu-key-9012", store.getKey(KeyedProviderType.EUROPEANA))
        composeRule.onNodeWithTag("europeana_api_key_status").assertTextContains("Configured · ••••9012")

        composeRule.onNodeWithTag("europeana_api_key_remove").performClick()
        assertNull(store.getKey(KeyedProviderType.EUROPEANA))
        composeRule.onNodeWithTag("europeana_api_key_status").assertTextContains("Disabled")
    }

    @Test
    fun `europeana license urls recognize open licenses and strictly reject restricted rights`() = runTest {
        val store = InMemoryProviderApiKeyStore().apply { setKey(KeyedProviderType.EUROPEANA, "eu-lic-key") }
        val europeana = EuropeanaProvider(
            api = retrofit().create(EuropeanaApi::class.java),
            apiKeyProvider = { store.getKey(KeyedProviderType.EUROPEANA) },
        )
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "success": true,
                  "totalResults": 7,
                  "items": [
                    {
                      "id": "/ok/cc0",
                      "title": ["CC0 Item"],
                      "edmPreview": ["http://api.europeana.eu/thumb/cc0.jpg"],
                      "rights": ["http://creativecommons.org/publicdomain/zero/1.0/"]
                    },
                    {
                      "id": "/ok/pdm",
                      "title": ["PDM Item"],
                      "edmPreview": ["https://api.europeana.eu/thumb/pdm.jpg"],
                      "rights": ["http://creativecommons.org/publicdomain/mark/1.0/"]
                    },
                    {
                      "id": "/ok/by",
                      "title": ["BY Item"],
                      "edmPreview": ["https://api.europeana.eu/thumb/by.jpg"],
                      "rights": ["http://creativecommons.org/licenses/by/4.0/"]
                    },
                    {
                      "id": "/ok/bysa",
                      "title": ["BY-SA Item"],
                      "edmPreview": ["https://api.europeana.eu/thumb/bysa.jpg"],
                      "rights": ["https://creativecommons.org/licenses/by-sa/3.0/"]
                    },
                    {
                      "id": "/bad/nc",
                      "title": ["NC Item"],
                      "edmPreview": ["https://api.europeana.eu/thumb/nc.jpg"],
                      "rights": ["http://creativecommons.org/licenses/by-nc/4.0/"]
                    },
                    {
                      "id": "/bad/inc",
                      "title": ["InC Item"],
                      "edmPreview": ["https://api.europeana.eu/thumb/inc.jpg"],
                      "rights": ["http://rightsstatements.org/vocab/InC/1.0/"]
                    },
                    {
                      "id": "/bad/mixed",
                      "title": ["Mixed Rights Item"],
                      "edmPreview": ["https://api.europeana.eu/thumb/mixed.jpg"],
                      "rights": [
                        "http://creativecommons.org/licenses/by/4.0/",
                        "http://rightsstatements.org/vocab/CNE/1.0/"
                      ]
                    }
                  ]
                }
                """.trimIndent(),
            ),
        )

        val page = europeana.search(WallpaperQuery(text = "painting"))
        assertEquals(listOf("europeana:/ok/cc0", "europeana:/ok/pdm", "europeana:/ok/by", "europeana:/ok/bysa"), page.items.map { it.id })
        // HTTP URL on api.europeana.eu is safely upgraded to HTTPS
        assertEquals("https://api.europeana.eu/thumb/cc0.jpg", page.items.first().thumbnailUri)
    }

    @Test
    fun `smithsonian and europeana surface actionable upstream errors without leaking keys`() = runTest {
        val store = InMemoryProviderApiKeyStore().apply {
            setKey(KeyedProviderType.SMITHSONIAN, "si-secret-abc")
            setKey(KeyedProviderType.EUROPEANA, "eu-secret-xyz")
        }
        val smithsonian = SmithsonianProvider(
            api = retrofit().create(SmithsonianApi::class.java),
            apiKeyProvider = { store.getKey(KeyedProviderType.SMITHSONIAN) },
        )
        val europeana = EuropeanaProvider(
            api = retrofit().create(EuropeanaApi::class.java),
            apiKeyProvider = { store.getKey(KeyedProviderType.EUROPEANA) },
        )
        val repo = WallpaperDiscoveryRepository(listOf(smithsonian, europeana), db.wallpaperDao())

        // Europeana HTTP 200 with success:false payload
        server.enqueue(MockResponse().setBody("""{"success": false, "error": "Invalid key eu-secret-xyz"}"""))
        val euLogicalErr = repo.search(WallpaperQuery(text = "sky", providerFilter = "europeana"))
        assertTrue(euLogicalErr.items.isEmpty())
        assertEquals(1, euLogicalErr.errors.size)
        assertTrue(euLogicalErr.errors.first().message.contains("Europeana:"))
        assertFalse(euLogicalErr.errors.first().message.contains("eu-secret-xyz"))

        // Smithsonian HTTP 403 invalid API key
        server.enqueue(
            MockResponse()
                .setResponseCode(403)
                .setBody("""{"error":{"code":"API_KEY_INVALID","message":"An invalid api_key=si-secret-abc was supplied."}}"""),
        )
        val siHttpErr = repo.search(WallpaperQuery(text = "nature", providerFilter = "smithsonian"))
        assertTrue(siHttpErr.items.isEmpty())
        assertEquals(1, siHttpErr.errors.size)
        val siMsg = siHttpErr.errors.first().message
        assertTrue("Expected invalid key hint, got: $siMsg", siMsg.contains("rejected the API key"))
        assertTrue("Expected HTTP 403, got: $siMsg", siMsg.contains("403"))
        assertFalse("Must redact api_key query secret: $siMsg", siMsg.contains("si-secret-abc"))
    }

    @Test
    fun `explore filter sheet includes smithsonian and europeana and shows provider error details`() {
        var latestQuery = WallpaperQuery(text = "museum")
        composeRule.setContent {
            KromaTheme(themeMode = ThemeMode.AMOLED, dynamicColor = false) {
                com.example.feature.explore.ExploreScreen(
                    query = latestQuery,
                    results = emptyList(),
                    favoriteIds = emptySet(),
                    gridDensity = com.example.domain.model.GridDensity.COMFORTABLE,
                    hasMore = false,
                    isLoading = false,
                    issues = listOf(
                        com.example.domain.model.ProviderIssue(
                            providerId = "europeana",
                            message = "Add your optional Europeana API key in Settings > Provider API Keys.",
                            isNotConfigured = true,
                        ),
                    ),
                    onQueryChange = { latestQuery = it },
                    onSearch = {},
                    onLoadMore = {},
                    onWallpaperClick = {},
                    onToggleFavorite = {},
                )
            }
        }

        // Empty state shows exact provider-specific message
        composeRule.onNodeWithTag("explore_issue_europeana").assertIsDisplayed()
        composeRule.onNodeWithTag("explore_filter_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("explore_provider_smithsonian").assertIsDisplayed().performClick()
        assertEquals("smithsonian", latestQuery.providerFilter)
        composeRule.onNodeWithTag("explore_provider_europeana").assertIsDisplayed().performClick()
        assertEquals("europeana", latestQuery.providerFilter)
    }
}
