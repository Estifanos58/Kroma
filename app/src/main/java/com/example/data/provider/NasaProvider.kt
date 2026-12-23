package com.example.data.provider

import com.example.core.coroutines.runCatchingCancellable
import com.example.domain.model.LicenseInfo
import com.example.domain.model.MediaType
import com.example.domain.model.ProviderIssue
import com.example.domain.model.ProviderPage
import com.example.domain.model.Wallpaper
import com.example.domain.model.WallpaperOrientation
import com.example.domain.model.WallpaperQuery
import com.example.domain.policy.LicensePolicy
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query
import java.util.Locale

interface NasaApi {
    @GET("search")
    suspend fun search(
        @Query("q") query: String,
        @Query("media_type") mediaType: String = "image",
        @Query("page") page: Int = 1,
        @Query("page_size") pageSize: Int = 20,
    ): NasaSearchResponse

    @GET("asset/{nasa_id}")
    suspend fun getAssetManifest(@Path("nasa_id") nasaId: String): NasaAssetResponse
}

@JsonClass(generateAdapter = true)
data class NasaSearchResponse(val collection: NasaCollectionDto? = null)
@JsonClass(generateAdapter = true)
data class NasaCollectionDto(val items: List<NasaItemDto> = emptyList())
@JsonClass(generateAdapter = true)
data class NasaItemDto(
    val href: String? = null,
    val data: List<NasaDataDto> = emptyList(),
    val links: List<NasaLinkDto> = emptyList(),
)

@JsonClass(generateAdapter = true)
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

@JsonClass(generateAdapter = true)
data class NasaLinkDto(
    val href: String? = null,
    val rel: String? = null,
    val render: String? = null,
)

@JsonClass(generateAdapter = true)
data class NasaAssetResponse(val collection: NasaAssetCollection? = null)
@JsonClass(generateAdapter = true)
data class NasaAssetCollection(val items: List<NasaAssetItem> = emptyList())
@JsonClass(generateAdapter = true)
data class NasaAssetItem(val href: String = "")

/**
 * Conservative item-level NASA media rights evaluator.
 * NASA generally places NASA-created works in the public domain, EXCEPT for:
 * - Third-party copyrighted works, wire agencies, and "All rights reserved" credits.
 * - Non-commercial (NC), No-derivatives (ND), or APOD items.
 * - Partner/external agency credits (e.g., ESA, CSA, JAXA, STScI, ESO, SpaceX, etc.) which carry
 *   individual agency terms and must NOT be automatically treated as CC BY or Public Domain.
 * - Explicit "Credit:"/"Image Credit:"/"Photo Credit:" lines naming non-NASA sources, or
 *   uncertain/undetermined rights wording.
 * - NASA logos, meatball/worm marks, seals, emblems, and mission patches.
 */
object NasaRightsEvaluator {

    private val restrictedTerms = listOf(
        "©",
        "all rights reserved",
        "permission required",
        "copyrighted",
        "copyright ",
        "by-nc",
        "cc nc",
        "non-commercial",
        "noncommercial",
        "by-nd",
        "no derivatives",
        "noderiv",
        "getty",
        "shutterstock",
        "reuters",
        "associated press",
        "ap photo",
        "afp",
        "alamy",
        "istock",
        "used with permission",
        "courtesy of",
        "third-party",
        "third party copyright",
        "editorial use only",
        "apod",
        "astronomy picture of the day",
        "rights restricted",
        "rights undetermined",
        "rights unknown",
        "unknown copyright",
        "copyright status unknown",
        "license unknown",
        "unverified rights",
        "not public domain",
        "artist's impression courtesy",
        "press release photo by",
    )

    private val externalAgencyWordRegex = Regex(
        """\b(?:esa|jaxa|csa|stsci|eso|cnes|dlr|roscosmos|isro|ariane|spacex|boeing|lockheed|northrop|maxar|noao|nrao|uksa|asi|mit)\b""",
    )

    private val externalAgencyPhraseTerms = listOf(
        "european space agency",
        "canadian space agency",
        "european southern observatory",
        "blue origin",
        "united launch alliance",
        "planet labs",
        "university of ",
        "harvard-smithsonian",
        "national optical",
        "alma (",
    )

    private val externalAgencyUlaRegex = Regex("""\bula\b""")

    private val logoOrInsigniaTerms = listOf(
        "nasa logo",
        "nasa meatball",
        "nasa worm",
        "insignia",
        "mission patch",
        "official seal",
        "emblem",
    )

    private val explicitCreditRegex = Regex("""(?:image|photo|video|picture)?\s*credit\s*:\s*([^\n.;]{2,80})""")

    fun evaluate(meta: NasaDataDto, creator: String): LicenseInfo? {
        val cleanDescription = LicensePolicy.stripHtml(meta.description)
        val combinedText = listOfNotNull(
            meta.title,
            cleanDescription,
            meta.photographer,
            meta.secondaryCreator,
            meta.center,
            meta.keywords?.joinToString(" "),
        ).joinToString(" ").lowercase(Locale.US)

        // Exclude explicit third-party copyright, wire-service, NC, ND, or uncertain-rights notices
        if (restrictedTerms.any { combinedText.contains(it) }) {
            return null
        }

        // Exclude identifiable NASA insignia / logos
        if (logoOrInsigniaTerms.any { combinedText.contains(it) }) {
            return null
        }

        // Conservatively exclude partner/external agency credits instead of assuming CC BY permission
        if (externalAgencyWordRegex.containsMatchIn(combinedText) ||
            externalAgencyUlaRegex.containsMatchIn(combinedText) ||
            externalAgencyPhraseTerms.any { combinedText.contains(it) }
        ) {
            return null
        }

        // Reject explicit non-NASA secondary creator credits as uncertain ownership
        val secondary = meta.secondaryCreator?.trim()?.lowercase(Locale.US).orEmpty()
        if (secondary.isNotEmpty() &&
            !secondary.startsWith("nasa") &&
            !secondary.startsWith("jpl") &&
            !secondary.contains("nasa/")
        ) {
            return null
        }

        // Exclude explicit creator/credit lines that do not clearly originate from NASA
        val creditMatches = explicitCreditRegex.findAll(combinedText).toList()
        val hasExplicitNasaCredit = creditMatches.isNotEmpty() && creditMatches.all { match ->
            val value = match.groupValues[1].trim()
            value.startsWith("nasa") || value.startsWith("jpl-caltech")
        }
        if (creditMatches.any { match ->
                val value = match.groupValues[1].trim()
                !value.startsWith("nasa") && !value.startsWith("jpl-caltech")
            }
        ) {
            return null
        }

        val hasExplicitPublicDomainNotice = combinedText.contains("public domain") ||
            combinedText.contains("u.s. government work") ||
            combinedText.contains("us government work") ||
            combinedText.contains("cc0")

        // Do NOT grant Public Domain from center or "nasa " presence heuristics alone.
        // Require either an explicit NASA/JPL-Caltech credit line or an explicit public-domain notice
        // accompanied by a NASA creator/center identifier.
        val normalizedCreator = creator.lowercase(Locale.US).trim()
        val hasNasaIdentity = normalizedCreator.startsWith("nasa") || !meta.center.isNullOrBlank()
        if (!hasExplicitNasaCredit && !(hasExplicitPublicDomainNotice && hasNasaIdentity)) {
            return null
        }

        val safeTitle = meta.title?.takeIf { it.isNotBlank() }?.trim() ?: meta.nasaId
        val attribution = "Credit: $creator — \"$safeTitle\" (NASA Image & Video Library)"

        return LicenseInfo(
            licenseId = "pdm",
            licenseName = "NASA Public Domain",
            licenseUri = "https://www.nasa.gov/nasa-brand-center/images-and-media/",
            rightsStatement = "Item includes an explicit NASA credit or public-domain notice with no detected third-party or partner restrictions. Non-endorsement rules apply; verify source page before commercial redistribution.",
            attributionText = attribution,
            isDownloadAllowed = true,
            isEditableAllowed = true,
            isRedistributionAllowed = true,
            isAttributionRequired = true,
            isShareAlike = false,
            isNoDerivatives = false,
        )
    }
}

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
        val requestedPageSize = query.pageSize.coerceIn(1, 100)
        val response = api.search(
            query = term,
            mediaType = typeParam,
            page = query.page,
            pageSize = requestedPageSize,
        )
        val items = response.collection?.items.orEmpty()
        val (normalized, excludedCount) = withContext(Dispatchers.Default) {
            val sliced = items.take(requestedPageSize)
            val mapped = sliced.mapNotNull { it.toDomain(query.categoryId) }
            mapped to (sliced.size - mapped.size)
        }
        return ProviderPage(
            items = normalized,
            page = query.page,
            hasMore = items.size >= requestedPageSize,
            providerId = providerId,
            errors = if (excludedCount > 0 && normalized.isEmpty()) {
                listOf(ProviderIssue(providerId, "Excluded $excludedCount NASA item(s) due to third-party credits or insignia restrictions."))
            } else {
                emptyList()
            },
        )
    }

    override suspend fun getDetails(providerItemId: String): Wallpaper? {
        val searchRes = runCatchingCancellable { api.search(query = providerItemId, mediaType = "image,video", page = 1) }.getOrNull()
        val base = withContext(Dispatchers.Default) {
            val item = searchRes?.collection?.items?.firstOrNull { it.data.firstOrNull()?.nasaId == providerItemId }
                ?: return@withContext null
            item.toDomain(null)
        } ?: return null
        val manifestUrls = runCatchingCancellable { api.getAssetManifest(providerItemId).collection?.items?.map { it.href }.orEmpty() }
            .getOrDefault(emptyList())
            .mapNotNull { LicensePolicy.normalizeMediaUrl(it) }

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
        val thumb = LicensePolicy.normalizeMediaUrl(links.firstOrNull { it.rel == "preview" }?.href)
            ?: LicensePolicy.normalizeMediaUrl(links.firstOrNull()?.href)
            ?: return null

        val creator = meta.photographer?.takeIf { it.isNotBlank() }
            ?: meta.secondaryCreator?.takeIf { it.isNotBlank() }
            ?: meta.center?.takeIf { it.isNotBlank() }?.let { "NASA/$it" }
            ?: "NASA"

        val license = NasaRightsEvaluator.evaluate(meta, creator) ?: return null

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
            downloadUri = if (isVideo) null else thumb, // Video & high-res image manifest resolved in getDetails()
            sourcePageUri = "https://images.nasa.gov/details/$nasaId",
            license = license,
            mimeType = if (isVideo) "video/mp4" else "image/jpeg",
            orientation = WallpaperOrientation.LANDSCAPE,
        )
    }
}
