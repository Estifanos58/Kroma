package com.example.app

import android.content.Context
import com.example.core.database.KromaDatabase
import com.example.core.datastore.SettingsRepository
import com.example.core.network.NetworkClientFactory
import com.example.data.provider.EuropeanaApi
import com.example.data.provider.EuropeanaProvider
import com.example.data.provider.NasaApi
import com.example.data.provider.NasaProvider
import com.example.data.provider.OpenverseApi
import com.example.data.provider.OpenverseProvider
import com.example.data.provider.SmithsonianApi
import com.example.data.provider.SmithsonianProvider
import com.example.data.provider.WikimediaApi
import com.example.data.provider.WikimediaProvider
import com.example.data.repository.CommunityRepository
import com.example.data.repository.DownloadManagerRepository
import com.example.data.repository.EncryptedProviderApiKeyStore
import com.example.data.repository.EncryptedSessionTokenStore
import com.example.data.repository.KeyedProviderType
import com.example.data.repository.LocalLibraryRepository
import com.example.data.repository.ProviderApiKeyStore
import com.example.data.repository.WallpaperDiscoveryRepository
import com.example.platform.media.MediaInspectorAndImporter
import com.example.platform.notification.KromaNotificationHelper
import com.example.platform.wallpaper.WallpaperApplyManager
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory

/**
 * Lightweight manual constructor-injection container keeping the dependency graph explicit,
 * zero-reflection, thread-safe, and lazily initialized so cold start avoids unnecessary
 * database, network, Retrofit, and EncryptedSharedPreferences setup.
 */
class KromaContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: KromaDatabase by lazy { KromaDatabase.getInstance(appContext) }
    val settingsRepository: SettingsRepository by lazy { SettingsRepository(appContext) }
    val apiHttpClient by lazy { NetworkClientFactory.createApiOkHttpClient(enableDebugLogs = false) }
    val searchHttpClient by lazy { NetworkClientFactory.createSearchOkHttpClient(apiHttpClient) }
    val mediaHttpClient by lazy { NetworkClientFactory.createMediaOkHttpClient(enableDebugLogs = false) }
    val httpClient get() = apiHttpClient
    val moshi by lazy { NetworkClientFactory.moshi }

    private fun retrofit(baseUrl: String, client: okhttp3.OkHttpClient = apiHttpClient): Retrofit = Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(client)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()

    val providerApiKeyStore: ProviderApiKeyStore by lazy { EncryptedProviderApiKeyStore(appContext) }

    val openverseProvider: OpenverseProvider by lazy {
        OpenverseProvider(retrofit("https://api.openverse.org/", searchHttpClient).create(OpenverseApi::class.java))
    }
    val wikimediaProvider: WikimediaProvider by lazy {
        WikimediaProvider(retrofit("https://commons.wikimedia.org/", searchHttpClient).create(WikimediaApi::class.java))
    }
    val nasaProvider: NasaProvider by lazy {
        NasaProvider(retrofit("https://images-api.nasa.gov/", searchHttpClient).create(NasaApi::class.java))
    }
    val smithsonianProvider: SmithsonianProvider by lazy {
        SmithsonianProvider(
            api = retrofit("https://api.si.edu/", searchHttpClient).create(SmithsonianApi::class.java),
            apiKeyProvider = { providerApiKeyStore.getKey(KeyedProviderType.SMITHSONIAN) },
        )
    }
    val europeanaProvider: EuropeanaProvider by lazy {
        EuropeanaProvider(
            api = retrofit("https://api.europeana.eu/", searchHttpClient).create(EuropeanaApi::class.java),
            apiKeyProvider = { providerApiKeyStore.getKey(KeyedProviderType.EUROPEANA) },
        )
    }

    val discoveryRepository: WallpaperDiscoveryRepository by lazy {
        WallpaperDiscoveryRepository(
            providers = listOf(
                openverseProvider,
                wikimediaProvider,
                nasaProvider,
                smithsonianProvider,
                europeanaProvider,
            ),
            wallpaperDao = database.wallpaperDao(),
        )
    }

    val libraryRepository: LocalLibraryRepository by lazy {
        LocalLibraryRepository(
            context = appContext,
            database = database,
            wallpaperDao = database.wallpaperDao(),
            localMediaDao = database.localMediaDao(),
            collectionDao = database.collectionDao(),
            favoriteDao = database.favoriteDao(),
            historyDao = database.historyDao(),
            downloadDao = database.downloadDao(),
            screenWallpaperStateDao = database.screenWallpaperStateDao(),
        )
    }

    val downloadManager: DownloadManagerRepository by lazy {
        DownloadManagerRepository(
            context = appContext,
            httpClient = mediaHttpClient,
            downloadDao = database.downloadDao(),
            wallpaperDao = database.wallpaperDao(),
            protectedMediaIds = {
                val favoriteIds = database.favoriteDao().getAll().map { it.mediaId }
                val collectionItemIds = database.collectionDao().getAllCrossRefs().map { it.mediaId }
                val schedulePlaylistIds = database.playlistDao().getAllSchedules()
                    .map { it.playlistId }
                    .distinct()
                val playlistItemIds = schedulePlaylistIds.flatMap { playlistId ->
                    database.playlistDao().getById(playlistId)
                        ?.itemIdsCsv
                        ?.split(',')
                        ?.map { it.trim() }
                        ?.filter { it.isNotEmpty() }
                        .orEmpty()
                }
                (favoriteIds + collectionItemIds + playlistItemIds).toSet()
            },
        )
    }

    val communityRepository: CommunityRepository by lazy {
        CommunityRepository(
            httpClient = apiHttpClient,
            moderationDao = database.moderationDao(),
            tokenStore = EncryptedSessionTokenStore(appContext),
        )
    }

    val wallpaperApplyManager: WallpaperApplyManager by lazy { WallpaperApplyManager(appContext) }
    val mediaImporter: MediaInspectorAndImporter by lazy { MediaInspectorAndImporter(appContext) }
    val notificationHelper: KromaNotificationHelper by lazy { KromaNotificationHelper(appContext) }
    val messageBus: KromaMessageBus by lazy { KromaMessageBus() }
}
