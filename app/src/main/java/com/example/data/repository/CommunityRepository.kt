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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import okio.source
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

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

/**
 * Optional community publishing, auth, R2 upload (including video posters), reporting,
 * blocking, and moderation repository.
 *
 * Security invariants:
 * - Access & refresh tokens remain strictly private inside this repository.
 * - Sessions are persisted via [SessionTokenStore] (Android Keystore AES-GCM in production).
 * - Expired/401 tokens refresh automatically once via a single-flight [Mutex].
 * - Sign-out executes cleanly via coroutines (no raw threads).
 */
class CommunityRepository(
    private val httpClient: OkHttpClient,
    private val moderationDao: ModerationDao,
    private val tokenStore: SessionTokenStore = InMemorySessionTokenStore(),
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

    private val tokenMutex = Mutex()
    @Volatile private var accessToken: String? = null
    @Volatile private var refreshToken: String? = null
    @Volatile private var expiresAtEpochMs: Long? = null
    @Volatile private var sessionRestored = false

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

    private fun persistSessionLocked() {
        val token = accessToken ?: return
        val state = _authState.value
        tokenStore.save(
            StoredCommunitySession(
                accessToken = token,
                refreshToken = refreshToken,
                userId = state.userId,
                email = state.email,
                displayName = state.displayName,
                role = state.role,
                expiresAtEpochMs = expiresAtEpochMs,
            ),
        )
    }

    private fun clearSessionMemoryAndStore() {
        accessToken = null
        refreshToken = null
        expiresAtEpochMs = null
        tokenStore.clear()
        _authState.value = CommunityAuthState()
        _quotaState.value = defaultQuota()
    }

    /**
     * Restores an encrypted persisted session once per app launch and refreshes it if expiring soon.
     */
    suspend fun restoreSession(): Boolean = withContext(Dispatchers.IO) {
        if (!isBackendConfigured) return@withContext false
        val loaded = tokenMutex.withLock {
            if (sessionRestored) return@withContext _authState.value.isSignedIn
            sessionRestored = true
            tokenStore.load()
        } ?: return@withContext false

        accessToken = loaded.accessToken
        refreshToken = loaded.refreshToken
        expiresAtEpochMs = loaded.expiresAtEpochMs
        _authState.value = CommunityAuthState(
            isSignedIn = true,
            userId = loaded.userId,
            email = loaded.email,
            displayName = loaded.displayName,
            role = loaded.role,
        )

        val exp = expiresAtEpochMs
        if (exp != null && System.currentTimeMillis() >= exp - EXPIRY_SKEW_MS) {
            if (!refreshAccessToken()) {
                return@withContext false
            }
        }
        fetchCurrentProfile()
        _authState.value.isSignedIn
    }

    /**
     * Refreshes the Supabase access token using the stored refresh token with single-flight locking.
     */
    suspend fun refreshAccessToken(): Boolean = withContext(Dispatchers.IO) {
        if (!isBackendConfigured) return@withContext false
        tokenMutex.withLock {
            val currentRefresh = refreshToken
            if (currentRefresh.isNullOrBlank()) {
                clearSessionMemoryAndStore()
                return@withLock false
            }
            val payload = JSONObject()
                .put("refresh_token", currentRefresh)
                .toString()
                .toRequestBody("application/json".toMediaType())
            val req = Request.Builder()
                .url("$supabaseUrl/auth/v1/token?grant_type=refresh_token")
                .header("apikey", supabaseAnonKey)
                .post(payload)
                .build()

            val refreshed = runCatching {
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        if (resp.code == 400 || resp.code == 401 || resp.code == 403) {
                            clearSessionMemoryAndStore()
                        }
                        return@use false
                    }
                    val obj = JSONObject(resp.body?.string().orEmpty())
                    val newAccess = obj.optString("access_token").takeIf { it.isNotBlank() }
                        ?: return@use false
                    val newRefresh = obj.optString("refresh_token").takeIf { it.isNotBlank() } ?: currentRefresh
                    val expiresIn = obj.optLong("expires_in", 3600L).coerceAtLeast(60L)
                    accessToken = newAccess
                    refreshToken = newRefresh
                    expiresAtEpochMs = System.currentTimeMillis() + expiresIn * 1000L
                    persistSessionLocked()
                    true
                }
            }.getOrDefault(false)
            refreshed
        }
    }

    private suspend fun ensureUsableAccessToken(): String? {
        val current = accessToken
        val exp = expiresAtEpochMs
        if (current != null && (exp == null || System.currentTimeMillis() < exp - EXPIRY_SKEW_MS)) {
            return current
        }
        if (!refreshToken.isNullOrBlank() && refreshAccessToken()) {
            return accessToken
        }
        return accessToken
    }

    private suspend fun executeAuthenticated(
        buildRequest: (token: String) -> Request,
    ): Response? {
        val token = ensureUsableAccessToken() ?: return null
        val first = httpClient.newCall(buildRequest(token)).execute()
        if (first.code != 401) return first
        first.close()
        if (!refreshAccessToken()) return null
        val renewed = accessToken ?: return null
        return httpClient.newCall(buildRequest(renewed)).execute()
    }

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
                    val access = obj.optString("access_token").takeIf { it.isNotBlank() }
                        ?: error("Missing access token in sign-in response.")
                    val refresh = obj.optString("refresh_token").takeIf { it.isNotBlank() }
                    val expiresIn = obj.optLong("expires_in", 3600L).coerceAtLeast(60L)
                    val user = obj.optJSONObject("user")

                    tokenMutex.withLock {
                        sessionRestored = true
                        accessToken = access
                        refreshToken = refresh
                        expiresAtEpochMs = System.currentTimeMillis() + expiresIn * 1000L
                        _authState.value = CommunityAuthState(
                            isSignedIn = true,
                            userId = user?.optString("id"),
                            email = user?.optString("email") ?: cleanEmail,
                            displayName = user?.optJSONObject("user_metadata")?.optString("display_name")
                                ?.takeIf { it.isNotBlank() } ?: cleanEmail.substringBefore("@"),
                        )
                        persistSessionLocked()
                    }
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
                    val expiresIn = obj.optLong("expires_in", 3600L).coerceAtLeast(60L)
                    tokenMutex.withLock {
                        sessionRestored = true
                        accessToken = access
                        refreshToken = obj.optString("refresh_token").takeIf { it.isNotBlank() }
                        expiresAtEpochMs = System.currentTimeMillis() + expiresIn * 1000L
                        _authState.value = CommunityAuthState(
                            isSignedIn = true,
                            userId = user?.optString("id"),
                            email = cleanEmail,
                            displayName = cleanName,
                        )
                        persistSessionLocked()
                    }
                    fetchCurrentProfile()
                    "Account created and signed in."
                } else {
                    "Account created. Check your email to confirm before signing in."
                }
            }
        }
    }

    suspend fun fetchCurrentProfile() = withContext(Dispatchers.IO) {
        if (accessToken == null && refreshToken == null) return@withContext
        runCatching {
            executeAuthenticated { token ->
                Request.Builder()
                    .url("$workerBaseUrl/api/me")
                    .header("Authorization", "Bearer $token")
                    .get()
                    .build()
            }?.use { resp ->
                if (!resp.isSuccessful) return@use
                val obj = JSONObject(resp.body?.string().orEmpty())
                tokenMutex.withLock {
                    _authState.value = _authState.value.copy(
                        userId = obj.optString("id").ifBlank { _authState.value.userId },
                        displayName = obj.optString("displayName").ifBlank { _authState.value.displayName },
                        role = obj.optString("role", "user"),
                    )
                    persistSessionLocked()
                }
                _quotaState.value = _quotaState.value.copy(
                    uploadsUsedToday = obj.optInt("uploadsUsedToday", _quotaState.value.uploadsUsedToday),
                    dailyUploadLimit = obj.optInt("dailyUploadLimit", _quotaState.value.dailyUploadLimit),
                )
            }
        }
    }

    /**
     * Clears local encrypted session immediately and revokes the remote session using coroutines.
     */
    suspend fun signOut() = withContext(Dispatchers.IO) {
        val tokenToRevoke = tokenMutex.withLock {
            val prev = accessToken
            clearSessionMemoryAndStore()
            prev
        }
        if (!tokenToRevoke.isNullOrBlank() && isBackendConfigured) {
            runCatching {
                val req = Request.Builder()
                    .url("$supabaseUrl/auth/v1/logout")
                    .header("apikey", supabaseAnonKey)
                    .header("Authorization", "Bearer $tokenToRevoke")
                    .post("{}".toRequestBody("application/json".toMediaType()))
                    .build()
                httpClient.newCall(req).execute().close()
            }
        }
    }

    suspend fun fetchApprovedFeed(): Result<List<CommunityPost>> = fetchPosts("$workerBaseUrl/api/community/approved", requireAuth = false)

    suspend fun fetchMyUploads(): Result<List<CommunityPost>> = fetchPosts("$workerBaseUrl/api/community/my-uploads", requireAuth = true)

    suspend fun fetchModerationQueue(): Result<List<CommunityPost>> = fetchPosts("$workerBaseUrl/api/moderation/queue", requireAuth = true)

    private suspend fun fetchPosts(url: String, requireAuth: Boolean): Result<List<CommunityPost>> =
        withContext(Dispatchers.IO) {
            if (!isBackendConfigured) return@withContext Result.success(emptyList())
            runCatching {
                val resp = if (requireAuth) {
                    executeAuthenticated { token ->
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

    /**
     * Complete R2 publish flow (with optional video poster upload & server-side terms acceptance):
     * 1) POST /api/upload-sessions
     * 2) PUT  /api/uploads/:sessionId (streams raw bytes)
     * 2b) PUT /api/uploads/:sessionId/poster (streams video poster JPEG/PNG/WebP when provided)
     * 3) POST /api/upload-sessions/:sessionId/finalize (idempotent R2 head verify + DB metadata + terms)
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
        if (accessToken == null && refreshToken == null) {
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
            // Step 1: Create session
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

            val sessionJson = (executeAuthenticated { token ->
                Request.Builder()
                    .url("$workerBaseUrl/api/upload-sessions")
                    .header("Authorization", "Bearer $token")
                    .post(sessionPayload)
                    .build()
            } ?: error("Sign in required.")).use { resp ->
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
            val posterUploadUrl = sessionJson.optString("posterUploadUrl").takeIf { it.isNotBlank() }

            onProgress(15)
            // Step 2: Stream main binary bytes to R2
            val fileLength = request.file.length().coerceAtLeast(1L)
            val streamingBody = streamingFileBody(request.file, request.mimeType.lowercase()) { sent ->
                val pct = 15 + ((sent * (if (validPoster != null) 58L else 70L)) / fileLength).toInt().coerceIn(0, 70)
                onProgress(pct)
            }
            (executeAuthenticated { token ->
                Request.Builder()
                    .url(uploadUrl)
                    .header("Authorization", "Bearer $token")
                    .put(streamingBody)
                    .build()
            } ?: error("Sign in required.")).use { resp ->
                if (!resp.isSuccessful) {
                    val raw = resp.body?.string().orEmpty()
                    error(extractError(raw, "Binary upload failed (HTTP ${resp.code})."))
                }
            }

            // Step 2b: Stream video poster when issued by backend
            if (validPoster != null && posterUploadUrl != null) {
                onProgress(76)
                val posterBody = streamingFileBody(validPoster, request.posterMimeType.lowercase()) { _ -> }
                (executeAuthenticated { token ->
                    Request.Builder()
                        .url(posterUploadUrl)
                        .header("Authorization", "Bearer $token")
                        .put(posterBody)
                        .build()
                } ?: error("Sign in required.")).use { resp ->
                    if (!resp.isSuccessful) {
                        val raw = resp.body?.string().orEmpty()
                        error(extractError(raw, "Video poster upload failed (HTTP ${resp.code})."))
                    }
                }
            }

            onProgress(90)
            // Step 3: Finalize upload (metadata + rights + server-side terms record -> PENDING_REVIEW)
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

            val postId = (executeAuthenticated { token ->
                Request.Builder()
                    .url("$workerBaseUrl/api/upload-sessions/$sessionId/finalize")
                    .header("Authorization", "Bearer $token")
                    .post(finalizePayload)
                    .build()
            } ?: error("Sign in required.")).use { resp ->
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
        if (accessToken == null && refreshToken == null) {
            return@withContext Result.failure(IllegalStateException("Sign in required."))
        }
        runCatching {
            val resp = executeAuthenticated { token ->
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
        if (accessToken == null && refreshToken == null) {
            return@withContext Result.failure(IllegalStateException("Sign in required to like posts."))
        }
        runCatching {
            val resp = executeAuthenticated { token ->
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
        if (accessToken == null && refreshToken == null) {
            return@withContext Result.failure(IllegalStateException("Moderator sign in required."))
        }
        val payload = JSONObject()
            .put("target_id", targetId)
            .put("action", action.uppercase())
            .put("reason", reason.trim())
            .toString()
            .toRequestBody("application/json".toMediaType())
        runCatching {
            val resp = executeAuthenticated { token ->
                Request.Builder()
                    .url("$workerBaseUrl/api/moderation/actions")
                    .header("Authorization", "Bearer $token")
                    .post(payload)
                    .build()
            } ?: error("Moderator sign in required.")
            resp.use {
                val raw = it.body?.string().orEmpty()
                if (!it.isSuccessful) error(extractError(raw, "Moderation action failed (HTTP ${it.code})."))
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
        val remoteSynced = if (isBackendConfigured && (accessToken != null || refreshToken != null)) {
            withContext(Dispatchers.IO) {
                runCatching {
                    val payload = JSONObject()
                        .put("target_id", targetId)
                        .put("target_type", targetType)
                        .put("reason", reason)
                        .put("details", details.trim())
                        .toString()
                        .toRequestBody("application/json".toMediaType())
                    executeAuthenticated { token ->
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
        if (isBackendConfigured && (accessToken != null || refreshToken != null)) {
            withContext(Dispatchers.IO) {
                runCatching {
                    val payload = JSONObject().put("blocked_id", userId)
                        .toString().toRequestBody("application/json".toMediaType())
                    executeAuthenticated { token ->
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
        if (isBackendConfigured && (accessToken != null || refreshToken != null)) {
            withContext(Dispatchers.IO) {
                runCatching {
                    executeAuthenticated { token ->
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

    private companion object {
        const val EXPIRY_SKEW_MS = 60_000L
    }
}
