package com.example.domain.model

/**
 * Neutral future extension point referenced in Master Plan Section 13.
 * AI wallpaper generation is explicitly deferred to a future release.
 * Do NOT ship fake implementations or paid AI dependencies in this release.
 */
interface WallpaperGenerationProvider {
    val providerId: String
    val isAvailable: Boolean
    suspend fun generateWallpaper(prompt: String, style: String? = null): Result<Wallpaper>
}
