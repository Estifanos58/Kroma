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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Optional community publishing, reporting, blocking, and moderation repository.
 * When SUPABASE_URL / COMMUNITY_WORKER_URL are unconfigured, local block/report persistence
 * still works cleanly and publishing reports an honest unconfigured state without breaking local use.
 */
class CommunityRepository(
    private val httpClient: OkHttpClient,
    private val moderationDao: ModerationDao,
) {
    val isBackendConfigured: Boolean
        get() = BuildConfig.COMMUNITY_WORKER_URL.isNotBlank() &&
            BuildConfig.SUPABASE_URL.isNotBlank() &&
            BuildConfig.SUPABASE_ANON_KEY.isNotBlank()

    val isUploadsEnabled: Boolean
        get() = isBackendConfigured && BuildConfig.COMMUNITY_UPLOADS_ENABLED

    val blockedUsers: Flow<List<BlockedUserEntity>> = moderationDao.observeBlockedUsers()
    val reports: Flow<List<ReportEntry>> = moderationDao.observeReports().map { list -> list.map { it.toDomain() } }

    fun getQuotaStatus(): UploadQuotaStatus = UploadQuotaStatus(
        maxImageMb = 20,
        maxVideoMb = 100,
        maxVideoDurationSec = 60,
        dailyUploadLimit = 5,
        uploadsUsedToday = 0,
        projectStorageThresholdGb = 8.0,
        projectStorageLimitGb = 10.0,
        isEnabled = isUploadsEnabled,
    )

    suspend fun fetchApprovedFeed(): Result<List<CommunityPost>> = withContext(Dispatchers.IO) {
        if (!isBackendConfigured) return@withContext Result.success(emptyList())
        val base = BuildConfig.COMMUNITY_WORKER_URL.trimEnd('/')
        val req = Request.Builder().url("$base/api/community/approved").get().build()
        runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                val body = resp.body?.string().orEmpty()
                val arr = JSONArray(body)
                (0 until arr.length()).mapNotNull { i ->
                    val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                    CommunityPost(
                        id = obj.optString("id"),
                        ownerId = obj.optString("owner_id"),
                        ownerName = obj.optString("owner_name", "Creator"),
                        title = obj.optString("title"),
                        description = obj.optString("description"),
                        categoryId = obj.optString("category_id"),
                        tags = emptyList(),
                        mediaType = if (obj.optString("media_type") == "VIDEO") MediaType.VIDEO else MediaType.IMAGE,
                        previewUrl = obj.optString("preview_url"),
                        moderationStatus = ModerationStatus.APPROVED,
                        visibility = "public",
                        likesCount = obj.optInt("likes_count", 0),
                        createdAt = System.currentTimeMillis(),
                        rightsDeclarationAccepted = true,
                        licenseName = obj.optString("license_name", "Creator License"),
                    )
                }
            }
        }
    }

    suspend fun submitReport(
        targetId: String,
        targetType: String,
        reason: String,
        details: String,
    ): ReportEntry {
        val entry = ReportEntity(
            id = UUID.randomUUID().toString(),
            targetId = targetId,
            targetType = targetType,
            reason = reason,
            details = details.trim(),
            status = if (isBackendConfigured) "SUBMITTED" else "RECORDED_LOCAL",
            createdAt = System.currentTimeMillis(),
        )
        moderationDao.insertReport(entry)

        if (isBackendConfigured) {
            withContext(Dispatchers.IO) {
                runCatching {
                    val base = BuildConfig.COMMUNITY_WORKER_URL.trimEnd('/')
                    val payload = JSONObject()
                        .put("target_id", targetId)
                        .put("target_type", targetType)
                        .put("reason", reason)
                        .put("details", details.trim())
                        .toString()
                        .toRequestBody("application/json".toMediaType())
                    val req = Request.Builder().url("$base/api/reports").post(payload).build()
                    httpClient.newCall(req).execute().close()
                }
            }
        }
        return entry.toDomain()
    }

    suspend fun blockUser(userId: String, displayName: String) {
        moderationDao.blockUser(BlockedUserEntity(userId, displayName, System.currentTimeMillis()))
    }

    suspend fun unblockUser(userId: String) {
        moderationDao.unblockUser(userId)
    }

    suspend fun requestUploadSession(
        title: String,
        mimeType: String,
        sizeBytes: Long,
        categoryId: String,
        accessToken: String?,
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!isUploadsEnabled) {
            return@withContext Result.failure(
                IllegalStateException("Community uploads are disabled until your free Supabase + Cloudflare Worker backend is configured."),
            )
        }
        if (accessToken.isNullOrBlank()) {
            return@withContext Result.failure(IllegalStateException("Sign in is required to publish publicly."))
        }
        val base = BuildConfig.COMMUNITY_WORKER_URL.trimEnd('/')
        val payload = JSONObject()
            .put("title", title)
            .put("mime_type", mimeType)
            .put("size_bytes", sizeBytes)
            .put("category_id", categoryId)
            .toString()
            .toRequestBody("application/json".toMediaType())
        val req = Request.Builder()
            .url("$base/api/upload-sessions")
            .header("Authorization", "Bearer $accessToken")
            .post(payload)
            .build()
        runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Upload session denied (HTTP ${resp.code})")
                resp.body?.string().orEmpty()
            }
        }
    }
}
