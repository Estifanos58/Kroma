package com.example.platform.media

import java.io.File
import java.io.FileInputStream
import java.util.Locale

/**
 * Result of inspecting the leading magic bytes of an image or video file.
 */
data class DetectedMediaSignature(
    val mimeType: String,
    val extension: String,
    val isVideo: Boolean,
)

/**
 * Lightweight magic-byte signature validator for JPEG, PNG, WebP, MP4, and WebM.
 * Rejects empty, truncated, HTML error pages, or unknown/unsupported binary payloads
 * instead of blindly trusting HTTP Content-Type or filename extensions.
 */
object MediaSignatureValidator {
    private const val HEADER_BYTES_TO_READ = 32

    private val ALLOWED_IMAGE_MIMES = setOf("image/jpeg", "image/png", "image/webp")
    private val ALLOWED_VIDEO_MIMES = setOf("video/mp4", "video/webm")

    fun normalizeMime(rawMime: String?): String = when (val m = rawMime?.substringBefore(';')?.trim()?.lowercase(Locale.US).orEmpty()) {
        "image/jpg" -> "image/jpeg"
        else -> m
    }

    fun isSupportedMime(rawMime: String?): Boolean {
        val norm = normalizeMime(rawMime)
        return norm in ALLOWED_IMAGE_MIMES || norm in ALLOWED_VIDEO_MIMES
    }

    fun detectFromBytes(header: ByteArray, length: Int = header.size): DetectedMediaSignature? {
        if (length < 4) return null

        // JPEG: FF D8 FF
        if (length >= 3 &&
            (header[0].toInt() and 0xFF) == 0xFF &&
            (header[1].toInt() and 0xFF) == 0xD8 &&
            (header[2].toInt() and 0xFF) == 0xFF
        ) {
            return DetectedMediaSignature(mimeType = "image/jpeg", extension = "jpg", isVideo = false)
        }

        // PNG: 89 50 4E 47 0D 0A 1A 0A
        if (length >= 8 &&
            (header[0].toInt() and 0xFF) == 0x89 &&
            header[1] == 0x50.toByte() &&
            header[2] == 0x4E.toByte() &&
            header[3] == 0x47.toByte() &&
            header[4] == 0x0D.toByte() &&
            header[5] == 0x0A.toByte() &&
            header[6] == 0x1A.toByte() &&
            header[7] == 0x0A.toByte()
        ) {
            return DetectedMediaSignature(mimeType = "image/png", extension = "png", isVideo = false)
        }

        // WebP: "RIFF" ???? "WEBP"
        if (length >= 12 &&
            header[0] == 'R'.code.toByte() &&
            header[1] == 'I'.code.toByte() &&
            header[2] == 'F'.code.toByte() &&
            header[3] == 'F'.code.toByte() &&
            header[8] == 'W'.code.toByte() &&
            header[9] == 'E'.code.toByte() &&
            header[10] == 'B'.code.toByte() &&
            header[11] == 'P'.code.toByte()
        ) {
            return DetectedMediaSignature(mimeType = "image/webp", extension = "webp", isVideo = false)
        }

        // WebM / Matroska EBML: 1A 45 DF A3
        if (length >= 4 &&
            (header[0].toInt() and 0xFF) == 0x1A &&
            (header[1].toInt() and 0xFF) == 0x45 &&
            (header[2].toInt() and 0xFF) == 0xDF &&
            (header[3].toInt() and 0xFF) == 0xA3
        ) {
            return DetectedMediaSignature(mimeType = "video/webm", extension = "webm", isVideo = true)
        }

        // MP4 / ISO Base Media: bytes 4..7 == "ftyp"
        if (length >= 8 &&
            header[4] == 'f'.code.toByte() &&
            header[5] == 't'.code.toByte() &&
            header[6] == 'y'.code.toByte() &&
            header[7] == 'p'.code.toByte()
        ) {
            return DetectedMediaSignature(mimeType = "video/mp4", extension = "mp4", isVideo = true)
        }

        return null
    }

    fun detectFromFile(file: File): DetectedMediaSignature? {
        if (!file.exists() || !file.isFile || file.length() < 4L) return null
        return runCatching {
            FileInputStream(file).use { input ->
                val buf = ByteArray(HEADER_BYTES_TO_READ)
                val read = input.read(buf)
                if (read <= 0) null else detectFromBytes(buf, read)
            }
        }.getOrNull()
    }

    /**
     * Validates that [file] matches a supported image/video signature and aligns with [expectedVideo]
     * (and optionally [declaredMime] when known and supported).
     */
    fun validateFile(
        file: File,
        expectedVideo: Boolean,
        declaredMime: String? = null,
    ): Result<DetectedMediaSignature> {
        val detected = detectFromFile(file)
            ?: return Result.failure(IllegalArgumentException("Unsupported or corrupted media file signature."))
        if (detected.isVideo != expectedVideo) {
            val expectedKind = if (expectedVideo) "video" else "image"
            return Result.failure(IllegalArgumentException("File content (${detected.mimeType}) does not match expected $expectedKind type."))
        }
        val normDeclared = normalizeMime(declaredMime)
        if (normDeclared.isNotEmpty() && !isSupportedMime(normDeclared)) {
            return Result.failure(IllegalArgumentException("Unsupported MIME type: $normDeclared"))
        }
        return Result.success(detected)
    }
}
