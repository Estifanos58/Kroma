package com.example.data.provider

import com.example.domain.model.ProviderPage
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperQuery

/**
 * Common provider-agnostic contract matching Master Plan Section 3.4.
 * UI never touches provider-specific JSON DTOs.
 */
interface WallpaperProvider {
    val providerId: String
    val displayName: String
    val supportsVideo: Boolean
    val requiresApiKey: Boolean
    val isConfigured: Boolean

    suspend fun search(query: WallpaperQuery): ProviderPage<Wallpaper>
    suspend fun getDetails(providerItemId: String): Wallpaper?
}
