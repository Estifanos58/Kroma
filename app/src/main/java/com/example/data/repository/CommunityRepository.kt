package com.example.data.repository

import com.example.BuildConfig
import com.example.core.coroutines.runCatchingCancellable
import com.example.core.database.BlockedUserEntity
import com.example.core.database.ModerationDao
import com.example.core.database.ReportEntity
import com.example.data.local.toDomain
import com.example.domain.model.CommunityPost
import com.example.domain.model.ReportEntry
import com.example.domain.model.UploadQuotaStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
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
import java.util.UUID

/**
 * Optional community publishing, R2 streaming upload (including video posters), reporting,
 * blocking, and moderation repository. Delegates token persistence, single-flight refresh,
 * and email auth to [CommunityAuthManager].
 */
class CommunityRepository(
    private val httpClient: OkHttpClient,
    private val moderationDao: ModerationDao,
    tokenStore: SessionTokenStore = InMemorySessionTokenStore(),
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

    private val authManager = CommunityAuthManager(
        httpClient = httpClient,
        tokenStore = tokenStore,
        workerBaseUrl = { workerBaseUrl },
        supabaseUrl = { supabaseUrl },
        supabaseAnonKey = { supabaseAnonKey },
        isBackendConfigured = { isBackendConfigured },
        defaultQuota = ::defaultQuota,
    )

    val authState: StateFlow<CommunityAuthState> = authManager.authState
    val quotaState: StateFlow<UploadQuotaStatus> = authManager.quotaState

    val blockedUsers: Flow<List<BlockedUserEntity>> = moderationDao.observeBlockedUsers()
    val reports: Flow<List<ReportEntry>> = moderationDao.observeReports().map { list -> list.map { it.toDomain() } }

    fun getQuotaStatus(): UploadQuotaStatus = authManager.getQuotaStatus()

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

    suspend fun restoreSession(): Boolean = authManager.restoreSession()

    suspend fun refreshAccessToken(): Boolean = authManager.refreshAccessToken()

    suspend fun signInWithEmail(email: String, password: String): Result<CommunityAuthState> =
        authManager.signInWithEmail(email, password)

    suspend fun signUpWithEmail(email: String, password: String, displayName: String): Result<String> =
        authManager.signUpWithEmail(email, password, displayName)

    suspend fun fetchCurrentProfile() = authManager.fetchCurrentProfile()

    suspend fun signOut() = authManager.signOut()

    suspend fun refreshBackendStatus(): Result<UploadQuotaStatus> = withContext(Dispatchers.IO) {
        if (!isBackendConfigured) return@withContext Result.success(defaultQuota())
        val req = Request.Builder().url("$workerBaseUrl/api/status").get().build()
        runCatchingCancellable {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Status check failed (HTTP ${resp.code})")
                val obj = JSONObject(resp.body?.string().orEmpty())
                var latest = defaultQuota()
                authManager.updateQuota { current ->
                    latest = current.copy(
                        maxImageMb = obj.optInt("maxImageMb", 20),
                        maxVideoMb = obj.optInt("maxVideoMb", 100),
                        dailyUploadLimit = obj.optInt("dailyUploadLimit", 5),
                        projectStorageThresholdGb = obj.optDouble("storageThresholdGb", 8.0),
                        isEnabled = obj.optBoolean("communityUploadsEnabled", false),
                    )
                    latest
                }
                latest
            }
        }
    }

    suspend fun fetchApprovedFeed(): Result<List<CommunityPost>> =
        fetchPosts("$workerBaseUrl/api/community/approved", requireAuth = false)

    suspend fun fetchMyUploads(): Result<List<CommunityPost>> =
        fetchPosts("$workerBaseUrl/api/community/my-uploads", requireAuth = true)

    suspend fun fetchModerationQueue(): Result<List<CommunityPost>> =
        fetchPosts("$workerBaseUrl/api/moderation/queue", requireAuth = true)

    private suspend fun fetchPosts(url: String, requireAuth: Boolean): Result<List<CommunityPost>> =
        withContext(Dispatchers.IO) {
            if (!isBackendConfigured) return@withContext Result.success(emptyList())
            runCatchingCancellable {
                val resp = if (requireAuth) {
                    authManager.executeAuthenticated { token ->
                        Request.Builder().url(url).header("Authorization", "Bearer $token").get().build()
                    } ?: error("Sign in required.")
                } else {
                    httpClient.newCall(Request.Builder().url(url).get().build()).execute()
                }
                resp.use {
                    if (!it.isSuccessful) error("HTTP ${it.code}")
                    val arr = JSONArray(it.body?.string().orEmpty())
                    (0 until arr.length()).mapNotNull { i ->
                        arr.optJSONObject(i)?.toCommunityPost()
                    }
                }
            }
        }

    suspend fun publishWallpaperWithProgress(
        request: PublishRequest,
        onProgress: (Int) -> Unit = {},
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!isUploadsEnabled) {
            return@withContext Result.failure(
                IllegalStateException("Community uploads are paused until the free Supabase + Cloudflare Worker backend is configured."),
            )
        }
        if (!authManager.hasSessionToken) {
            return@withContext Result.failure(IllegalStateException("Sign in is required to publish publicly."))
        }
        if (!request.termsAccepted) {
            return@withContext Result.failure(IllegalArgumentException("You must accept the Terms of Use before publishing."))
        }
        if (!request.rightsAccepted) {
            return@withContext Result.failure(IllegalArgumentException("You must confirm you own the rights to publish this media."))
        }
        if (!request.file.exists()) {
            return@withContext Result.failure(IllegalArgumentException("Selected file does not exist locally."))
        }

        val validPoster = request.posterFile?.takeIf {
            request.mimeType.startsWith("video/", ignoreCase = true) && it.exists() && it.length() > 0L
        }

        try {
            onProgress(5)
            val sessionJsonObj = JSONObject()
                .put("title", request.title.trim())
                .put("mime_type", request.mimeType.lowercase())
                .put("size_bytes", request.file.length())
                .put("category_id", request.categoryId)
                .put("terms_accepted", true)
                .put("terms_version", request.termsVersion)
            if (validPoster != null) {
                sessionJsonObj
                    .put("poster_mime", request.posterMimeType.lowercase())
                    .put("poster_size_bytes", validPoster.length())
            }
            val sessionPayload = sessionJsonObj.toString().toRequestBody("application/json".toMediaType())

            val sessionJson = (authManager.executeAuthenticated { token ->
                Request.Builder()
                    .url("$workerBaseUrl/api/upload-sessions")
                    .header("Authorization", "Bearer $token")
                    .post(sessionPayload)
                    .build()
            } ?: error("Sign in required.")).use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    error(extractCommunityError(raw, "Upload session denied (HTTP ${resp.code})."))
                }
                JSONObject(raw)
            }

            val sessionId = sessionJson.optString("sessionId").takeIf { it.isNotBlank() }
                ?: error("Backend returned an invalid upload session.")
            val uploadUrl = sessionJson.optString("uploadUrl").takeIf { it.isNotBlank() }
                ?: "$workerBaseUrl/api/uploads/$sessionId"
            val posterUploadUrl = sessionJson.optString("posterUploadUrl").takeIf { it.isNotBlank() }

            onProgress(15)
            val fileLength = request.file.length().coerceAtLeast(1L)
            val streamingBody = streamingFileBody(request.file, request.mimeType.lowercase()) { sent ->
                val pct = 15 + ((sent * (if (validPoster != null) 58L else 70L)) / fileLength).toInt().coerceIn(0, 70)
                onProgress(pct)
            }
            (authManager.executeAuthenticated { token ->
                Request.Builder()
                    .url(uploadUrl)
                    .header("Authorization", "Bearer $token")
                    .put(streamingBody)
                    .build()
            } ?: error("Sign in required.")).use { resp ->
                if (!resp.isSuccessful) {
                    val raw = resp.body?.string().orEmpty()
                    error(extractCommunityError(raw, "Binary upload failed (HTTP ${resp.code})."))
                }
            }

            if (validPoster != null && posterUploadUrl != null) {
                onProgress(76)
                val posterBody = streamingFileBody(validPoster, request.posterMimeType.lowercase()) { _ -> }
                (authManager.executeAuthenticated { token ->
                    Request.Builder()
                        .url(posterUploadUrl)
                        .header("Authorization", "Bearer $token")
                        .put(posterBody)
                        .build()
                } ?: error("Sign in required.")).use { resp ->
                    if (!resp.isSuccessful) {
                        val raw = resp.body?.string().orEmpty()
                        error(extractCommunityError(raw, "Video poster upload failed (HTTP ${resp.code})."))
                    }
                }
            }

            onProgress(90)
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
                .put("terms_accepted", true)
                .put("terms_version", request.termsVersion)
                .toString()
                .toRequestBody("application/json".toMediaType())

            val postId = (authManager.executeAuthenticated { token ->
                Request.Builder()
                    .url("$workerBaseUrl/api/upload-sessions/$sessionId/finalize")
                    .header("Authorization", "Bearer $token")
                    .post(finalizePayload)
                    .build()
            } ?: error("Sign in required.")).use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    error(extractCommunityError(raw, "Upload finalization failed (HTTP ${resp.code})."))
                }
                JSONObject(raw).optString("id")
            }
            onProgress(100)
            authManager.fetchCurrentProfile()
            Result.success(postId)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun streamingFileBody(
        file: File,
        mimeType: String,
        onBytesSent: (Long) -> Unit,
    ): RequestBody = object : RequestBody() {
        override fun contentType() = mimeType.toMediaType()
        override fun contentLength() = file.length()
        override fun writeTo(sink: BufferedSink) {
            var sent = 0L
            file.source().use { source ->
                val buffer = okio.Buffer()
                var read: Long
                while (source.read(buffer, 16 * 1024L).also { read = it } != -1L) {
                    sink.write(buffer, read)
                    sent += read
                    onBytesSent(sent)
                }
            }
        }
    }

    suspend fun deleteOwnPost(postId: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (!authManager.hasSessionToken) {
            return@withContext Result.failure(IllegalStateException("Sign in required."))
        }
        runCatchingCancellable {
            val resp = authManager.executeAuthenticated { token ->
                Request.Builder()
                    .url("$workerBaseUrl/api/community/wallpapers/$postId")
                    .header("Authorization", "Bearer $token")
                    .delete()
                    .build()
            } ?: error("Sign in required.")
            resp.use {
                if (!it.isSuccessful) error("Delete failed (HTTP ${it.code}).")
            }
        }
    }

    suspend fun toggleLike(postId: String): Result<Boolean> = withContext(Dispatchers.IO) {
        if (!authManager.hasSessionToken) {
            return@withContext Result.failure(IllegalStateException("Sign in required to like posts."))
        }
        runCatchingCancellable {
            val resp = authManager.executeAuthenticated { token ->
                Request.Builder()
                    .url("$workerBaseUrl/api/community/wallpapers/$postId/like")
                    .header("Authorization", "Bearer $token")
                    .post("{}".toRequestBody("application/json".toMediaType()))
                    .build()
            } ?: error("Sign in required.")
            resp.use {
                if (!it.isSuccessful) error("Like failed (HTTP ${it.code}).")
                JSONObject(it.body?.string().orEmpty()).optBoolean("liked", false)
            }
        }
    }

    suspend fun performModerationAction(
        targetId: String,
        action: String,
        reason: String,
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!authManager.hasSessionToken) {
            return@withContext Result.failure(IllegalStateException("Moderator sign in required."))
        }
        val payload = JSONObject()
            .put("target_id", targetId)
            .put("action", action.uppercase())
            .put("reason", reason.trim())
            .toString()
            .toRequestBody("application/json".toMediaType())
        runCatchingCancellable {
            val resp = authManager.executeAuthenticated { token ->
                Request.Builder()
                    .url("$workerBaseUrl/api/moderation/actions")
                    .header("Authorization", "Bearer $token")
                    .post(payload)
                    .build()
            } ?: error("Moderator sign in required.")
            resp.use {
                val raw = it.body?.string().orEmpty()
                if (!it.isSuccessful) error(extractCommunityError(raw, "Moderation action failed (HTTP ${it.code})."))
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
        val remoteSynced = if (isBackendConfigured && authManager.hasSessionToken) {
            withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    val payload = JSONObject()
                        .put("target_id", targetId)
                        .put("target_type", targetType)
                        .put("reason", reason)
                        .put("details", details.trim())
                        .toString()
                        .toRequestBody("application/json".toMediaType())
                    authManager.executeAuthenticated { token ->
                        Request.Builder()
                            .url("$workerBaseUrl/api/reports")
                            .header("Authorization", "Bearer $token")
                            .post(payload)
                            .build()
                    }?.use { it.isSuccessful } ?: false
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
        if (isBackendConfigured && authManager.hasSessionToken) {
            withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    val payload = JSONObject().put("blocked_id", userId)
                        .toString().toRequestBody("application/json".toMediaType())
                    authManager.executeAuthenticated { token ->
                        Request.Builder()
                            .url("$workerBaseUrl/api/blocks")
                            .header("Authorization", "Bearer $token")
                            .post(payload)
                            .build()
                    }?.close()
                }
            }
        }
    }

    suspend fun unblockUser(userId: String) {
        moderationDao.unblockUser(userId)
        if (isBackendConfigured && authManager.hasSessionToken) {
            withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    authManager.executeAuthenticated { token ->
                        Request.Builder()
                            .url("$workerBaseUrl/api/blocks/$userId")
                            .header("Authorization", "Bearer $token")
                            .delete()
                            .build()
                    }?.close()
                }
            }
        }
    }
}
