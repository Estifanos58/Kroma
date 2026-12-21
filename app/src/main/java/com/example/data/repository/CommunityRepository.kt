package com.example.data.repository

import com.example.BuildConfig
import com.example.core.database.BlockedUserEntity
import com.example.core.database.ModerationDao
import com.example.core.database.ReportEntity
import com.example.data.local.toDomain
import com.example.domain.model.CommunityPost
import com.example.domain.model.MediaType
import com.example.domain.model.ModerationStatus
import com.example.domain.model.ReportEntry
import com.example.domain.model.UploadQuotaStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import okio.source
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

data class CommunityAuthState(
    val isSignedIn: Boolean = false,
    val userId: String? = null,
    val email: String? = null,
    val displayName: String? = null,
    val role: String = "user",
    val accessToken: String? = null,
    val refreshToken: String? = null,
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
)

/**
 * Optional community publishing, auth, R2 upload, reporting, blocking, and moderation repository.
 * Tokens are held strictly in memory (never logged or written to plaintext prefs).
 * When SUPABASE_URL / COMMUNITY_WORKER_URL are unconfigured, local block/report persistence
 * continues working cleanly without breaking offline use.
 */
class CommunityRepository(
    private val httpClient: OkHttpClient,
    private val moderationDao: ModerationDao,
    private val workerBaseUrlOverride: String? = null,
    private val supabaseUrlOverride: String? = null,
    private val supabaseAnonKeyOverride: String? = null,
    private val uploadsEnabledOverride: Boolean? = null,
) {
    private val workerBaseUrl: String
        get() = (workerBaseUrlOverride ?: BuildConfig.COMMUNITY_WORKER_URL).trim().trimEnd('/')

    private val supabaseUrl: String
        get() = (supabaseUrlOverride ?: BuildConfig.SUPABASE_URL).trim().trimEnd('/')

    private val supabaseAnonKey: String
        get() = (supabaseAnonKeyOverride ?: BuildConfig.SUPABASE_ANON_KEY).trim()

    val isBackendConfigured: Boolean
        get() = workerBaseUrl.isNotBlank() &&
            supabaseUrl.isNotBlank() &&
            supabaseAnonKey.isNotBlank()

    val isUploadsEnabled: Boolean
        get() = isBackendConfigured && (uploadsEnabledOverride ?: BuildConfig.COMMUNITY_UPLOADS_ENABLED)

    private val _authState = MutableStateFlow(CommunityAuthState())
    val authState: StateFlow<CommunityAuthState> = _authState.asStateFlow()

    private val _quotaState = MutableStateFlow(defaultQuota())
    val quotaState: StateFlow<UploadQuotaStatus> = _quotaState.asStateFlow()

    val blockedUsers: Flow<List<BlockedUserEntity>> = moderationDao.observeBlockedUsers()
    val reports: Flow<List<ReportEntry>> = moderationDao.observeReports().map { list -> list.map { it.toDomain() } }

    fun getQuotaStatus(): UploadQuotaStatus = _quotaState.value

    private fun defaultQuota() = UploadQuotaStatus(
        maxImageMb = 20,
        maxVideoMb = 100,
        maxVideoDurationSec = 60,
        dailyUploadLimit = 5,
        uploadsUsedToday = 0,
        projectStorageThresholdGb = 8.0,
        projectStorageLimitGb = 10.0,
        isEnabled = isUploadsEnabled,
    )

    suspend fun refreshBackendStatus(): Result<UploadQuotaStatus> = withContext(Dispatchers.IO) {
        if (!isBackendConfigured) return@withContext Result.success(defaultQuota())
        val req = Request.Builder().url("$workerBaseUrl/api/status").get().build()
        runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Status check failed (HTTP ${resp.code})")
                val obj = JSONObject(resp.body?.string().orEmpty())
                val updated = _quotaState.value.copy(
                    maxImageMb = obj.optInt("maxImageMb", 20),
                    maxVideoMb = obj.optInt("maxVideoMb", 100),
                    dailyUploadLimit = obj.optInt("dailyUploadLimit", 5),
                    projectStorageThresholdGb = obj.optDouble("storageThresholdGb", 8.0),
                    isEnabled = obj.optBoolean("communityUploadsEnabled", false),
                )
                _quotaState.value = updated
                updated
            }
        }
    }

    suspend fun signInWithEmail(email: String, password: String): Result<CommunityAuthState> =
        withContext(Dispatchers.IO) {
            if (!isBackendConfigured) {
                return@withContext Result.failure(IllegalStateException("Community backend is not configured."))
            }
            val cleanEmail = email.trim()
            if (!cleanEmail.contains("@") || password.length < 6) {
                return@withContext Result.failure(IllegalArgumentException("Enter a valid email and password (6+ characters)."))
            }
            val body = JSONObject()
                .put("email", cleanEmail)
                .put("password", password)
                .toString()
                .toRequestBody("application/json".toMediaType())
            val req = Request.Builder()
                .url("$supabaseUrl/auth/v1/token?grant_type=password")
                .header("apikey", supabaseAnonKey)
                .post(body)
                .build()
            runCatching {
                httpClient.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        val msg = runCatching { JSONObject(raw).optString("error_description") }.getOrNull()
                            ?.takeIf { it.isNotBlank() } ?: "Sign in failed (HTTP ${resp.code})."
                        error(msg)
                    }
                    val obj = JSONObject(raw)
                    val access = obj.optString("access_token")
                    val refresh = obj.optString("refresh_token")
                    val user = obj.optJSONObject("user")
                    val state = CommunityAuthState(
                        isSignedIn = access.isNotBlank(),
                        userId = user?.optString("id"),
                        email = user?.optString("email") ?: cleanEmail,
                        displayName = user?.optJSONObject("user_metadata")?.optString("display_name")
                            ?.takeIf { it.isNotBlank() } ?: cleanEmail.substringBefore("@"),
                        accessToken = access.takeIf { it.isNotBlank() },
                        refreshToken = refresh.takeIf { it.isNotBlank() },
                    )
                    _authState.value = state
                    fetchCurrentProfile()
                    _authState.value
                }
            }
        }

    suspend fun signUpWithEmail(
        email: String,
        password: String,
        displayName: String,
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!isBackendConfigured) {
            return@withContext Result.failure(IllegalStateException("Community backend is not configured."))
        }
        val cleanEmail = email.trim()
        val cleanName = displayName.trim().ifBlank { cleanEmail.substringBefore("@") }
        if (!cleanEmail.contains("@") || password.length < 8) {
            return@withContext Result.failure(IllegalArgumentException("Use a valid email and an 8+ character password."))
        }
        val body = JSONObject()
            .put("email", cleanEmail)
            .put("password", password)
            .put("data", JSONObject().put("display_name", cleanName))
            .toString()
            .toRequestBody("application/json".toMediaType())
        val req = Request.Builder()
            .url("$supabaseUrl/auth/v1/signup")
            .header("apikey", supabaseAnonKey)
            .post(body)
            .build()
        runCatching {
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val msg = runCatching { JSONObject(raw).optString("msg") }.getOrNull()
                        ?.takeIf { it.isNotBlank() } ?: "Sign up failed (HTTP ${resp.code})."
                    error(msg)
                }
                val obj = JSONObject(raw)
                val access = obj.optString("access_token")
                if (access.isNotBlank()) {
                    val user = obj.optJSONObject("user")
                    _authState.value = CommunityAuthState(
                        isSignedIn = true,
                        userId = user?.optString("id"),
                        email = cleanEmail,
                        displayName = cleanName,
                        accessToken = access,
                        refreshToken = obj.optString("refresh_token").takeIf { it.isNotBlank() },
                    )
                    fetchCurrentProfile()
                    "Account created and signed in."
                } else {
                    "Account created. Check your email to confirm before signing in."
                }
            }
        }
    }

    suspend fun fetchCurrentProfile() = withContext(Dispatchers.IO) {
        val token = _authState.value.accessToken ?: return@withContext
        val req = Request.Builder()
            .url("$workerBaseUrl/api/me")
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use
                val obj = JSONObject(resp.body?.string().orEmpty())
                _authState.value = _authState.value.copy(
                    userId = obj.optString("id").ifBlank { _authState.value.userId },
                    displayName = obj.optString("displayName").ifBlank { _authState.value.displayName },
                    role = obj.optString("role", "user"),
                )
                _quotaState.value = _quotaState.value.copy(
                    uploadsUsedToday = obj.optInt("uploadsUsedToday", _quotaState.value.uploadsUsedToday),
                    dailyUploadLimit = obj.optInt("dailyUploadLimit", _quotaState.value.dailyUploadLimit),
                )
            }
        }
    }

    fun signOut() {
        val token = _authState.value.accessToken
        _authState.value = CommunityAuthState()
        _quotaState.value = defaultQuota()
        if (!token.isNullOrBlank() && isBackendConfigured) {
            Thread {
                runCatching {
                    val req = Request.Builder()
                        .url("$supabaseUrl/auth/v1/logout")
                        .header("apikey", supabaseAnonKey)
                        .header("Authorization", "Bearer $token")
                        .post("{}".toRequestBody("application/json".toMediaType()))
                        .build()
                    httpClient.newCall(req).execute().close()
                }
            }.start()
        }
    }

    suspend fun fetchApprovedFeed(): Result<List<CommunityPost>> = fetchPosts("$workerBaseUrl/api/community/approved", requireAuth = false)

    suspend fun fetchMyUploads(): Result<List<CommunityPost>> = fetchPosts("$workerBaseUrl/api/community/my-uploads", requireAuth = true)

    suspend fun fetchModerationQueue(): Result<List<CommunityPost>> = fetchPosts("$workerBaseUrl/api/moderation/queue", requireAuth = true)

    private suspend fun fetchPosts(url: String, requireAuth: Boolean): Result<List<CommunityPost>> =
        withContext(Dispatchers.IO) {
            if (!isBackendConfigured) return@withContext Result.success(emptyList())
            val token = _authState.value.accessToken
            if (requireAuth && token.isNullOrBlank()) {
                return@withContext Result.failure(IllegalStateException("Sign in required."))
            }
            val builder = Request.Builder().url(url).get()
            if (!token.isNullOrBlank()) builder.header("Authorization", "Bearer $token")
            runCatching {
                httpClient.newCall(builder.build()).execute().use { resp ->
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                    val arr = JSONArray(resp.body?.string().orEmpty())
                    (0 until arr.length()).mapNotNull { i ->
                        arr.optJSONObject(i)?.toCommunityPost()
                    }
                }
            }
        }

    /**
     * Complete 3-step R2 publish flow:
     * 1) POST /api/upload-sessions (validates auth, MIME, size, daily quota, 8 GB cap)
     * 2) PUT  /api/uploads/:sessionId (streams raw bytes with progress callback)
     * 3) POST /api/upload-sessions/:sessionId/finalize (R2 head verify + DB metadata + rights row)
     */
    suspend fun publishWallpaperWithProgress(
        request: PublishRequest,
        onProgress: (Int) -> Unit = {},
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!isUploadsEnabled) {
            return@withContext Result.failure(
                IllegalStateException("Community uploads are paused until the free Supabase + Cloudflare Worker backend is configured."),
            )
        }
        val token = _authState.value.accessToken
            ?: return@withContext Result.failure(IllegalStateException("Sign in is required to publish publicly."))
        if (!request.rightsAccepted) {
            return@withContext Result.failure(IllegalArgumentException("You must confirm you own the rights to publish this media."))
        }
        if (!request.file.exists()) {
            return@withContext Result.failure(IllegalArgumentException("Selected file does not exist locally."))
        }

        try {
            onProgress(5)
            // Step 1: Create session
            val sessionPayload = JSONObject()
                .put("title", request.title.trim())
                .put("mime_type", request.mimeType.lowercase())
                .put("size_bytes", request.file.length())
                .put("category_id", request.categoryId)
                .toString()
                .toRequestBody("application/json".toMediaType())
            val sessionReq = Request.Builder()
                .url("$workerBaseUrl/api/upload-sessions")
                .header("Authorization", "Bearer $token")
                .post(sessionPayload)
                .build()
            val sessionJson = httpClient.newCall(sessionReq).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    error(extractError(raw, "Upload session denied (HTTP ${resp.code})."))
                }
                JSONObject(raw)
            }
            val sessionId = sessionJson.optString("sessionId").takeIf { it.isNotBlank() }
                ?: error("Backend returned an invalid upload session.")
            val uploadUrl = sessionJson.optString("uploadUrl").takeIf { it.isNotBlank() }
                ?: "$workerBaseUrl/api/uploads/$sessionId"

            onProgress(15)
            // Step 2: Stream binary bytes to R2 via Worker PUT endpoint
            val fileLength = request.file.length().coerceAtLeast(1L)
            val streamingBody = object : RequestBody() {
                override fun contentType() = request.mimeType.lowercase().toMediaType()
                override fun contentLength() = fileLength
                override fun writeTo(sink: BufferedSink) {
                    var sent = 0L
                    request.file.source().use { source ->
                        val buffer = okio.Buffer()
                        var read: Long
                        while (source.read(buffer, 16 * 1024L).also { read = it } != -1L) {
                            sink.write(buffer, read)
                            sent += read
                            val pct = 15 + ((sent * 70L) / fileLength).toInt().coerceIn(0, 70)
                            onProgress(pct)
                        }
                    }
                }
            }
            val putReq = Request.Builder()
                .url(uploadUrl)
                .header("Authorization", "Bearer $token")
                .put(streamingBody)
                .build()
            httpClient.newCall(putReq).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val raw = resp.body?.string().orEmpty()
                    error(extractError(raw, "Binary upload failed (HTTP ${resp.code})."))
                }
            }

            onProgress(90)
            // Step 3: Finalize upload (metadata + rights declaration -> PENDING_REVIEW)
            val finalizePayload = JSONObject()
                .put("title", request.title.trim())
                .put("description", request.description.trim())
                .put("category_id", request.categoryId)
                .put("tags", JSONArray(request.tags))
                .put("width", request.width)
                .put("height", request.height)
                .put("duration_ms", request.durationMs)
                .put("license_name", request.licenseName)
                .put("attribution_text", request.attributionText)
                .put("rights_accepted", true)
                .toString()
                .toRequestBody("application/json".toMediaType())
            val finalizeReq = Request.Builder()
                .url("$workerBaseUrl/api/upload-sessions/$sessionId/finalize")
                .header("Authorization", "Bearer $token")
                .post(finalizePayload)
                .build()
            val postId = httpClient.newCall(finalizeReq).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    error(extractError(raw, "Upload finalization failed (HTTP ${resp.code})."))
                }
                JSONObject(raw).optString("id")
            }
            onProgress(100)
            fetchCurrentProfile()
            Result.success(postId)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteOwnPost(postId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val token = _authState.value.accessToken
            ?: return@withContext Result.failure(IllegalStateException("Sign in required."))
        val req = Request.Builder()
            .url("$workerBaseUrl/api/community/wallpapers/$postId")
            .header("Authorization", "Bearer $token")
            .delete()
            .build()
        runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Delete failed (HTTP ${resp.code}).")
            }
        }
    }

    suspend fun toggleLike(postId: String): Result<Boolean> = withContext(Dispatchers.IO) {
        val token = _authState.value.accessToken
            ?: return@withContext Result.failure(IllegalStateException("Sign in required to like posts."))
        val req = Request.Builder()
            .url("$workerBaseUrl/api/community/wallpapers/$postId/like")
            .header("Authorization", "Bearer $token")
            .post("{}".toRequestBody("application/json".toMediaType()))
            .build()
        runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Like failed (HTTP ${resp.code}).")
                JSONObject(resp.body?.string().orEmpty()).optBoolean("liked", false)
            }
        }
    }

    suspend fun performModerationAction(
        targetId: String,
        action: String,
        reason: String,
    ): Result<String> = withContext(Dispatchers.IO) {
        val token = _authState.value.accessToken
            ?: return@withContext Result.failure(IllegalStateException("Moderator sign in required."))
        val payload = JSONObject()
            .put("target_id", targetId)
            .put("action", action.uppercase())
            .put("reason", reason.trim())
            .toString()
            .toRequestBody("application/json".toMediaType())
        val req = Request.Builder()
            .url("$workerBaseUrl/api/moderation/actions")
            .header("Authorization", "Bearer $token")
            .post(payload)
            .build()
        runCatching {
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error(extractError(raw, "Moderation action failed (HTTP ${resp.code})."))
                JSONObject(raw).optString("newStatus", action)
            }
        }
    }

    suspend fun submitReport(
        targetId: String,
        targetType: String,
        reason: String,
        details: String,
    ): ReportEntry {
        val token = _authState.value.accessToken
        val remoteSynced = if (isBackendConfigured && !token.isNullOrBlank()) {
            withContext(Dispatchers.IO) {
                runCatching {
                    val payload = JSONObject()
                        .put("target_id", targetId)
                        .put("target_type", targetType)
                        .put("reason", reason)
                        .put("details", details.trim())
                        .toString()
                        .toRequestBody("application/json".toMediaType())
                    val req = Request.Builder()
                        .url("$workerBaseUrl/api/reports")
                        .header("Authorization", "Bearer $token")
                        .post(payload)
                        .build()
                    httpClient.newCall(req).execute().use { it.isSuccessful }
                }.getOrDefault(false)
            }
        } else {
            false
        }

        val entry = ReportEntity(
            id = UUID.randomUUID().toString(),
            targetId = targetId,
            targetType = targetType,
            reason = reason,
            details = details.trim(),
            status = if (remoteSynced) "SUBMITTED" else "RECORDED_LOCAL",
            createdAt = System.currentTimeMillis(),
        )
        moderationDao.insertReport(entry)
        return entry.toDomain()
    }

    suspend fun blockUser(userId: String, displayName: String) {
        moderationDao.blockUser(BlockedUserEntity(userId, displayName, System.currentTimeMillis()))
        val token = _authState.value.accessToken
        if (isBackendConfigured && !token.isNullOrBlank()) {
            withContext(Dispatchers.IO) {
                runCatching {
                    val payload = JSONObject().put("blocked_id", userId)
                        .toString().toRequestBody("application/json".toMediaType())
                    val req = Request.Builder()
                        .url("$workerBaseUrl/api/blocks")
                        .header("Authorization", "Bearer $token")
                        .post(payload)
                        .build()
                    httpClient.newCall(req).execute().close()
                }
            }
        }
    }

    suspend fun unblockUser(userId: String) {
        moderationDao.unblockUser(userId)
        val token = _authState.value.accessToken
        if (isBackendConfigured && !token.isNullOrBlank()) {
            withContext(Dispatchers.IO) {
                runCatching {
                    val req = Request.Builder()
                        .url("$workerBaseUrl/api/blocks/$userId")
                        .header("Authorization", "Bearer $token")
                        .delete()
                        .build()
                    httpClient.newCall(req).execute().close()
                }
            }
        }
    }

    private fun extractError(rawJson: String, fallback: String): String {
        return runCatching { JSONObject(rawJson).optString("error") }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: fallback
    }

    private fun JSONObject.toCommunityPost(): CommunityPost {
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

    private fun parseIsoTimestampMs(raw: String): Long? {
        if (raw.isBlank()) return null
        val trimmed = raw.trim().replace(Regex("\\.\\d+(?=(Z|[+-]\\d\\d:\\d\\d)$)"), "")
        val patterns = listOf("yyyy-MM-dd'T'HH:mm:ssX", "yyyy-MM-dd'T'HH:mm:ss'Z'", "yyyy-MM-dd'T'HH:mm:ss")
        for (pattern in patterns) {
            val parsed = runCatching {
                SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }.parse(trimmed)?.time
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }
}
