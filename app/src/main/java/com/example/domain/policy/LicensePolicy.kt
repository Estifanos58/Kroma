package com.example.domain.policy

import com.example.domain.model.LicenseInfo
import java.net.URI
import java.util.Locale

/**
 * Conservative license allow-list policy per Master Plan Section 3.3.
 * Allows: Public Domain / PDM, CC0, CC BY, CC BY-SA (with explicit attribution & ShareAlike tracking).
 * Excludes by default: CC BY-NC, CC BY-ND, unknown/missing/ambiguous licenses.
 */
object LicensePolicy {

    private val HTTP_SCHEME_REGEX = Regex("(?i)^http://")
    private val HTML_TAG_REGEX = Regex("<[^>]*>")
    private val WHITESPACE_REGEX = Regex("\\s+")

    val ALLOWED_LICENSE_SLUGS: Set<String> = setOf(
        "pdm", "pd", "publicdomain", "public domain", "public domain mark",
        "cc0", "cc-zero", "cc0 1.0",
        "by", "cc-by", "cc by",
        "by-sa", "cc-by-sa", "cc by-sa",
    )

    fun evaluate(
        rawSlug: String?,
        rawName: String? = null,
        rawUrl: String? = null,
        creator: String? = null,
        title: String? = null,
        rawAttribution: String? = null,
        rightsStatement: String? = null,
        forcePublicDomain: Boolean = false,
    ): LicenseInfo? {
        val normalized = listOfNotNull(rawSlug, rawName, rawUrl)
            .joinToString(" ")
            .lowercase(Locale.US)
            .trim()

        val safeUrl = rawUrl?.takeIf { isSafeHttpUrl(it) }.orEmpty()
        val safeCreator = creator?.takeIf { it.isNotBlank() }?.trim() ?: "Unknown creator"
        val safeTitle = title?.takeIf { it.isNotBlank() }?.trim() ?: "Untitled"

        if (forcePublicDomain && normalized.isEmpty()) {
            return LicenseInfo(
                licenseId = "pd",
                licenseName = "Public Domain (Review Third-Party Credits)",
                licenseUri = safeUrl.ifEmpty { "https://www.nasa.gov/nasa-brand-center/images-and-media/" },
                rightsStatement = rightsStatement?.ifBlank { "NASA media guidelines apply; verify credits and non-endorsement." }
                    ?: "NASA media guidelines apply; verify credits and non-endorsement.",
                attributionText = rawAttribution?.ifBlank { "Credit: $safeCreator — $safeTitle" }
                    ?: "Credit: $safeCreator — $safeTitle",
                isDownloadAllowed = true,
                isEditableAllowed = true,
                isRedistributionAllowed = true,
                isAttributionRequired = true,
                isShareAlike = false,
                isNoDerivatives = false,
            )
        }

        if (normalized.isEmpty()) return null

        // Reject Non-Commercial, No-Derivatives, In-Copyright, and uncertain rights statements strictly
        if (normalized.contains("by-nc") || normalized.contains("noncommercial") || normalized.contains("nc-") || normalized.contains("noc-nc")) {
            return null
        }
        if (normalized.contains("by-nd") || normalized.contains("noderiv") || normalized.contains("-nd")) {
            return null
        }
        if (normalized.contains("rightsstatements.org/vocab/inc") ||
            normalized.contains("rightsstatements.org/vocab/cne") ||
            normalized.contains("rightsstatements.org/vocab/und") ||
            normalized.contains("rightsstatements.org/vocab/noc-cr") ||
            normalized.contains("rightsstatements.org/vocab/noc-oklr")
        ) {
            return null
        }
        if (normalized.contains("all rights reserved") || normalized.contains("copyrighted") || normalized.contains("fair use")) {
            return null
        }

        val canonical = when {
            normalized.contains("cc0") ||
                normalized.contains("cc-zero") ||
                normalized.contains("publicdomain/zero/") -> CanonicalLicense(
                id = "cc0",
                name = "CC0 1.0 Public Domain",
                uri = safeUrl.ifEmpty { "https://creativecommons.org/publicdomain/zero/1.0/" },
                attributionRequired = false,
                shareAlike = false,
            )
            normalized.contains("public domain") ||
                normalized.contains("publicdomain/mark/") ||
                normalized.contains("pdm") ||
                normalized == "pd" ||
                normalized.contains("usgov") ||
                normalized.contains("us-gov") -> CanonicalLicense(
                id = "pdm",
                name = "Public Domain",
                uri = safeUrl.ifEmpty { "https://creativecommons.org/publicdomain/mark/1.0/" },
                attributionRequired = false,
                shareAlike = false,
            )
            normalized.contains("by-sa") ||
                normalized.contains("by sa") ||
                normalized.contains("/licenses/by-sa/") -> CanonicalLicense(
                id = "by-sa",
                name = rawName?.takeIf { it.isNotBlank() } ?: "CC BY-SA",
                uri = safeUrl.ifEmpty { "https://creativecommons.org/licenses/by-sa/4.0/" },
                attributionRequired = true,
                shareAlike = true,
            )
            normalized == "by" ||
                normalized.contains("cc-by") ||
                normalized.contains("cc by") ||
                normalized.contains("/licenses/by/") -> CanonicalLicense(
                id = "by",
                name = rawName?.takeIf { it.isNotBlank() } ?: "CC BY",
                uri = safeUrl.ifEmpty { "https://creativecommons.org/licenses/by/4.0/" },
                attributionRequired = true,
                shareAlike = false,
            )
            else -> return null
        }

        val attribution = rawAttribution?.takeIf { it.isNotBlank() }
            ?: if (canonical.attributionRequired) {
                "\"$safeTitle\" by $safeCreator (${canonical.name})"
            } else {
                "\"$safeTitle\" — ${canonical.name}"
            }

        return LicenseInfo(
            licenseId = canonical.id,
            licenseName = canonical.name,
            licenseUri = canonical.uri,
            rightsStatement = rightsStatement?.takeIf { it.isNotBlank() }
                ?: if (canonical.shareAlike) {
                    "Attribution & ShareAlike required when redistributing derivatives."
                } else if (canonical.attributionRequired) {
                    "Attribution required."
                } else {
                    "Free to use under Public Domain / CC0 terms."
                },
            attributionText = attribution,
            isDownloadAllowed = true,
            isEditableAllowed = true,
            isRedistributionAllowed = !canonical.shareAlike || true,
            isAttributionRequired = canonical.attributionRequired,
            isShareAlike = canonical.shareAlike,
            isNoDerivatives = false,
        )
    }

    fun isSafeHttpUrl(url: String): Boolean {
        return try {
            val uri = URI(url.trim())
            val scheme = uri.scheme?.lowercase(Locale.US)
            (scheme == "https" || scheme == "http") && !uri.host.isNullOrBlank()
        } catch (_: Exception) {
            false
        }
    }

    private val httpsUpgradableHosts = setOf(
        "upload.wikimedia.org",
        "commons.wikimedia.org",
        "images-assets.nasa.gov",
        "images-api.nasa.gov",
        "api.openverse.org",
        "api.europeana.eu",
        "www.europeana.eu",
        "ids.si.edu",
        "collections.si.edu",
        "live.staticflickr.com",
        "images.unsplash.com",
    )

    /**
     * Returns an Android-cleartext-safe media URL.
     * - Allows `https://` directly.
     * - Upgrades known HTTPS-capable open-media hosts from `http://` to `https://`.
     * - Allows loopback (`127.0.0.1` / `localhost`) for MockWebServer tests.
     * - Rejects other cleartext `http://` URLs that `usesCleartextTraffic="false"` blocks at runtime.
     */
    fun normalizeMediaUrl(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val trimmed = url.trim()
        return try {
            val uri = URI(trimmed)
            val scheme = uri.scheme?.lowercase(Locale.US) ?: return null
            val host = uri.host?.lowercase(Locale.US)?.takeIf { it.isNotBlank() } ?: return null
            when {
                scheme == "https" -> trimmed
                scheme == "http" && (host == "127.0.0.1" || host == "localhost" || host == "::1") -> trimmed
                scheme == "http" && httpsUpgradableHosts.any { host == it || host.endsWith(".$it") } -> {
                    trimmed.replaceFirst(HTTP_SCHEME_REGEX, "https://")
                }
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun stripHtml(input: String?): String {
        if (input.isNullOrBlank()) return ""
        return input
            .replace(HTML_TAG_REGEX, " ")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
    }

    private data class CanonicalLicense(
        val id: String,
        val name: String,
        val uri: String,
        val attributionRequired: Boolean,
        val shareAlike: Boolean,
    )
}
