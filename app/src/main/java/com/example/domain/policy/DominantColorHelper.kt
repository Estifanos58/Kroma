package com.example.domain.policy

import kotlin.math.max
import kotlin.math.min

/**
 * Curated dominant-color discovery buckets used for offline/local & cached wallpaper filtering.
 */
enum class DominantColorBucket(
    val key: String,
    val label: String,
    val swatchHex: Long,
    val searchTerms: String,
) {
    OBSIDIAN("obsidian", "Black / OLED", 0xFF0A0A0F, "obsidian black dark minimalist amoled"),
    SILVER("silver", "Silver / Light", 0xFFE2E8F0, "minimal white silver mist monochrome"),
    EMERALD("emerald", "Emerald / Teal", 0xFF10B981, "emerald teal green forest aurora"),
    OCEAN("ocean", "Ocean Blue", 0xFF38BDF8, "deep blue ocean nebula twilight"),
    VIOLET("violet", "Violet", 0xFF8B5CF6, "violet purple lavender galaxy night"),
    CRIMSON("crimson", "Crimson", 0xFFEF4444, "crimson red sunset magma mars"),
    AMBER("amber", "Amber / Gold", 0xFFF59E0B, "amber gold desert sunset warm"),
    ;

    companion object {
        fun fromKey(key: String?): DominantColorBucket? =
            entries.firstOrNull { it.key.equals(key?.trim(), ignoreCase = true) }
    }
}

object DominantColorHelper {

    fun parseRgb(hexColor: String?): Triple<Int, Int, Int>? {
        if (hexColor.isNullOrBlank()) return null
        val cleaned = hexColor.trim().removePrefix("#")
        val (rHex, gHex, bHex) = when (cleaned.length) {
            3 -> Triple(
                "${cleaned[0]}${cleaned[0]}",
                "${cleaned[1]}${cleaned[1]}",
                "${cleaned[2]}${cleaned[2]}",
            )
            6 -> Triple(cleaned.substring(0, 2), cleaned.substring(2, 4), cleaned.substring(4, 6))
            8 -> Triple(cleaned.substring(2, 4), cleaned.substring(4, 6), cleaned.substring(6, 8))
            else -> return null
        }
        val r = rHex.toIntOrNull(16) ?: return null
        val g = gHex.toIntOrNull(16) ?: return null
        val b = bHex.toIntOrNull(16) ?: return null
        return Triple(r, g, b)
    }

    fun rgbToHex(r: Int, g: Int, b: Int): String {
        return "#%02X%02X%02X".format(
            r.coerceIn(0, 255),
            g.coerceIn(0, 255),
            b.coerceIn(0, 255),
        )
    }

    fun classifyBucket(hexColor: String?): DominantColorBucket? {
        val (r, g, b) = parseRgb(hexColor) ?: return null
        val rf = r / 255f
        val gf = g / 255f
        val bf = b / 255f
        val cMax = max(rf, max(gf, bf))
        val cMin = min(rf, min(gf, bf))
        val delta = cMax - cMin
        val sat = if (cMax == 0f) 0f else delta / cMax
        val value = cMax

        if (value <= 0.22f) return DominantColorBucket.OBSIDIAN
        if (sat <= 0.14f) {
            return if (value >= 0.55f) DominantColorBucket.SILVER else DominantColorBucket.OBSIDIAN
        }

        val hue = when {
            delta == 0f -> 0f
            cMax == rf -> 60f * (((gf - bf) / delta) % 6f)
            cMax == gf -> 60f * (((bf - rf) / delta) + 2f)
            else -> 60f * (((rf - gf) / delta) + 4f)
        }.let { if (it < 0f) it + 360f else it }

        return when {
            hue < 22f || hue >= 330f -> DominantColorBucket.CRIMSON
            hue < 75f -> DominantColorBucket.AMBER
            hue < 185f -> DominantColorBucket.EMERALD
            hue < 255f -> DominantColorBucket.OCEAN
            else -> DominantColorBucket.VIOLET
        }
    }

    /**
     * Matches a wallpaper's [dominantColorHex] (or exact hex) against a query filter which may be
     * either a [DominantColorBucket.key] (e.g. "emerald") or an explicit hex string (e.g. "#112233").
     */
    fun matchesFilter(dominantColorHex: String?, filter: String?): Boolean {
        if (filter.isNullOrBlank()) return true
        val trimmed = filter.trim()
        val bucket = DominantColorBucket.fromKey(trimmed)
        if (bucket != null) {
            return classifyBucket(dominantColorHex) == bucket
        }
        return dominantColorHex?.equals(trimmed, ignoreCase = true) == true
    }

    /**
     * Same as [matchesFilter], but keeps items whose [dominantColorHex] is unknown/missing
     * (for example, fresh remote API results before local color extraction runs).
     */
    fun matchesFilterOrUnknown(dominantColorHex: String?, filter: String?): Boolean {
        if (filter.isNullOrBlank() || dominantColorHex.isNullOrBlank()) return true
        return matchesFilter(dominantColorHex, filter)
    }

    fun toSearchTerms(filter: String?): String? {
        if (filter.isNullOrBlank()) return null
        val trimmed = filter.trim()
        return DominantColorBucket.fromKey(trimmed)?.searchTerms
            ?: classifyBucket(trimmed)?.searchTerms
    }

    fun appendColorTermsToQuery(queryText: String, colorFilter: String?): String {
        val terms = toSearchTerms(colorFilter) ?: return queryText
        val trimmedQuery = queryText.trim()
        if (trimmedQuery.isEmpty()) return terms
        val existingTokens = trimmedQuery.lowercase().split(Regex("\\s+")).toSet()
        val additions = terms.split(' ').filter { it.lowercase() !in existingTokens }
        return if (additions.isEmpty()) trimmedQuery else "$trimmedQuery ${additions.joinToString(" ")}"
    }
}
