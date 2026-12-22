package com.example.data.repository

import com.example.domain.model.CommunityPost
import com.example.domain.model.MediaType
import com.example.domain.model.ModerationStatus
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Public auth state intentionally excludes raw access/refresh tokens so credentials
 * never leak to UI layers, state dumps, or Compose logs.
 */
data class CommunityAuthState(
    val isSignedIn: Boolean = false,
    val userId: String? = null,
    val email: String? = null,
    val displayName: String? = null,
    val role: String = "user",
) {
    val isModerator: Boolean get() = role == "moderator" || role == "admin"
}

data class PublishRequest(
    val file: File,
    val mimeType: String,
    val title: String,
    val description: String,
    val categoryId: String,
    val tags: List<String> = emptyList(),
    val width: Int = 0,
    val height: Int = 0,
    val durationMs: Long = 0L,
    val licenseName: String = "Creator License",
    val attributionText: String = "",
    val rightsAccepted: Boolean = false,
    val termsAccepted: Boolean = false,
    val termsVersion: String = CURRENT_TERMS_VERSION,
    val posterFile: File? = null,
    val posterMimeType: String = "image/jpeg",
) {
    companion object {
        const val CURRENT_TERMS_VERSION = "1.0"
    }
}

private val FRACTIONAL_SECONDS_REGEX = Regex("\\.\\d+(?=(Z|[+-]\\d\\d:\\d\\d)$)")
private val ISO_PATTERNS = listOf("yyyy-MM-dd'T'HH:mm:ssX", "yyyy-MM-dd'T'HH:mm:ss'Z'", "yyyy-MM-dd'T'HH:mm:ss")

internal fun extractCommunityError(rawJson: String, fallback: String): String {
    return runCatching { JSONObject(rawJson).optString("error") }.getOrNull()
        ?.takeIf { it.isNotBlank() } ?: fallback
}

internal fun JSONObject.toCommunityPost(): CommunityPost {
    val statusStr = optString("moderation_status", "APPROVED")
    val status = runCatching { ModerationStatus.valueOf(statusStr) }.getOrDefault(ModerationStatus.PENDING_REVIEW)
    val createdRaw = optString("created_at", "")
    val createdMs = parseIsoTimestampMs(createdRaw) ?: System.currentTimeMillis()
    val tagsArr = optJSONArray("tags")
    val tags = if (tagsArr != null) {
        (0 until tagsArr.length()).mapNotNull { idx -> tagsArr.optString(idx).takeIf { it.isNotBlank() } }
    } else {
        emptyList()
    }
    return CommunityPost(
        id = optString("id"),
        ownerId = optString("owner_id"),
        ownerName = optString("owner_name", "Creator"),
        title = optString("title"),
        description = optString("description"),
        categoryId = optString("category_id"),
        tags = tags,
        mediaType = if (optString("media_type") == "VIDEO") MediaType.VIDEO else MediaType.IMAGE,
        previewUrl = optString("preview_url"),
        moderationStatus = status,
        visibility = optString("visibility", "public"),
        likesCount = optInt("likes_count", 0),
        createdAt = createdMs,
        rightsDeclarationAccepted = true,
        licenseName = optString("license_name", "Creator License"),
    )
}

internal fun parseIsoTimestampMs(raw: String): Long? {
    if (raw.isBlank()) return null
    val trimmed = raw.trim().replace(FRACTIONAL_SECONDS_REGEX, "")
    for (pattern in ISO_PATTERNS) {
        val parsed = runCatching {
            SimpleDateFormat(pattern, Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }.parse(trimmed)?.time
        }.getOrNull()
        if (parsed != null) return parsed
    }
    return null
}
