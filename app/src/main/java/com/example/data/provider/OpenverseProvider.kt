package com.example.data.provider

import com.example.core.coroutines.runCatchingCancellable
import com.example.data.local.orientationFromSize
import com.example.domain.model.MediaType
import com.example.domain.model.ProviderIssue
import com.example.domain.model.ProviderPage
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperQuery
import com.example.domain.policy.LicensePolicy
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

interface OpenverseApi {
    @GET("v1/images/")
    suspend fun searchImages(
        @Query("q") query: String,
        @Query("page") page: Int = 1,
        @Query("page_size") pageSize: Int = 20,
        @Query("license") license: String = "cc0,pdm,by,by-sa",
        @Query("mature") mature: Boolean = false,
        @Query("aspect_ratio") aspectRatio: String? = null,
    ): OpenverseSearchResponse

    @GET("v1/images/{id}/")
    suspend fun getImage(@Path("id") id: String): OpenverseImageDto
}

@JsonClass(generateAdapter = true)
data class OpenverseSearchResponse(
    val result_count: Int = 0,
    val page_count: Int = 0,
    val page: Int = 1,
    val results: List<OpenverseImageDto> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class OpenverseImageDto(
    val id: String = "",
    val title: String? = null,
    @Json(name = "foreign_landing_url") val foreignLandingUrl: String? = null,
    val url: String? = null,
    val thumbnail: String? = null,
    val creator: String? = null,
    val license: String? = null,
    @Json(name = "license_version") val licenseVersion: String? = null,
    @Json(name = "license_url") val licenseUrl: String? = null,
    val attribution: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val filetype: String? = null,
    val filesize: Long? = null,
    val tags: List<OpenverseTagDto>? = null,
    val source: String? = null,
)

@JsonClass(generateAdapter = true)
data class OpenverseTagDto(val name: String? = null)

class OpenverseProvider(
    private val api: OpenverseApi,
) : WallpaperProvider {
    override val providerId: String = "openverse"
    override val displayName: String = "Openverse"
    override val supportsVideo: Boolean = false
    override val requiresApiKey: Boolean = false
    override val isConfigured: Boolean = true

    override suspend fun search(query: WallpaperQuery): ProviderPage<Wallpaper> {
        if (query.mediaType == MediaType.VIDEO) {
            return ProviderPage(emptyList(), query.page, false, providerId)
        }
        val searchTerm = query.text.trim().ifEmpty { "landscape photography" }
        val response = api.searchImages(
            query = searchTerm,
            page = query.page,
            pageSize = query.pageSize.coerceIn(1, 20),
            license = "cc0,pdm,by,by-sa",
            aspectRatio = when (query.orientation) {
                com.example.domain.model.WallpaperOrientation.PORTRAIT -> "tall"
                com.example.domain.model.WallpaperOrientation.LANDSCAPE -> "wide"
                com.example.domain.model.WallpaperOrientation.SQUARE -> "square"
                else -> null
            },
        )
        val normalized = withContext(Dispatchers.Default) {
            response.results.mapNotNull { it.toDomain(query.categoryId) }
        }
        return ProviderPage(
            items = normalized,
            page = query.page,
            hasMore = query.page < response.page_count && normalized.isNotEmpty(),
            providerId = providerId,
            errors = if (response.results.isNotEmpty() && normalized.isEmpty()) {
                listOf(ProviderIssue(providerId, "Items excluded by license allow-list."))
            } else emptyList(),
        )
    }

    override suspend fun getDetails(providerItemId: String): Wallpaper? {
        return runCatchingCancellable {
            val dto = api.getImage(providerItemId)
            withContext(Dispatchers.Default) { dto.toDomain(null) }
        }.getOrNull()
    }

    private fun OpenverseImageDto.toDomain(categoryId: String?): Wallpaper? {
        val rawUrl = LicensePolicy.normalizeMediaUrl(url) ?: return null
        val thumb = LicensePolicy.normalizeMediaUrl(thumbnail) ?: rawUrl
        val displayTitle = title?.takeIf { it.isNotBlank() }?.trim() ?: "Openverse Artwork"
        val versionSuffix = licenseVersion?.takeIf { it.isNotBlank() }?.let { " $it" }.orEmpty()
        val rawName = license?.let { "CC ${it.uppercase()}$versionSuffix" }?.replace("CC CC0", "CC0")?.replace("CC PDM", "Public Domain")
        val evaluated = LicensePolicy.evaluate(
            rawSlug = license,
            rawName = rawName,
            rawUrl = licenseUrl,
            creator = creator,
            title = displayTitle,
            rawAttribution = LicensePolicy.stripHtml(attribution),
        ) ?: return null

        val w = width ?: 0
        val h = height ?: 0
        return Wallpaper(
            id = "openverse:$id",
            providerId = providerId,
            providerItemId = id,
            mediaType = MediaType.IMAGE,
            title = displayTitle,
            description = source?.let { "Indexed from $it via Openverse." }.orEmpty(),
            creator = creator?.takeIf { it.isNotBlank() } ?: "Unknown creator",
            tags = tags?.mapNotNull { it.name?.trim() }?.filter { it.isNotEmpty() }?.take(12).orEmpty(),
            categoryIds = listOfNotNull(categoryId),
            previewUri = thumb,
            thumbnailUri = thumb,
            downloadUri = rawUrl,
            sourcePageUri = foreignLandingUrl?.takeIf { LicensePolicy.isSafeHttpUrl(it) }.orEmpty(),
            license = evaluated,
            width = w,
            height = h,
            aspectRatio = if (h > 0) w.toFloat() / h.toFloat() else 0f,
            mimeType = filetype?.let { "image/${it.lowercase().replace("jpg", "jpeg")}" } ?: "image/jpeg",
            fileSizeBytes = filesize ?: 0L,
            orientation = orientationFromSize(w, h),
        )
    }
}
