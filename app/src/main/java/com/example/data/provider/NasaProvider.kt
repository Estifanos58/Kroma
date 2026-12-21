package com.example.data.provider

import com.example.domain.model.MediaType
import com.example.domain.model.ProviderPage
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperOrientation
import com.example.domain.model.WallpaperQuery
import com.example.domain.policy.LicensePolicy
import com.squareup.moshi.Json
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

interface NasaApi {
    @GET("search")
    suspend fun search(
        @Query("q") query: String,
        @Query("media_type") mediaType: String = "image",
        @Query("page") page: Int = 1,
    ): NasaSearchResponse

    @GET("asset/{nasa_id}")
    suspend fun getAssetManifest(@Path("nasa_id") nasaId: String): NasaAssetResponse
}

data class NasaSearchResponse(val collection: NasaCollectionDto? = null)
data class NasaCollectionDto(val items: List<NasaItemDto> = emptyList())
data class NasaItemDto(
    val href: String? = null,
    val data: List<NasaDataDto> = emptyList(),
    val links: List<NasaLinkDto> = emptyList(),
)

data class NasaDataDto(
    @Json(name = "nasa_id") val nasaId: String = "",
    val title: String? = null,
    val description: String? = null,
    val center: String? = null,
    @Json(name = "media_type") val mediaType: String? = null,
    val keywords: List<String>? = null,
    val photographer: String? = null,
    @Json(name = "secondary_creator") val secondaryCreator: String? = null,
)

data class NasaLinkDto(
    val href: String? = null,
    val rel: String? = null,
    val render: String? = null,
)

data class NasaAssetResponse(val collection: NasaAssetCollection? = null)
data class NasaAssetCollection(val items: List<NasaAssetItem> = emptyList())
data class NasaAssetItem(val href: String = "")

class NasaProvider(
    private val api: NasaApi,
) : WallpaperProvider {
    override val providerId: String = "nasa"
    override val displayName: String = "NASA Images & Video"
    override val supportsVideo: Boolean = true
    override val requiresApiKey: Boolean = false
    override val isConfigured: Boolean = true

    override suspend fun search(query: WallpaperQuery): ProviderPage<Wallpaper> {
        val term = query.text.trim().ifEmpty { "nebula galaxy" }
        val typeParam = when (query.mediaType) {
            MediaType.VIDEO -> "video"
            MediaType.IMAGE -> "image"
            null -> "image,video"
        }
        val response = api.search(query = term, mediaType = typeParam, page = query.page)
        val items = response.collection?.items.orEmpty()
        val normalized = items.take(query.pageSize).mapNotNull { it.toDomain(query.categoryId) }
        return ProviderPage(
            items = normalized,
            page = query.page,
            hasMore = items.size >= 50,
            providerId = providerId,
        )
    }

    override suspend fun getDetails(providerItemId: String): Wallpaper? {
        val searchRes = runCatching { api.search(query = providerItemId, mediaType = "image,video", page = 1) }.getOrNull()
        val item = searchRes?.collection?.items?.firstOrNull { it.data.firstOrNull()?.nasaId == providerItemId }
            ?: return null
        val base = item.toDomain(null) ?: return null
        val manifestUrls = runCatching { api.getAssetManifest(providerItemId).collection?.items?.map { it.href }.orEmpty() }
            .getOrDefault(emptyList())
            .filter { LicensePolicy.isSafeHttpUrl(it) }

        val bestDownload = if (base.mediaType == MediaType.VIDEO) {
            manifestUrls.firstOrNull { it.endsWith("~medium.mp4", true) }
                ?: manifestUrls.firstOrNull { it.endsWith("~mobile.mp4", true) }
                ?: manifestUrls.firstOrNull { it.endsWith(".mp4", true) }
        } else {
            manifestUrls.firstOrNull { it.endsWith("~large.jpg", true) }
                ?: manifestUrls.firstOrNull { it.endsWith("~orig.jpg", true) }
                ?: manifestUrls.firstOrNull { it.endsWith("~medium.jpg", true) }
                ?: base.downloadUri
        }
        return base.copy(
            downloadUri = bestDownload,
            previewUri = if (base.mediaType == MediaType.IMAGE) bestDownload ?: base.previewUri else base.previewUri,
            mimeType = if (base.mediaType == MediaType.VIDEO) "video/mp4" else "image/jpeg",
        )
    }

    private fun NasaItemDto.toDomain(categoryId: String?): Wallpaper? {
        val meta = data.firstOrNull() ?: return null
        val nasaId = meta.nasaId.takeIf { it.isNotBlank() } ?: return null
        val isVideo = meta.mediaType.equals("video", ignoreCase = true)
        val thumb = links.firstOrNull { it.rel == "preview" }?.href
            ?.takeIf { LicensePolicy.isSafeHttpUrl(it) }
            ?: links.firstOrNull()?.href?.takeIf { LicensePolicy.isSafeHttpUrl(it) }
            ?: return null

        val creator = meta.photographer?.takeIf { it.isNotBlank() }
            ?: meta.secondaryCreator?.takeIf { it.isNotBlank() }
            ?: meta.center?.takeIf { it.isNotBlank() }?.let { "NASA/$it" }
            ?: "NASA"

        val license = LicensePolicy.evaluate(
            rawSlug = null,
            creator = creator,
            title = meta.title ?: nasaId,
            rightsStatement = "NASA media asset (review third-party credits, logos, and non-endorsement rules).",
            forcePublicDomain = true,
        ) ?: return null

        return Wallpaper(
            id = "nasa:$nasaId",
            providerId = providerId,
            providerItemId = nasaId,
            mediaType = if (isVideo) MediaType.VIDEO else MediaType.IMAGE,
            title = meta.title?.takeIf { it.isNotBlank() } ?: nasaId,
            description = LicensePolicy.stripHtml(meta.description).take(500),
            creator = creator,
            tags = meta.keywords.orEmpty().take(10),
            categoryIds = listOfNotNull(categoryId ?: "space"),
            previewUri = thumb,
            thumbnailUri = thumb,
            downloadUri = if (isVideo) null else thumb, // Video manifest resolved lazily in getDetails()
            sourcePageUri = "https://images.nasa.gov/details/$nasaId",
            license = license,
            mimeType = if (isVideo) "video/mp4" else "image/jpeg",
            orientation = WallpaperOrientation.LANDSCAPE,
        )
    }
}
