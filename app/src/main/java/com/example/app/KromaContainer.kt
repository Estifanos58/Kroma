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
 * zero-reflection, and easily testable.
 */
class KromaContainer(context: Context) {
    private val appContext = context.applicationContext

    val database = KromaDatabase.getInstance(appContext)
    val settingsRepository = SettingsRepository(appContext)
    val apiHttpClient = NetworkClientFactory.createApiOkHttpClient(enableDebugLogs = false)
    val searchHttpClient = NetworkClientFactory.createSearchOkHttpClient(apiHttpClient)
    val mediaHttpClient = NetworkClientFactory.createMediaOkHttpClient(enableDebugLogs = false)
    val httpClient = apiHttpClient
    val moshi = NetworkClientFactory.moshi

    private fun retrofit(baseUrl: String, client: okhttp3.OkHttpClient = apiHttpClient): Retrofit = Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(client)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()

    val providerApiKeyStore: ProviderApiKeyStore = EncryptedProviderApiKeyStore(appContext)

    val openverseProvider = OpenverseProvider(retrofit("https://api.openverse.org/", searchHttpClient).create(OpenverseApi::class.java))
    val wikimediaProvider = WikimediaProvider(retrofit("https://commons.wikimedia.org/", searchHttpClient).create(WikimediaApi::class.java))
    val nasaProvider = NasaProvider(retrofit("https://images-api.nasa.gov/", searchHttpClient).create(NasaApi::class.java))
    val smithsonianProvider = SmithsonianProvider(
        api = retrofit("https://api.si.edu/", searchHttpClient).create(SmithsonianApi::class.java),
        apiKeyProvider = { providerApiKeyStore.getKey(KeyedProviderType.SMITHSONIAN) },
    )
    val europeanaProvider = EuropeanaProvider(
        api = retrofit("https://api.europeana.eu/", searchHttpClient).create(EuropeanaApi::class.java),
        apiKeyProvider = { providerApiKeyStore.getKey(KeyedProviderType.EUROPEANA) },
    )

    val discoveryRepository = WallpaperDiscoveryRepository(
        providers = listOf(
            openverseProvider,
            wikimediaProvider,
            nasaProvider,
            smithsonianProvider,
            europeanaProvider,
        ),
        wallpaperDao = database.wallpaperDao(),
    )

    val libraryRepository = LocalLibraryRepository(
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

    val downloadManager = DownloadManagerRepository(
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

    val communityRepository = CommunityRepository(
        httpClient = apiHttpClient,
        moderationDao = database.moderationDao(),
        tokenStore = EncryptedSessionTokenStore(appContext),
    )

    val wallpaperApplyManager = WallpaperApplyManager(appContext)
    val mediaImporter = MediaInspectorAndImporter(appContext)
    val notificationHelper = KromaNotificationHelper(appContext)
    val messageBus = KromaMessageBus()
}
