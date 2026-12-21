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
        assertTrue(euReq.path!!.contains("wskey=eu-live-5678"))

        // Update Europeana key -> new key sent on next call
        store.setKey(KeyedProviderType.EUROPEANA, "eu-rotated-9999")
        server.enqueue(MockResponse().setBody("""{"totalResults": 0, "items": []}"""))
        europeana.search(WallpaperQuery(text = "sky"))
        assertTrue(server.takeRequest().path!!.contains("wskey=eu-rotated-9999"))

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
}
