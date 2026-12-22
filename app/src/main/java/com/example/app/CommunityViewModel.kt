package com.example.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.KromaApplication
import com.example.core.database.BlockedUserEntity
import com.example.domain.model.ReportEntry
import kotlinx.coroutines.flow.StateFlow

/**
 * Screen-scoped ViewModel wrapping [CommunityController] for community gallery, auth,
 * uploads, reports, and moderation flows.
 */
class CommunityViewModel(app: Application) : AndroidViewModel(app) {
    private val container = (app as KromaApplication).container

    val controller = CommunityController(
        app = app,
        scope = viewModelScope,
        communityRepository = container.communityRepository,
        mediaImporter = container.mediaImporter,
        onToast = container.messageBus::emit,
    )

    val blockedUsers: StateFlow<List<BlockedUserEntity>> = controller.blockedUsers
    val reports: StateFlow<List<ReportEntry>> = controller.reports
    val isBackendConfigured: Boolean get() = controller.isBackendConfigured
    val isUploadsEnabled: Boolean get() = controller.isUploadsEnabled

    fun submitReport(targetId: String, targetType: String, reason: String, details: String) {
        controller.submitReport(targetId, targetType, reason, details)
    }

    fun unblockUser(userId: String) {
        controller.unblockUser(userId)
    }
}
