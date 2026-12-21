package com.example.app

import android.app.Application
import android.net.Uri
import com.example.core.database.BlockedUserEntity
import com.example.data.repository.CommunityAuthState
import com.example.data.repository.CommunityRepository
import com.example.data.repository.PublishRequest
import com.example.domain.model.CommunityPost
import com.example.domain.model.ReportEntry
import com.example.domain.model.UploadQuotaStatus
import com.example.platform.media.ImportResult
import com.example.platform.media.MediaInspectorAndImporter
import com.example.platform.wallpaper.WallpaperApplyManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class CommunityUiState(
    val posts: List<CommunityPost> = emptyList(),
    val myUploads: List<CommunityPost> = emptyList(),
    val moderationQueue: List<CommunityPost> = emptyList(),
    val isAuthBusy: Boolean = false,
    val uploadProgress: Int? = null,
    val statusMessage: String? = null,
)

/**
 * Coordinates community authentication, R2 streaming uploads, feed/my-uploads/moderation queue
 * retrieval, reporting, and user blocking outside the main ViewModel.
 */
class CommunityController(
    private val app: Application,
    private val scope: CoroutineScope,
    private val communityRepository: CommunityRepository,
    private val mediaImporter: MediaInspectorAndImporter,
    private val onToast: (String) -> Unit,
) {
    val isBackendConfigured: Boolean get() = communityRepository.isBackendConfigured
    val isUploadsEnabled: Boolean get() = communityRepository.isUploadsEnabled

    val authState: StateFlow<CommunityAuthState> = communityRepository.authState
    val quotaState: StateFlow<UploadQuotaStatus> = communityRepository.quotaState

    val blockedUsers: StateFlow<List<BlockedUserEntity>> = communityRepository.blockedUsers
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val reports: StateFlow<List<ReportEntry>> = communityRepository.reports
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _ui = MutableStateFlow(CommunityUiState())
    val ui: StateFlow<CommunityUiState> = _ui.asStateFlow()

    fun getUploadQuota(): UploadQuotaStatus = communityRepository.getQuotaStatus()

    fun refresh() {
        if (!isBackendConfigured) {
            _ui.update {
                it.copy(
                    statusMessage = "Backend optional — configure secrets to enable public community sync.",
                )
            }
            return
        }
        scope.launch {
            communityRepository.restoreSession()
            communityRepository.refreshBackendStatus()
            val feedRes = communityRepository.fetchApprovedFeed()
            if (feedRes.isSuccess) {
                _ui.update { it.copy(posts = feedRes.getOrThrow(), statusMessage = null) }
            } else {
                _ui.update {
                    it.copy(statusMessage = "Feed unavailable: ${feedRes.exceptionOrNull()?.message}")
                }
            }

            if (authState.value.isSignedIn) {
                communityRepository.fetchCurrentProfile()
                communityRepository.fetchMyUploads().onSuccess { mine ->
                    _ui.update { it.copy(myUploads = mine) }
                }
                if (authState.value.isModerator) {
                    communityRepository.fetchModerationQueue().onSuccess { q ->
                        _ui.update { it.copy(moderationQueue = q) }
                    }
                }
            } else {
                _ui.update { it.copy(myUploads = emptyList(), moderationQueue = emptyList()) }
            }
        }
    }

    fun signIn(email: String, password: String) {
        scope.launch {
            _ui.update { it.copy(isAuthBusy = true, statusMessage = null) }
            val res = communityRepository.signInWithEmail(email, password)
            _ui.update { it.copy(isAuthBusy = false) }
            if (res.isSuccess) {
                onToast("Signed in as ${res.getOrThrow().displayName ?: email}.")
                refresh()
            } else {
                val msg = res.exceptionOrNull()?.message ?: "Sign in failed."
                _ui.update { it.copy(statusMessage = msg) }
                onToast(msg)
            }
        }
    }

    fun signUp(email: String, password: String, displayName: String) {
        scope.launch {
            _ui.update { it.copy(isAuthBusy = true, statusMessage = null) }
            val res = communityRepository.signUpWithEmail(email, password, displayName)
            _ui.update { it.copy(isAuthBusy = false) }
            if (res.isSuccess) {
                val msg = res.getOrThrow()
                _ui.update { it.copy(statusMessage = msg) }
                onToast(msg)
                if (authState.value.isSignedIn) refresh()
            } else {
                val msg = res.exceptionOrNull()?.message ?: "Sign up failed."
                _ui.update { it.copy(statusMessage = msg) }
                onToast(msg)
            }
        }
    }

    fun signOut() {
        scope.launch {
            communityRepository.signOut()
            _ui.update { it.copy(myUploads = emptyList(), moderationQueue = emptyList(), statusMessage = "Signed out.") }
            onToast("Signed out.")
        }
    }

    fun publishUri(
        uri: Uri,
        title: String,
        description: String,
        categoryId: String,
        rightsAccepted: Boolean,
        termsAccepted: Boolean = true,
    ) {
        scope.launch {
            if (!isUploadsEnabled) {
                val msg = "Community uploads are disabled until backend secrets are configured."
                _ui.update { it.copy(statusMessage = msg) }
                onToast(msg)
                return@launch
            }
            if (!authState.value.isSignedIn) {
                val msg = "Sign in first to publish to the community feed."
                _ui.update { it.copy(statusMessage = msg) }
                onToast(msg)
                return@launch
            }
            if (!termsAccepted) {
                val msg = "Please accept the Terms of Use before uploading."
                _ui.update { it.copy(statusMessage = msg) }
                onToast(msg)
                return@launch
            }
            if (!rightsAccepted) {
                val msg = "Please confirm you own the rights before uploading."
                _ui.update { it.copy(statusMessage = msg) }
                onToast(msg)
                return@launch
            }

            _ui.update { it.copy(uploadProgress = 2, statusMessage = "Inspecting media…") }
            val importResult = mediaImporter.importUri(uri)
            if (importResult is ImportResult.Rejected) {
                _ui.update { it.copy(uploadProgress = null, statusMessage = importResult.reason) }
                onToast(importResult.reason)
                return@launch
            }
            val success = importResult as ImportResult.Success
            val localFile = success.entity.managedFilePath?.let { File(it) }
            val posterFile = success.posterPath?.let { File(it) }?.takeIf { it.exists() }
            if (localFile == null || !localFile.exists()) {
                _ui.update { it.copy(uploadProgress = null, statusMessage = "Could not stage selected file.") }
                return@launch
            }

            val uploadRes = try {
                communityRepository.publishWallpaperWithProgress(
                    request = PublishRequest(
                        file = localFile,
                        mimeType = success.entity.mimeType,
                        title = title,
                        description = description,
                        categoryId = categoryId,
                        width = success.entity.width,
                        height = success.entity.height,
                        durationMs = success.entity.durationMs,
                        attributionText = authState.value.displayName ?: "Creator",
                        rightsAccepted = true,
                        termsAccepted = true,
                        termsVersion = PublishRequest.CURRENT_TERMS_VERSION,
                        posterFile = posterFile,
                        posterMimeType = "image/jpeg",
                    ),
                    onProgress = { pct ->
                        _ui.update { it.copy(uploadProgress = pct, statusMessage = "Uploading to R2 ($pct%)…") }
                    },
                )
            } finally {
                // Remove temporary staging copy, any untouched _orig sibling, and poster copy
                WallpaperApplyManager.deleteManagedFileAndOriginal(localFile.absolutePath)
                posterFile?.let { runCatching { it.delete() } }
            }

            if (uploadRes.isSuccess) {
                val msg = "Submitted for moderation review. Check My Uploads for status."
                _ui.update { it.copy(uploadProgress = null, statusMessage = msg) }
                onToast(msg)
                refresh()
            } else {
                val msg = uploadRes.exceptionOrNull()?.message ?: "Upload failed."
                _ui.update { it.copy(uploadProgress = null, statusMessage = msg) }
                onToast(msg)
            }
        }
    }

    fun toggleLike(postId: String) {
        scope.launch {
            val res = communityRepository.toggleLike(postId)
            if (res.isSuccess) {
                val liked = res.getOrThrow()
                _ui.update { state ->
                    state.copy(
                        posts = state.posts.map { post ->
                            if (post.id == postId) {
                                post.copy(likesCount = (post.likesCount + if (liked) 1 else -1).coerceAtLeast(0))
                            } else {
                                post
                            }
                        },
                    )
                }
            } else {
                onToast(res.exceptionOrNull()?.message ?: "Could not update like.")
            }
        }
    }

    fun deletePost(postId: String) {
        scope.launch {
            val res = communityRepository.deleteOwnPost(postId)
            if (res.isSuccess) {
                onToast("Post deleted.")
                refresh()
            } else {
                onToast(res.exceptionOrNull()?.message ?: "Delete failed.")
            }
        }
    }

    fun moderatePost(targetId: String, action: String, reason: String) {
        scope.launch {
            val res = communityRepository.performModerationAction(targetId, action, reason)
            if (res.isSuccess) {
                onToast("Moderation updated: ${res.getOrThrow()}.")
                refresh()
            } else {
                onToast(res.exceptionOrNull()?.message ?: "Moderation action failed.")
            }
        }
    }

    fun submitReport(targetId: String, targetType: String, reason: String, details: String) {
        scope.launch {
            val entry = communityRepository.submitReport(targetId, targetType, reason, details)
            val msg = if (entry.status == "SUBMITTED") {
                "Report submitted to moderation queue."
            } else {
                "Report recorded locally (offline/unsigned mode)."
            }
            onToast(msg)
        }
    }

    fun blockUser(userId: String, displayName: String) {
        scope.launch {
            communityRepository.blockUser(userId, displayName)
            onToast("Blocked $displayName.")
        }
    }

    fun unblockUser(userId: String) {
        scope.launch {
            communityRepository.unblockUser(userId)
            onToast("Account unblocked.")
        }
    }
}
