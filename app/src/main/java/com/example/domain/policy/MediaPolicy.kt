package com.example.domain.policy

import com.example.domain.model.MediaType
import com.example.domain.model.UploadQuotaStatus

/**
 * Central policy & validation rules for personal imports, video wallpapers, and optional community uploads.
 * Defaults match Master Plan Sections 2.4, 4.3, and 7.3.
 */
object MediaPolicy {
    const val DEFAULT_MAX_IMAGE_BYTES = 20L * 1024L * 1024L // 20 MB
    const val DEFAULT_MAX_VIDEO_BYTES = 100L * 1024L * 1024L // 100 MB
    const val DEFAULT_MAX_VIDEO_DURATION_MS = 60_000L // 60 seconds
    const val DEFAULT_MAX_IMAGE_DIMENSION = 12_000 // Protect against decompression bombs
    const val DEFAULT_MAX_VIDEO_HEIGHT = 1080
    const val DEFAULT_DAILY_UPLOAD_LIMIT = 5
    const val DEFAULT_STORAGE_THRESHOLD_GB = 8.0

    val ALLOWED_IMAGE_MIME_TYPES = setOf(
        "image/jpeg",
        "image/jpg",
        "image/png",
        "image/webp",
    )

    val ALLOWED_VIDEO_MIME_TYPES = setOf(
        "video/mp4",
        "video/webm",
    )

    data class ValidationResult(
        val isValid: Boolean,
        val errorMessage: String? = null,
        val warningMessage: String? = null,
    )

    fun validateImport(
        mediaType: MediaType,
        mimeType: String?,
        sizeBytes: Long,
        width: Int = 0,
        height: Int = 0,
        durationMs: Long = 0L,
    ): ValidationResult {
        val normalizedMime = mimeType?.lowercase()?.trim().orEmpty()
        if (mediaType == MediaType.IMAGE) {
            if (normalizedMime.isNotEmpty() && normalizedMime !in ALLOWED_IMAGE_MIME_TYPES) {
                return ValidationResult(false, "Unsupported image format ($normalizedMime). Allowed: JPEG, PNG, WebP.")
            }
            if (sizeBytes > DEFAULT_MAX_IMAGE_BYTES * 2) {
                return ValidationResult(false, "Image exceeds local safety limit of 40 MB.")
            }
            if (width > DEFAULT_MAX_IMAGE_DIMENSION || height > DEFAULT_MAX_IMAGE_DIMENSION) {
                return ValidationResult(false, "Image dimensions exceed safe decoding bounds (${DEFAULT_MAX_IMAGE_DIMENSION}px).")
            }
            return ValidationResult(true)
        } else {
            if (normalizedMime.isNotEmpty() && normalizedMime !in ALLOWED_VIDEO_MIME_TYPES) {
                return ValidationResult(false, "Unsupported video format ($normalizedMime). Prefer MP4/H.264.")
            }
            if (sizeBytes > DEFAULT_MAX_VIDEO_BYTES) {
                return ValidationResult(false, "Video exceeds the 100 MB policy limit.")
            }
            val warning = when {
                durationMs > DEFAULT_MAX_VIDEO_DURATION_MS -> "Video is longer than 60s. Trim to ≤60s for optimal battery life."
                maxOf(width, height) > 1920 -> "Video exceeds 1080p. Some devices may fall back to a static poster."
                else -> null
            }
            return ValidationResult(true, warningMessage = warning)
        }
    }

    fun validateCommunityUpload(
        mediaType: MediaType,
        mimeType: String?,
        sizeBytes: Long,
        width: Int,
        height: Int,
        durationMs: Long,
        title: String,
        termsAccepted: Boolean,
        rightsDeclared: Boolean,
        quota: UploadQuotaStatus,
    ): ValidationResult {
        if (!quota.isEnabled) {
            return ValidationResult(false, "Community publishing is currently paused or not configured.")
        }
        if (!termsAccepted) {
            return ValidationResult(false, "Accept the Terms of Use & Upload Policy before publishing.")
        }
        if (!rightsDeclared) {
            return ValidationResult(false, "Confirm that you own or have permission to share this work.")
        }
        if (title.trim().length < 3) {
            return ValidationResult(false, "Enter a title of at least 3 characters.")
        }
        if (quota.uploadsUsedToday >= quota.dailyUploadLimit) {
            return ValidationResult(false, "Daily limit reached (${quota.dailyUploadLimit} uploads/day).")
        }
        val normalizedMime = mimeType?.lowercase()?.trim().orEmpty()
        return if (mediaType == MediaType.IMAGE) {
            if (normalizedMime !in ALLOWED_IMAGE_MIME_TYPES) {
                ValidationResult(false, "Only JPEG, PNG, and WebP images are accepted.")
            } else if (sizeBytes <= 0L || sizeBytes > quota.maxImageMb * 1024L * 1024L) {
                ValidationResult(false, "Image must be under ${quota.maxImageMb} MB.")
            } else if (width > DEFAULT_MAX_IMAGE_DIMENSION || height > DEFAULT_MAX_IMAGE_DIMENSION) {
                ValidationResult(false, "Image dimensions exceed the maximum allowed bounds.")
            } else {
                ValidationResult(true)
            }
        } else {
            if (normalizedMime !in ALLOWED_VIDEO_MIME_TYPES) {
                ValidationResult(false, "Only MP4 and WebM videos are accepted.")
            } else if (sizeBytes <= 0L || sizeBytes > quota.maxVideoMb * 1024L * 1024L) {
                ValidationResult(false, "Video must be under ${quota.maxVideoMb} MB.")
            } else if (durationMs > quota.maxVideoDurationSec * 1000L) {
                ValidationResult(false, "Video must be ${quota.maxVideoDurationSec} seconds or shorter.")
            } else {
                ValidationResult(true)
            }
        }
    }
}
