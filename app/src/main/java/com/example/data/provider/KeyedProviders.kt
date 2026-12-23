package com.example.data.provider

import com.example.domain.model.MediaType
import com.example.domain.model.ProviderIssue
import com.example.domain.model.ProviderPage
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperQuery
import com.example.domain.policy.LicensePolicy
import com.squareup.moshi.JsonClass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Query

interface SmithsonianApi {
    @GET("openaccess/api/v1.0/search")
    suspend fun search(
        @Query("q") query: String,
        @Query("api_key") apiKey: String,
        @Query("rows") rows: Int = 20,
        @Query("start") start: Int = 0,
    ): SmithsonianResponse
}

@JsonClass(generateAdapter = true)
data class SmithsonianResponse(
    val response: SmithsonianBody? = null,
    val status: Int? = null,
    val error: SmithsonianError? = null,
)
@JsonClass(generateAdapter = true)
data class SmithsonianError(
    val code: String? = null,
    val message: String? = null,
)
@JsonClass(generateAdapter = true)
data class SmithsonianBody(val rows: List<SmithsonianRow> = emptyList(), val rowCount: Int = 0)
@JsonClass(generateAdapter = true)
data class SmithsonianRow(val id: String = "", val title: String = "", val content: SmithsonianContent? = null)
@JsonClass(generateAdapter = true)
data class SmithsonianContent(val descriptiveNonRepeating: SmithsonianDesc? = null)
@JsonClass(generateAdapter = true)
data class SmithsonianDesc(
    val record_link: String? = null,
    val data_source: String? = null,
    val online_media: SmithsonianOnlineMedia? = null,
)
@JsonClass(generateAdapter = true)
data class SmithsonianOnlineMedia(val media: List<SmithsonianMediaItem> = emptyList())
@JsonClass(generateAdapter = true)
data class SmithsonianMediaItem(
    val type: String? = null,
    val content: String? = null,
    val thumbnail: String? = null,
    val usage: SmithsonianUsage? = null,
)
@JsonClass(generateAdapter = true)
data class SmithsonianUsage(val access: String? = null)

class SmithsonianProvider(
    private val api: SmithsonianApi,
    private val apiKeyProvider: () -> String? = { null },
) : WallpaperProvider {
    constructor(api: SmithsonianApi, apiKey: String) : this(api, { apiKey })

    override val providerId: String = "smithsonian"
    override val displayName: String = "Smithsonian Open Access"
    override val supportsVideo: Boolean = false
    override val requiresApiKey: Boolean = true
    override val isConfigured: Boolean get() = currentApiKey().isNotBlank()

    private fun currentApiKey(): String = apiKeyProvider()?.trim().orEmpty()

    override suspend fun search(query: WallpaperQuery): ProviderPage<Wallpaper> {
        val apiKey = currentApiKey()
        if (apiKey.isBlank()) {
            return ProviderPage(
                emptyList(),
                query.page,
                false,
                providerId,
                errors = listOf(
                    ProviderIssue(
                        providerId,
                        "Add your optional Smithsonian key in Settings > Provider API Keys.",
                        isNotConfigured = true,
                    ),
                ),
            )
        }
        val start = (query.page - 1).coerceAtLeast(0) * query.pageSize
        val res = api.search(query = query.text.ifBlank { "painting" }, apiKey = apiKey, rows = query.pageSize, start = start)
        val upstreamError = res.error?.message?.takeIf { it.isNotBlank() }
        if (upstreamError != null) {
            return ProviderPage(
                items = emptyList(),
                page = query.page,
                hasMore = false,
                providerId = providerId,
                errors = listOf(
                    ProviderIssue(
                        providerId = providerId,
                        message = "Smithsonian: ${sanitizeErrorMessage(upstreamError, apiKey)}",
                    ),
                ),
            )
        }
        val rows = res.response?.rows.orEmpty()
        val items = withContext(Dispatchers.Default) {
            rows.mapNotNull { row ->
                val media = row.content?.descriptiveNonRepeating?.online_media?.media
                    ?.firstOrNull { it.usage?.access.equals("CC0", true) && it.type.equals("Images", true) }
                    ?: return@mapNotNull null
                val url = LicensePolicy.normalizeMediaUrl(media.content) ?: return@mapNotNull null
                val thumb = LicensePolicy.normalizeMediaUrl(media.thumbnail) ?: url
                val license = LicensePolicy.evaluate(
                    rawSlug = "cc0",
                    rawName = "CC0 1.0 Public Domain",
                    creator = row.content.descriptiveNonRepeating.data_source ?: "Smithsonian",
                    title = row.title,
                ) ?: return@mapNotNull null
                Wallpaper(
                    id = "smithsonian:${row.id}",
                    providerId = providerId,
                    providerItemId = row.id,
                    mediaType = MediaType.IMAGE,
                    title = row.title.ifBlank { "Smithsonian Collection Item" },
                    creator = row.content.descriptiveNonRepeating.data_source ?: "Smithsonian Open Access",
                    categoryIds = listOfNotNull(query.categoryId ?: "art"),
                    previewUri = url,
                    thumbnailUri = thumb,
                    downloadUri = url,
                    sourcePageUri = row.content.descriptiveNonRepeating.record_link?.takeIf { LicensePolicy.isSafeHttpUrl(it) }.orEmpty(),
                    license = license,
                )
            }
        }
        return ProviderPage(items, query.page, rows.size >= query.pageSize, providerId)
    }

    override suspend fun getDetails(providerItemId: String): Wallpaper? = null
}

interface EuropeanaApi {
    @GET("record/v2/search.json")
    suspend fun search(
        @Header("X-Api-Key") apiKey: String,
        @Query("query") query: String,
        @Query("reusability") reusability: String = "open",
        @Query("media") media: Boolean = true,
        @Query("rows") rows: Int = 20,
        @Query("start") start: Int = 1,
    ): EuropeanaResponse
}

@JsonClass(generateAdapter = true)
data class EuropeanaResponse(
    val success: Boolean? = null,
    val error: String? = null,
    val message: String? = null,
    val itemsCount: Int? = null,
    val items: List<EuropeanaItem> = emptyList(),
    val totalResults: Int = 0,
)
@JsonClass(generateAdapter = true)
data class EuropeanaItem(
    val id: String = "",
    val title: List<String>? = null,
    val dcCreator: List<String>? = null,
    val edmPreview: List<String>? = null,
    val edmIsShownBy: List<String>? = null,
    val guid: String? = null,
    val rights: List<String>? = null,
)

class EuropeanaProvider(
    private val api: EuropeanaApi,
    private val apiKeyProvider: () -> String? = { null },
) : WallpaperProvider {
    constructor(api: EuropeanaApi, apiKey: String) : this(api, { apiKey })

    override val providerId: String = "europeana"
    override val displayName: String = "Europeana"
    override val supportsVideo: Boolean = false
    override val requiresApiKey: Boolean = true
    override val isConfigured: Boolean get() = currentApiKey().isNotBlank()

    private fun currentApiKey(): String = apiKeyProvider()?.trim().orEmpty()

    override suspend fun search(query: WallpaperQuery): ProviderPage<Wallpaper> {
        val apiKey = currentApiKey()
        if (apiKey.isBlank()) {
            return ProviderPage(
                emptyList(),
                query.page,
                false,
                providerId,
                errors = listOf(
                    ProviderIssue(
                        providerId,
                        "Add your optional Europeana key in Settings > Provider API Keys.",
                        isNotConfigured = true,
                    ),
                ),
            )
        }
        val start = (query.page - 1).coerceAtLeast(0) * query.pageSize + 1
        val res = api.search(apiKey = apiKey, query = query.text.ifBlank { "architecture" }, rows = query.pageSize, start = start)
        if (res.success == false || !res.error.isNullOrBlank()) {
            val detail = listOfNotNull(res.error?.takeIf { it.isNotBlank() }, res.message?.takeIf { it.isNotBlank() })
                .joinToString(" — ")
                .ifBlank { "Request rejected by Europeana API." }
            return ProviderPage(
                items = emptyList(),
                page = query.page,
                hasMore = false,
                providerId = providerId,
                errors = listOf(
                    ProviderIssue(
                        providerId = providerId,
                        message = "Europeana: ${sanitizeErrorMessage(detail, apiKey)}",
                    ),
                ),
            )
        }
        val items = withContext(Dispatchers.Default) {
            res.items.mapNotNull { item ->
                val rightsEntries = item.rights.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }
                if (rightsEntries.isEmpty()) return@mapNotNull null
                val evaluated = rightsEntries.map { entry ->
                    LicensePolicy.evaluate(
                        rawSlug = entry,
                        rawName = null,
                        rawUrl = entry,
                        creator = item.dcCreator?.firstOrNull(),
                        title = item.title?.firstOrNull(),
                    )
                }
                // Conservatively exclude items if any rights entry is restricted/unverifiable.
                if (evaluated.any { it == null }) return@mapNotNull null
                val license = evaluated.firstOrNull() ?: return@mapNotNull null
                val preview = LicensePolicy.normalizeMediaUrl(item.edmPreview?.firstOrNull()) ?: return@mapNotNull null
                val original = LicensePolicy.normalizeMediaUrl(item.edmIsShownBy?.firstOrNull()) ?: preview
                Wallpaper(
                    id = "europeana:${item.id}",
                    providerId = providerId,
                    providerItemId = item.id,
                    mediaType = MediaType.IMAGE,
                    title = item.title?.firstOrNull().orEmpty().ifBlank { "Europeana Archive" },
                    creator = item.dcCreator?.firstOrNull().orEmpty().ifBlank { "Europeana Contributor" },
                    categoryIds = listOfNotNull(query.categoryId ?: "art"),
                    previewUri = original,
                    thumbnailUri = preview,
                    downloadUri = original,
                    sourcePageUri = item.guid?.takeIf { LicensePolicy.isSafeHttpUrl(it) }.orEmpty(),
                    license = license,
                )
            }
        }
        return ProviderPage(items, query.page, res.items.size >= query.pageSize, providerId)
    }

    override suspend fun getDetails(providerItemId: String): Wallpaper? = null
}

private val KEYED_WHITESPACE_REGEX = Regex("\\s+")

private fun sanitizeErrorMessage(raw: String, apiKey: String): String {
    val scrubbed = if (apiKey.isNotBlank()) raw.replace(apiKey, "[redacted]") else raw
    return scrubbed.replace(KEYED_WHITESPACE_REGEX, " ").trim().take(180)
}
