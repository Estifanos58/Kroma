package com.example.feature.community

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.database.BlockedUserEntity
import com.example.data.repository.CommunityAuthState
import com.example.domain.model.CommunityPost
import com.example.domain.model.ReportEntry
import com.example.domain.model.UploadQuotaStatus
import com.example.ui.components.KromaAmbientBackdrop
import com.example.ui.components.KromaGlassCard
import com.example.ui.components.KromaGlassIconButton

@Composable
fun CommunityScreen(
    isBackendConfigured: Boolean,
    authState: CommunityAuthState,
    isAuthBusy: Boolean,
    quota: UploadQuotaStatus,
    posts: List<CommunityPost>,
    myUploads: List<CommunityPost>,
    moderationQueue: List<CommunityPost>,
    uploadProgress: Int?,
    statusMessage: String?,
    blockedUsers: List<BlockedUserEntity>,
    reports: List<ReportEntry>,
    termsAccepted: Boolean,
    onAcceptTerms: () -> Unit,
    onRefresh: () -> Unit,
    onSignIn: (String, String) -> Unit,
    onSignUp: (String, String, String) -> Unit,
    onSignOut: () -> Unit,
    onPublishUri: (Uri, String, String, String, Boolean, Boolean) -> Unit,
    onToggleLike: (String) -> Unit,
    onDeletePost: (String) -> Unit,
    onModeratePost: (String, String, String) -> Unit,
    onSubmitReport: (String, String, String, String) -> Unit,
    onBlockUser: (String, String) -> Unit,
    onUnblockUser: (String) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)

    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = buildList {
        add("Feed")
        add("Publish")
        add("My Uploads")
        add("Safety")
        if (authState.isModerator) add("Mod Queue")
    }

    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var categoryId by remember { mutableStateOf("photography") }
    var rightsConfirmed by remember { mutableStateOf(false) }

    val blockedIds = remember(blockedUsers) { blockedUsers.map { it.userId }.toSet() }
    val visibleFeed = remember(posts, blockedIds) { posts.filter { it.ownerId !in blockedIds } }

    LaunchedEffect(Unit) { onRefresh() }

    val uploadPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri ->
            if (uri != null) {
                onPublishUri(uri, title, description, categoryId, rightsConfirmed, termsAccepted)
            }
        },
    )

    KromaAmbientBackdrop {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                KromaGlassIconButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    onClick = onBack,
                    modifier = Modifier.testTag("community_back_button"),
                )
                Spacer(Modifier.width(6.dp))
                Text("Community & Moderation", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh community feed")
                }
            }

            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(tabs, key = { _, label -> label }, contentType = { _, _ -> "community_tab" }) { idx, label ->
                    FilterChip(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        label = { Text(label) },
                        shape = RoundedCornerShape(999.dp),
                    )
                }
            }

            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "community_status_card", contentType = "status_card") {
                    KromaGlassCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (isBackendConfigured) "Backend Connected" else "Local-Only Mode (Backend Optional)",
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                        Text(
                            "Free-tier limits: ≤${quota.maxImageMb} MB images · ≤${quota.maxVideoMb} MB videos (≤${quota.maxVideoDurationSec}s) · ${quota.uploadsUsedToday}/${quota.dailyUploadLimit} used today · ${quota.projectStorageThresholdGb} GB cap.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        if (!statusMessage.isNullOrBlank()) {
                            Text(statusMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                        }
                    }
                }

                when (tabs.getOrNull(selectedTab)) {
                    "Feed" -> {
                        if (visibleFeed.isEmpty()) {
                            item(key = "community_feed_empty", contentType = "empty_note") {
                                Text(
                                    if (isBackendConfigured) {
                                        "No approved public community posts yet. Pending items remain hidden until reviewed."
                                    } else {
                                        "Configure SUPABASE_URL, SUPABASE_ANON_KEY, and COMMUNITY_WORKER_URL in AI Studio Secrets / .env to connect the live community feed."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        } else {
                            items(visibleFeed, key = { it.id }, contentType = { "community_post" }) { post ->
                                CommunityPostCard(
                                    post = post,
                                    showStatus = false,
                                    showDelete = post.ownerId == authState.userId,
                                    showModerationActions = false,
                                    onLike = { onToggleLike(post.id) },
                                    onReport = { onSubmitReport(post.id, "wallpaper", "Community report", "Flagged from feed") },
                                    onBlock = { onBlockUser(post.ownerId, post.ownerName) },
                                    onDelete = { onDeletePost(post.id) },
                                    onApprove = {},
                                    onReject = {},
                                )
                            }
                        }
                    }

                    "Publish" -> {
                        item(key = "community_publish_auth", contentType = "auth_card") {
                            CommunityAuthCard(
                                authState = authState,
                                isBackendConfigured = isBackendConfigured,
                                isAuthBusy = isAuthBusy,
                                onSignIn = onSignIn,
                                onSignUp = onSignUp,
                                onSignOut = onSignOut,
                            )
                        }
                        item(key = "community_publish_form", contentType = "publish_form") {
                            KromaGlassCard {
                                Text("Publish a Wallpaper", style = MaterialTheme.typography.titleMedium)
                                OutlinedTextField(
                                    value = title,
                                    onValueChange = { title = it },
                                    label = { Text("Title (3+ chars)") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                OutlinedTextField(
                                    value = description,
                                    onValueChange = { description = it },
                                    label = { Text("Description (optional)") },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(checked = termsAccepted, onCheckedChange = { if (it) onAcceptTerms() })
                                    Text("I accept the Terms of Use & Upload Policy", style = MaterialTheme.typography.bodySmall)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(checked = rightsConfirmed, onCheckedChange = { rightsConfirmed = it })
                                    Text("I own or have permission to share this work publicly", style = MaterialTheme.typography.bodySmall)
                                }
                                Text(
                                    "Video uploads automatically generate and upload a poster preview frame.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (uploadProgress != null) {
                                    LinearProgressIndicator(progress = { uploadProgress / 100f }, modifier = Modifier.fillMaxWidth())
                                    Text("Uploading… $uploadProgress%", style = MaterialTheme.typography.labelSmall)
                                }
                                Button(
                                    onClick = {
                                        uploadPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                                    },
                                    enabled = termsAccepted && rightsConfirmed && title.trim().length >= 3 && uploadProgress == null,
                                    shape = RoundedCornerShape(999.dp),
                                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("community_select_upload_button"),
                                ) {
                                    Icon(Icons.Rounded.CloudUpload, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text(if (quota.isEnabled && authState.isSignedIn) "Choose Media & Publish to R2" else "Choose Media (Sign In / Backend Required)")
                                }
                            }
                        }
                    }

                    "My Uploads" -> {
                        if (!authState.isSignedIn) {
                            item(key = "community_uploads_auth", contentType = "auth_card") {
                                CommunityAuthCard(authState, isBackendConfigured, isAuthBusy, onSignIn, onSignUp, onSignOut)
                            }
                        } else if (myUploads.isEmpty()) {
                            item(key = "community_uploads_empty", contentType = "empty_note") {
                                Text("You have not submitted any community uploads yet.", style = MaterialTheme.typography.bodySmall)
                            }
                        } else {
                            items(myUploads, key = { it.id }, contentType = { "community_post" }) { post ->
                                CommunityPostCard(
                                    post = post,
                                    showStatus = true,
                                    showDelete = true,
                                    showModerationActions = false,
                                    onLike = { onToggleLike(post.id) },
                                    onReport = {},
                                    onBlock = {},
                                    onDelete = { onDeletePost(post.id) },
                                    onApprove = {},
                                    onReject = {},
                                )
                            }
                        }
                    }

                    "Safety" -> {
                        item(key = "community_blocked_header", contentType = "section_header") {
                            Text("Blocked Users (${blockedUsers.size})", style = MaterialTheme.typography.titleMedium)
                        }
                        if (blockedUsers.isEmpty()) {
                            item(key = "community_blocked_empty", contentType = "empty_note") {
                                Text("No blocked accounts.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        } else {
                            items(blockedUsers, key = { it.userId }, contentType = { "blocked_user_row" }) { user ->
                                KromaGlassCard(contentPadding = 12.dp) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Rounded.Block, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                                        Spacer(Modifier.width(10.dp))
                                        Text(user.displayName, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                        OutlinedButton(onClick = { onUnblockUser(user.userId) }, shape = RoundedCornerShape(999.dp)) { Text("Unblock") }
                                    }
                                }
                            }
                        }
                        item(key = "community_reports_header", contentType = "section_header") {
                            Text("My Reports & Moderation Log (${reports.size})", style = MaterialTheme.typography.titleMedium)
                        }
                        if (reports.isEmpty()) {
                            item(key = "community_reports_empty", contentType = "empty_note") {
                                Text("Submitted reports appear here with status tracking.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        } else {
                            items(reports, key = { it.id }, contentType = { "report_row" }) { rep ->
                                KromaGlassCard(contentPadding = 12.dp) {
                                    Text("${rep.reason} · ${rep.status}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                    Text("Target: ${rep.targetId}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    if (rep.details.isNotBlank()) Text(rep.details, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }

                    "Mod Queue" -> {
                        if (moderationQueue.isEmpty()) {
                            item(key = "community_mod_empty", contentType = "empty_note") {
                                Text("Moderation queue is clear.", style = MaterialTheme.typography.bodySmall)
                            }
                        } else {
                            items(moderationQueue, key = { it.id }, contentType = { "community_post" }) { post ->
                                CommunityPostCard(
                                    post = post,
                                    showStatus = true,
                                    showDelete = false,
                                    showModerationActions = true,
                                    onLike = {},
                                    onReport = {},
                                    onBlock = {},
                                    onDelete = {},
                                    onApprove = { onModeratePost(post.id, "APPROVE", "Approved by moderator") },
                                    onReject = { onModeratePost(post.id, "REJECT", "Rejected during moderation review") },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
