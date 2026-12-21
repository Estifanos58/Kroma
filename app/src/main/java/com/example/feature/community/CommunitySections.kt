package com.example.feature.community

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.repository.CommunityAuthState
import com.example.domain.model.CommunityPost
import com.example.ui.components.KromaGlassCard

@Composable
internal fun CommunityAuthCard(
    authState: CommunityAuthState,
    isBackendConfigured: Boolean,
    isAuthBusy: Boolean,
    onSignIn: (String, String) -> Unit,
    onSignUp: (String, String, String) -> Unit,
    onSignOut: () -> Unit,
) {
    var isSignUpMode by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }

    KromaGlassCard {
        if (authState.isSignedIn) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Person, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(authState.displayName ?: "Creator", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "${authState.email.orEmpty()} · Role: ${authState.role}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedButton(onClick = onSignOut, shape = RoundedCornerShape(999.dp)) {
                    Icon(Icons.Rounded.Logout, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Sign Out")
                }
            }
        } else if (!isBackendConfigured) {
            Text(
                "Sign-in activates once SUPABASE_URL, SUPABASE_ANON_KEY, and COMMUNITY_WORKER_URL are configured via AI Studio Secrets / .env.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Text(
                if (isSignUpMode) "Create Creator Account" else "Sign In to Publish & Moderate",
                style = MaterialTheme.typography.titleMedium,
            )
            if (isSignUpMode) {
                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text("Display name") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                label = { Text("Email") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().testTag("community_auth_email"),
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Password") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().testTag("community_auth_password"),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = { isSignUpMode = !isSignUpMode }) {
                    Text(if (isSignUpMode) "Have an account? Sign in" else "Need an account? Sign up")
                }
                Button(
                    onClick = {
                        if (isSignUpMode) onSignUp(email, password, displayName)
                        else onSignIn(email, password)
                    },
                    enabled = !isAuthBusy && email.contains("@") && password.length >= 6,
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.height(48.dp).testTag("community_auth_submit"),
                ) {
                    Text(if (isSignUpMode) "Sign Up" else "Sign In")
                }
            }
        }
    }
}

@Composable
internal fun CommunityPostCard(
    post: CommunityPost,
    showStatus: Boolean,
    showDelete: Boolean,
    showModerationActions: Boolean,
    onLike: () -> Unit,
    onReport: () -> Unit,
    onBlock: () -> Unit,
    onDelete: () -> Unit,
    onApprove: () -> Unit,
    onReject: () -> Unit,
) {
    KromaGlassCard(contentPadding = 12.dp) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (post.previewUrl.isNotBlank()) {
                AsyncImage(
                    model = post.previewUrl,
                    contentDescription = post.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(72.dp).clip(RoundedCornerShape(14.dp)),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(post.title, style = MaterialTheme.typography.titleSmall)
                Text(
                    "by ${post.ownerName} · ${post.licenseName}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (showStatus) {
                    Text(
                        "Status: ${post.moderationStatus.name}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (post.description.isNotBlank()) {
                    Text(post.description, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showModerationActions) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onApprove,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.height(48.dp),
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Approve")
                    }
                    OutlinedButton(
                        onClick = onReject,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.height(48.dp),
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Reject")
                    }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onLike) {
                        Icon(Icons.Rounded.Favorite, contentDescription = "Like post", modifier = Modifier.size(18.dp))
                    }
                    Text("${post.likesCount}", style = MaterialTheme.typography.labelMedium)
                    IconButton(onClick = onReport) {
                        Icon(Icons.Rounded.Flag, contentDescription = "Report post", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onBlock) {
                        Icon(Icons.Rounded.Block, contentDescription = "Block creator", modifier = Modifier.size(18.dp))
                    }
                }
            }
            if (showDelete) {
                IconButton(onClick = onDelete) {
                    Icon(Icons.Rounded.Delete, contentDescription = "Delete upload", tint = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}
