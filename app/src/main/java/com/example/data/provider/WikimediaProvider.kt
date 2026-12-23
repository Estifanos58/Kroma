package com.example.data.provider

import com.example.core.coroutines.runCatchingCancellable
import com.example.data.local.orientationFromSize
import com.example.domain.model.MediaType
import com.example.domain.model.ProviderPage
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperQuery
import com.example.domain.policy.LicensePolicy
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import retrofit2.http.GET
import retrofit2.http.Query

interface WikimediaApi {
    @GET("w/api.php")
    suspend fun searchMedia(
        @Query("action") action: String = "query",
        @Query("format") format: String = "json",
        @Query("generator") generator: String = "search",
        @Query("gsrnamespace") namespace: Int = 6,
        @Query("gsrsearch") search: String,
        @Query("gsrlimit") limit: Int = 20,
        @Query("gsroffset") offset: Int = 0,
        @Query("prop") prop: String = "imageinfo",
        @Query("iiprop") iiProp: String = "url|size|mime|extmetadata",
        @Query("iiurlwidth") thumbWidth: Int = 720,
        @Query("iiextmetadatafilter") metadataFilter: String = "Artist|Credit|ImageDescription|LicenseShortName|LicenseUrl|ObjectName|UsageTerms",
    ): WikimediaResponse

    @GET("w/api.php")
    suspend fun getByTitle(
        @Query("action") action: String = "query",
        @Query("format") format: String = "json",
        @Query("titles") titles: String,
        @Query("prop") prop: String = "imageinfo",
        @Query("iiprop") iiProp: String = "url|size|mime|extmetadata",
        @Query("iiurlwidth") thumbWidth: Int = 720,
    ): WikimediaResponse
}

@JsonClass(generateAdapter = true)
data class WikimediaResponse(
    val query: WikimediaQueryBlock? = null,
    @Json(name = "continue") val continueBlock: WikimediaContinue? = null,
)

@JsonClass(generateAdapter = true)
data class WikimediaQueryBlock(
    val pages: Map<String, WikimediaPageDto>? = null,
)

@JsonClass(generateAdapter = true)
data class WikimediaContinue(
    val gsroffset: Int? = null,
)

@JsonClass(generateAdapter = true)
data class WikimediaPageDto(
    val pageid: Long = 0L,
    val title: String = "",
    val imageinfo: List<WikimediaImageInfoDto>? = null,
)

@JsonClass(generateAdapter = true)
data class WikimediaImageInfoDto(
    val url: String? = null,
    val thumburl: String? = null,
    val descriptionurl: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val size: Long? = null,
    val mime: String? = null,
    val extmetadata: Map<String, WikimediaMetaValue>? = null,
)

@JsonClass(generateAdapter = true)
data class WikimediaMetaValue(
    val value: String? = null,
)

class WikimediaProvider(
    private val api: WikimediaApi,
) : WallpaperProvider {
    override val providerId: String = "wikimedia"
    override val displayName: String = "Wikimedia Commons"
    override val supportsVideo: Boolean = true
    override val requiresApiKey: Boolean = false
    override val isConfigured: Boolean = true

    override suspend fun search(query: WallpaperQuery): ProviderPage<Wallpaper> {
        val term = query.text.trim().ifEmpty { "mountain landscape" }
        val fileTypeFilter = when (query.mediaType) {
            MediaType.VIDEO -> "filetype:video"
            MediaType.IMAGE -> "filetype:bitmap"
            null -> "filetype:bitmap"
        }
        val offset = (query.page - 1).coerceAtLeast(0) * query.pageSize
        val response = api.searchMedia(
            search = "$term $fileTypeFilter",
            limit = query.pageSize.coerceIn(1, 20),
            offset = offset,
        )
        val normalized = withContext(Dispatchers.Default) {
            val pages = response.query?.pages?.values.orEmpty()
            pages.mapNotNull { it.toDomain(query.categoryId) }
        }
        return ProviderPage(
            items = normalized,
            page = query.page,
            hasMore = response.continueBlock?.gsroffset != null,
            providerId = providerId,
        )
    }

    override suspend fun getDetails(providerItemId: String): Wallpaper? {
        val res = runCatchingCancellable { api.getByTitle(titles = providerItemId) }.getOrNull() ?: return null
        return withContext(Dispatchers.Default) {
            res.query?.pages?.values?.firstOrNull()?.toDomain(null)
        }
    }

    private fun WikimediaPageDto.toDomain(categoryId: String?): Wallpaper? {
        val info = imageinfo?.firstOrNull() ?: return null
        val mime = info.mime?.lowercase().orEmpty()
        val isVideo = mime.startsWith("video/")
        val isSupportedImage = mime in setOf("image/jpeg", "image/png", "image/webp")
        if (!isVideo && !isSupportedImage) return null

        val rawUrl = LicensePolicy.normalizeMediaUrl(info.url) ?: return null
        val thumb = LicensePolicy.normalizeMediaUrl(info.thumburl)
            ?: if (isVideo) "" else rawUrl
        val meta = info.extmetadata.orEmpty()
        val licenseShort = LicensePolicy.stripHtml(meta["LicenseShortName"]?.value)
        val licenseUrl = LicensePolicy.stripHtml(meta["LicenseUrl"]?.value)
        val usageTerms = LicensePolicy.stripHtml(meta["UsageTerms"]?.value)
        val artist = LicensePolicy.stripHtml(meta["Artist"]?.value).ifBlank { "Wikimedia Contributor" }
        val description = LicensePolicy.stripHtml(meta["ImageDescription"]?.value)
        val cleanTitle = LicensePolicy.stripHtml(meta["ObjectName"]?.value)
            .ifBlank { title.removePrefix("File:").substringBeforeLast(".").replace("_", " ") }

        val evaluated = LicensePolicy.evaluate(
            rawSlug = licenseShort,
            rawName = licenseShort.ifBlank { usageTerms },
            rawUrl = licenseUrl,
            creator = artist,
            title = cleanTitle,
            rightsStatement = usageTerms.ifBlank { LicensePolicy.stripHtml(meta["Credit"]?.value) },
        ) ?: return null

        val w = info.width ?: 0
        val h = info.height ?: 0
        return Wallpaper(
            id = "wikimedia:$pageid",
            providerId = providerId,
            providerItemId = title,
            mediaType = if (isVideo) MediaType.VIDEO else MediaType.IMAGE,
            title = cleanTitle,
            description = description.take(400),
            creator = artist.take(120),
            tags = cleanTitle.split(" ").filter { it.length > 3 }.take(6),
            categoryIds = listOfNotNull(categoryId),
            previewUri = if (isVideo) thumb.ifBlank { rawUrl } else thumb.ifBlank { rawUrl },
            thumbnailUri = thumb.ifBlank { rawUrl },
            downloadUri = rawUrl,
            sourcePageUri = info.descriptionurl?.takeIf { LicensePolicy.isSafeHttpUrl(it) }
                ?: "https://commons.wikimedia.org/wiki/${title.replace(" ", "_")}",
            license = evaluated,
            width = w,
            height = h,
            aspectRatio = if (h > 0) w.toFloat() / h.toFloat() else 0f,
            mimeType = mime,
            fileSizeBytes = info.size ?: 0L,
            orientation = orientationFromSize(w, h),
        )
    }
}
