package com.example.data.repository

import com.example.core.coroutines.runCatchingCancellable
import com.example.domain.model.UploadQuotaStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject

/**
 * Manages community session tokens, single-flight Mutex refresh, authenticated HTTP retries,
 * and email sign-in / sign-up / sign-out without exposing raw tokens to UI layers.
 */
internal class CommunityAuthManager(
    private val httpClient: OkHttpClient,
    private val tokenStore: SessionTokenStore,
    private val workerBaseUrl: () -> String,
    private val supabaseUrl: () -> String,
    private val supabaseAnonKey: () -> String,
    private val isBackendConfigured: () -> Boolean,
    private val defaultQuota: () -> UploadQuotaStatus,
) {
    private val tokenMutex = Mutex()
    @Volatile private var accessToken: String? = null
    @Volatile private var refreshToken: String? = null
    @Volatile private var expiresAtEpochMs: Long? = null
    @Volatile private var sessionRestored = false

    private val _authState = MutableStateFlow(CommunityAuthState())
    val authState: StateFlow<CommunityAuthState> = _authState.asStateFlow()

    private val _quotaState = MutableStateFlow(defaultQuota())
    val quotaState: StateFlow<UploadQuotaStatus> = _quotaState.asStateFlow()

    val hasSessionToken: Boolean
        get() = accessToken != null || refreshToken != null

    fun getQuotaStatus(): UploadQuotaStatus = _quotaState.value

    fun updateQuota(transform: (UploadQuotaStatus) -> UploadQuotaStatus) {
        _quotaState.value = transform(_quotaState.value)
    }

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

    suspend fun restoreSession(): Boolean = withContext(Dispatchers.IO) {
        if (!isBackendConfigured()) return@withContext false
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

    suspend fun refreshAccessToken(): Boolean = withContext(Dispatchers.IO) {
        if (!isBackendConfigured()) return@withContext false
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
                .url("${supabaseUrl()}/auth/v1/token?grant_type=refresh_token")
                .header("apikey", supabaseAnonKey())
                .post(payload)
                .build()

            runCatchingCancellable {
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

    suspend fun executeAuthenticated(buildRequest: (token: String) -> Request): Response? {
        val token = ensureUsableAccessToken() ?: return null
        val first = httpClient.newCall(buildRequest(token)).execute()
        if (first.code != 401) return first
        first.close()
        if (!refreshAccessToken()) return null
        val renewed = accessToken ?: return null
        return httpClient.newCall(buildRequest(renewed)).execute()
    }

    suspend fun signInWithEmail(email: String, password: String): Result<CommunityAuthState> =
        withContext(Dispatchers.IO) {
            if (!isBackendConfigured()) {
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
                .url("${supabaseUrl()}/auth/v1/token?grant_type=password")
                .header("apikey", supabaseAnonKey())
                .post(body)
                .build()
            runCatchingCancellable {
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
        if (!isBackendConfigured()) {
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
            .url("${supabaseUrl()}/auth/v1/signup")
            .header("apikey", supabaseAnonKey())
            .post(body)
            .build()
        runCatchingCancellable {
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
        if (!hasSessionToken) return@withContext
        runCatchingCancellable {
            executeAuthenticated { token ->
                Request.Builder()
                    .url("${workerBaseUrl()}/api/me")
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

    suspend fun signOut() = withContext(Dispatchers.IO) {
        val tokenToRevoke = tokenMutex.withLock {
            val prev = accessToken
            clearSessionMemoryAndStore()
            prev
        }
        if (!tokenToRevoke.isNullOrBlank() && isBackendConfigured()) {
            runCatchingCancellable {
                val req = Request.Builder()
                    .url("${supabaseUrl()}/auth/v1/logout")
                    .header("apikey", supabaseAnonKey())
                    .header("Authorization", "Bearer $tokenToRevoke")
                    .post("{}".toRequestBody("application/json".toMediaType()))
                    .build()
                httpClient.newCall(req).execute().close()
            }
        }
    }

    private companion object {
        const val EXPIRY_SKEW_MS = 60_000L
    }
}
