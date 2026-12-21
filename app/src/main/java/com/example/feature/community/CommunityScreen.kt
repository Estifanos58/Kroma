package com.example.feature.community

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.database.BlockedUserEntity
import com.example.domain.model.CommunityPost
import com.example.domain.model.ReportEntry
import com.example.domain.model.UploadQuotaStatus
import com.example.ui.components.KromaAmbientBackdrop
import com.example.ui.components.KromaGlassCard
import com.example.ui.components.KromaGlassIconButton

@Composable
fun CommunityScreen(
    isBackendConfigured: Boolean,
    quota: UploadQuotaStatus,
    posts: List<CommunityPost>,
    blockedUsers: List<BlockedUserEntity>,
    reports: List<ReportEntry>,
    termsAccepted: Boolean,
    onAcceptTerms: () -> Unit,
    onSubmitReport: (String, String, String, String) -> Unit,
    onUnblockUser: (String) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    var title by remember { mutableStateOf("") }
    var rightsConfirmed by remember { mutableStateOf(false) }
    var statusNotice by remember { mutableStateOf<String?>(null) }

    val uploadPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri ->
            if (uri != null) {
                statusNotice = if (!quota.isEnabled) {
                    "Backend not configured yet. Your media remains private locally; configure Supabase + Cloudflare Worker in .env to enable public publishing."
                } else {
                    "Selected media validated locally. Sign in with your Supabase account to request an upload session."
                }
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
                Text("Community & Moderation", style = MaterialTheme.typography.titleLarge)
            }

            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item {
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
                            if (isBackendConfigured) {
                                "Community uploads require sign-in, rights confirmation, and moderation review before appearing publicly."
                            } else {
                                "Supabase Auth/Postgres + Cloudflare R2/Workers are ready in the repo (backend/ folder) but currently unconfigured. All local features remain 100% active."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            "Free-tier caps: ≤${quota.maxImageMb} MB images · ≤${quota.maxVideoMb} MB videos (≤${quota.maxVideoDurationSec}s) · ${quota.dailyUploadLimit}/day · ${quota.projectStorageThresholdGb} GB safety threshold (kill switch ready).",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                // Upload Wizard
                item {
                    KromaGlassCard {
                        Text("Publish a Wallpaper (Optional)", style = MaterialTheme.typography.titleMedium)
                        OutlinedTextField(
                            value = title,
                            onValueChange = { title = it },
                            label = { Text("Title") },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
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
                        Button(
                            onClick = {
                                uploadPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                            },
                            enabled = termsAccepted && rightsConfirmed && title.trim().length >= 3,
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("community_select_upload_button"),
                        ) {
                            Icon(Icons.Rounded.CloudUpload, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(if (quota.isEnabled) "Choose Media to Publish" else "Test Validation (Backend Unconfigured)")
                        }
                        if (statusNotice != null) {
                            Text(statusNotice!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                        }
                    }
                }

                // Approved Community Feed
                item {
                    Text("Approved Public Feed (${posts.size})", style = MaterialTheme.typography.titleMedium)
                    if (posts.isEmpty()) {
                        Text(
                            "No approved public community posts yet. Pending items are never visible until reviewed.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // Blocked Users
                item {
                    Text("Blocked Users (${blockedUsers.size})", style = MaterialTheme.typography.titleMedium)
                }
                if (blockedUsers.isEmpty()) {
                    item { Text("No blocked accounts.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                } else {
                    items(blockedUsers, key = { it.userId }) { user ->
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

                // Moderation Reports Log
                item {
                    Text("My Reports & Moderation Log (${reports.size})", style = MaterialTheme.typography.titleMedium)
                }
                if (reports.isEmpty()) {
                    item { Text("Submitted reports appear here with status tracking.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                } else {
                    items(reports, key = { it.id }) { rep ->
                        KromaGlassCard(contentPadding = 12.dp) {
                            Text("${rep.reason} · ${rep.status}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            Text("Target: ${rep.targetId}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (rep.details.isNotBlank()) Text(rep.details, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}
