package com.example.feature.settings

import android.Manifest
import android.app.StatusBarManager
import android.content.ComponentName
import android.graphics.drawable.Icon
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.example.R
import com.example.platform.tile.KromaRotateTileService
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.MotionPhotosOn
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.repository.KeyedProviderType
import com.example.data.repository.ProviderApiKeysStatus
import com.example.domain.model.AppSettings
import com.example.domain.model.DownloadQuality
import com.example.domain.model.GridDensity
import com.example.domain.model.RotationSchedule
import com.example.domain.model.ThemeMode
import com.example.domain.model.WallpaperTarget
import com.example.domain.model.formatBytes
import com.example.domain.policy.RotationLogic
import com.example.ui.components.KromaAmbientBackdrop
import com.example.ui.components.KromaGlassCard
import com.example.ui.components.ParallaxStrengthControlBlock
import com.example.ui.components.rememberParallaxSensorType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    schedule: RotationSchedule?,
    cacheBytes: Long,
    managedStorageBytes: Long,
    communityConfigured: Boolean,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetDynamicColor: (Boolean) -> Unit,
    onSetGridDensity: (GridDensity) -> Unit,
    onSetDownloadQuality: (DownloadQuality) -> Unit,
    onSetWifiOnly: (Boolean) -> Unit,
    onSetPreferredTarget: (WallpaperTarget) -> Unit,
    onOpenAutoChanger: () -> Unit,
    onSetNotificationDownloads: (Boolean) -> Unit,
    onSetNotificationDaily: (Boolean) -> Unit,
    onSetNotificationRotation: (Boolean) -> Unit,
    onSetQuietHours: (Boolean, Int, Int) -> Unit,
    onSetParallax: (Boolean, Float, Boolean) -> Unit,
    onClearCache: () -> Unit,
    onOpenCommunity: () -> Unit,
    lockSchedule: RotationSchedule? = null,
    providerKeysStatus: ProviderApiKeysStatus = ProviderApiKeysStatus(),
    onSaveProviderApiKey: (KeyedProviderType, String) -> Unit = { _, _ -> },
    onRemoveProviderApiKey: (KeyedProviderType) -> Unit = {},
    onSetLiveDoubleTapRotate: (Boolean) -> Unit = {},
    showAmbientBackdrop: Boolean = true,
    modifier: Modifier = Modifier,
) {
    var activeLegalDialog by remember { mutableStateOf<String?>(null) }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { granted ->
            if (granted) onSetNotificationDaily(true)
        },
    )

    KromaAmbientBackdrop(modifier = modifier, enabled = showAmbientBackdrop) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().testTag("settings_list"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "settings_header", contentType = "header") {
                Column(
                    modifier = Modifier.statusBarsPadding().padding(horizontal = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = "Settings",
                        style = MaterialTheme.typography.displayMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "Appearance, storage, motion & privacy",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Appearance
            item(key = "settings_appearance", contentType = "card") {
                SettingsCard("Appearance & Layout", Icons.Rounded.Palette) {
                    Text("Theme", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemeMode.entries.forEach { mode ->
                            SettingsPillChip(
                                selected = settings.themeMode == mode,
                                label = mode.label,
                                onClick = { onSetThemeMode(mode) },
                                modifier = Modifier.testTag("theme_chip_${mode.name}"),
                            )
                        }
                    }
                    SettingsSwitch("Material You dynamic color", "Uses wallpaper palette on Android 12+", settings.dynamicColor, onSetDynamicColor)
                    Text("Gallery grid density", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GridDensity.entries.forEach { d ->
                            SettingsPillChip(
                                selected = settings.gridDensity == d,
                                label = d.label,
                                onClick = { onSetGridDensity(d) },
                            )
                        }
                    }
                }
            }

            // Auto-Rotation Summary & Quick Tile
            item(key = "settings_auto_rotation", contentType = "card") {
                val fmt = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }
                fun summaryFor(slotSchedule: RotationSchedule?): String = when {
                    slotSchedule == null || !slotSchedule.enabled -> "Off"
                    slotSchedule.paused -> "Paused · ${slotSchedule.interval.label}"
                    else -> {
                        val next = slotSchedule.nextApproximateRunAt
                        if (next != null) {
                            "${slotSchedule.interval.label} · ${RotationLogic.formatRemainingDuration(next)} (${fmt.format(Date(next))})"
                        } else {
                            "Active · ${slotSchedule.interval.label}"
                        }
                    }
                }
                SettingsCard("Auto-Rotation", Icons.Rounded.AutoMode) {
                    StatusRow("Home Screen", summaryFor(schedule))
                    StatusRow("Lock Screen", summaryFor(lockSchedule))
                    Text(
                        text = "Manage independent Home & Lock schedules, AMOLED filters, playlists, and active windows in Auto-Rotation.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = onOpenAutoChanger,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("open_auto_changer_button"),
                    ) {
                        Text("Configure Auto-Rotation")
                    }
                    val tileContext = LocalContext.current
                    val tileLabel = stringResource(R.string.qs_tile_rotate_label)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        OutlinedButton(
                            onClick = {
                                val sbm = tileContext.getSystemService(StatusBarManager::class.java)
                                val component = ComponentName(tileContext, KromaRotateTileService::class.java)
                                val icon = Icon.createWithResource(tileContext, R.drawable.ic_qs_rotate)
                                sbm?.requestAddTileService(
                                    component,
                                    tileLabel,
                                    icon,
                                    tileContext.mainExecutor,
                                ) { resultCode ->
                                    val msg = when (resultCode) {
                                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> "Added Rotate Wallpaper tile to Quick Settings."
                                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> "Rotate Wallpaper tile is already in Quick Settings."
                                        else -> "Tile request dismissed."
                                    }
                                    Toast.makeText(tileContext, msg, Toast.LENGTH_SHORT).show()
                                }
                            },
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.40f)),
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("add_qs_tile_button"),
                        ) {
                            Text("Add Quick Settings Tile")
                        }
                    } else {
                        Text(
                            text = "Tip: Pull down Quick Settings and tap Edit to add \"Rotate Wallpaper\".",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Media & Storage
            item(key = "settings_media_storage", contentType = "card") {
                SettingsCard("Media, Downloads & Storage", Icons.Rounded.Storage) {
                    Text("Default download quality", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DownloadQuality.entries.forEach { q ->
                            SettingsPillChip(
                                selected = settings.defaultDownloadQuality == q,
                                label = q.label,
                                onClick = { onSetDownloadQuality(q) },
                            )
                        }
                    }
                    Text("Preferred wallpaper target", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        WallpaperTarget.entries.forEach { t ->
                            SettingsPillChip(
                                selected = settings.preferredTarget == t,
                                label = t.name.lowercase().replaceFirstChar { it.uppercase() },
                                onClick = { onSetPreferredTarget(t) },
                            )
                        }
                    }
                    SettingsSwitch("Wi-Fi only downloads", "Protects mobile data on large files and videos", settings.wifiOnlyDownloads, onSetWifiOnly)
                    Text("Managed imports & downloads: ${formatBytes(managedStorageBytes)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Disposable thumbnail cache: ${formatBytes(cacheBytes)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedButton(
                        onClick = onClearCache,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.16f)),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("clear_cache_button"),
                    ) {
                        Text("Clear Disposable Cache Only")
                    }
                }
            }

            // Live & Parallax Controls
            item(key = "settings_parallax", contentType = "card") {
                val sensorType = rememberParallaxSensorType()
                SettingsCard("Live & Parallax Motion", Icons.Rounded.MotionPhotosOn) {
                    SettingsSwitch(
                        title = "Enable parallax depth",
                        subtitle = "Gyroscope-driven tilt & scroll effect on still live wallpapers",
                        checked = settings.parallaxEnabled,
                        onChange = { onSetParallax(it, settings.parallaxIntensity, settings.parallaxBatterySaver) },
                        testTag = "parallax_enable_switch",
                    )
                    SettingsSwitch(
                        title = "Battery-saving mode",
                        subtitle = "Pauses gyroscope sensor tracking when active",
                        checked = settings.parallaxBatterySaver,
                        onChange = { onSetParallax(settings.parallaxEnabled, settings.parallaxIntensity, it) },
                        testTag = "parallax_battery_saver_switch",
                    )
                    ParallaxStrengthControlBlock(
                        intensity = settings.parallaxIntensity,
                        enabled = settings.parallaxEnabled,
                        batterySaver = settings.parallaxBatterySaver,
                        sensorType = sensorType,
                        onIntensityChange = { next ->
                            onSetParallax(settings.parallaxEnabled, next, settings.parallaxBatterySaver)
                        },
                    )
                    SettingsSwitch(
                        title = "Double-tap live wallpaper to rotate",
                        subtitle = "Crossfades to the next local wallpaper on your Home screen",
                        checked = settings.liveDoubleTapRotate,
                        onChange = onSetLiveDoubleTapRotate,
                        testTag = "live_double_tap_rotate_switch",
                    )
                }
            }

            // Notifications & Quiet Hours
            item(key = "settings_notifications", contentType = "card") {
                SettingsCard("Notifications & Quiet Hours", Icons.Rounded.Notifications) {
                    SettingsSwitch("Download alerts", "Complete & failure updates", settings.notificationsDownloads, onSetNotificationDownloads)
                    SettingsSwitch(
                        title = "Daily wallpaper reminder",
                        subtitle = "Optional discovery prompt (off by default)",
                        checked = settings.notificationsDaily,
                        onChange = { enabled ->
                            if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                onSetNotificationDaily(enabled)
                            }
                        },
                    )
                    SettingsSwitch(
                        title = "Quiet hours (${settings.quietHoursStart}:00 – ${settings.quietHoursEnd}:00)",
                        subtitle = "Suppresses non-urgent alerts overnight",
                        checked = settings.quietHoursEnabled,
                        onChange = {
                            onSetQuietHours(it, settings.quietHoursStart, settings.quietHoursEnd)
                        },
                    )
                }
            }

            // Provider API Keys (device-local Keystore encryption)
            item(key = "settings_provider_keys", contentType = "card") {
                SettingsCard(
                    title = "Provider API Keys",
                    icon = Icons.Rounded.Key,
                    modifier = Modifier.testTag("settings_provider_api_keys_card"),
                ) {
                    Text(
                        text = "Optional keys are encrypted locally on this device using Android Keystore. When a key is missing, that integration stays disabled.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    ProviderApiKeyEditorBlock(
                        title = "Smithsonian Open Access",
                        helperText = "Optional free api.data.gov key for Smithsonian CC0 open collection search.",
                        isConfigured = providerKeysStatus.smithsonianConfigured,
                        keyHint = providerKeysStatus.smithsonianHint,
                        inputTag = "smithsonian_api_key_input",
                        toggleVisibilityTag = "smithsonian_api_key_visibility_toggle",
                        saveTag = "smithsonian_api_key_save",
                        removeTag = "smithsonian_api_key_remove",
                        statusTag = "smithsonian_api_key_status",
                        onSave = { onSaveProviderApiKey(KeyedProviderType.SMITHSONIAN, it) },
                        onRemove = { onRemoveProviderApiKey(KeyedProviderType.SMITHSONIAN) },
                    )
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                    ProviderApiKeyEditorBlock(
                        title = "Europeana",
                        helperText = "Optional free Europeana wskey for European cultural heritage open media.",
                        isConfigured = providerKeysStatus.europeanaConfigured,
                        keyHint = providerKeysStatus.europeanaHint,
                        inputTag = "europeana_api_key_input",
                        toggleVisibilityTag = "europeana_api_key_visibility_toggle",
                        saveTag = "europeana_api_key_save",
                        removeTag = "europeana_api_key_remove",
                        statusTag = "europeana_api_key_status",
                        onSave = { onSaveProviderApiKey(KeyedProviderType.EUROPEANA, it) },
                        onRemove = { onRemoveProviderApiKey(KeyedProviderType.EUROPEANA) },
                    )
                }
            }

            // Sources & Community status
            item(key = "settings_sources", contentType = "card") {
                SettingsCard("Open-Media Sources & Backend", Icons.Rounded.CloudQueue) {
                    StatusRow("Openverse (Images)", "Live · Keyless")
                    StatusRow("Wikimedia Commons (Images/Video)", "Live · Keyless")
                    StatusRow("NASA Images & Video Library", "Live · Keyless")
                    StatusRow(
                        "Smithsonian Open Access",
                        if (providerKeysStatus.smithsonianConfigured) "Configured (device-local)" else "Disabled · Key missing",
                    )
                    StatusRow(
                        "Europeana API",
                        if (providerKeysStatus.europeanaConfigured) "Configured (device-local)" else "Disabled · Key missing",
                    )
                    StatusRow("Community Backend", if (communityConfigured) "Configured" else "Optional (disabled)")
                    OutlinedButton(
                        onClick = onOpenCommunity,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.16f)),
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) {
                        Text("Open Community & Moderation")
                    }
                }
            }

            // Privacy, Legal & About
            item(key = "settings_about", contentType = "card") {
                SettingsCard("Privacy, Terms & About Kroma", Icons.Rounded.Shield) {
                    Text("Kroma v1.0.0 · Free & local-first · No ads or tracking SDKs.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("AI wallpaper generation is deferred to a future release.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                    Spacer(Modifier.height(4.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { activeLegalDialog = "privacy" }) { Text("Privacy Policy") }
                        TextButton(onClick = { activeLegalDialog = "terms" }) { Text("Terms & Upload Policy") }
                        TextButton(onClick = { activeLegalDialog = "licenses" }) { Text("Open Source & Media Rights") }
                        TextButton(onClick = { activeLegalDialog = "takedown" }) { Text("Copyright / Takedown") }
                    }
                }
            }
        }
    }

    activeLegalDialog?.let { topic ->
        val (title, body) = when (topic) {
            "privacy" -> "Privacy Policy" to "All favorites, collections, imports, edits, and schedules stay locally on your device. External search queries are sent only to selected open-media providers (Openverse, Wikimedia Commons, NASA) without any account identity. Kroma includes no behavioral tracking or ad SDKs. Exported JPEG derivatives strip GPS EXIF metadata by default."
            "terms" -> "Terms & Upload Policy" to "Personal imports stay private on your device. Optional community publishing requires voluntary sign-in, rights confirmation, and moderation approval before appearing publicly. Illegal, exploitative, hateful, violent extremist, or infringing content is strictly prohibited. You may report content, block users, or delete your own submissions."
            "licenses" -> "Open Source & Media Rights" to "Kroma enforces an allow-list for external media: Public Domain, CC0, CC BY, and CC BY-SA (with explicit attribution & ShareAlike notices). Non-commercial (NC), No-Derivatives (ND), and unknown-rights items are excluded by default. Unapproved APIs (Pexels, Unsplash, Pixabay) and scraping are never used."
            else -> "Copyright & Takedown" to "To request removal of an item or report a rights issue, use the in-app Report button on any wallpaper detail screen. Reports create a traceable moderation record. For external third-party media, please also contact the original source archive linked on the wallpaper's provenance card."
        }
        AlertDialog(
            onDismissRequest = { activeLegalDialog = null },
            title = { Text(title) },
            text = { Text(body, style = MaterialTheme.typography.bodySmall) },
            confirmButton = { Button(onClick = { activeLegalDialog = null }) { Text("Done") } },
        )
    }
}

@Composable
private fun SettingsCard(
    title: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    KromaGlassCard(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(19.dp),
            )
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        }
        content()
    }
}

@Composable
private fun ProviderApiKeyEditorBlock(
    title: String,
    helperText: String,
    isConfigured: Boolean,
    keyHint: String?,
    inputTag: String,
    toggleVisibilityTag: String,
    saveTag: String,
    removeTag: String,
    statusTag: String,
    onSave: (String) -> Unit,
    onRemove: () -> Unit,
) {
    var draftKey by remember(title, isConfigured, keyHint) { mutableStateOf("") }
    var showPlaintext by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
            )
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = if (isConfigured) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                },
                modifier = Modifier.semantics(mergeDescendants = true) {}.testTag(statusTag),
            ) {
                val badgeText = when {
                    isConfigured && !keyHint.isNullOrBlank() && keyHint != "Configured" -> "Configured · $keyHint"
                    isConfigured -> "Configured"
                    else -> "Disabled"
                }
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isConfigured) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
        Text(
            text = helperText,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = draftKey,
            onValueChange = { draftKey = it },
            singleLine = true,
            label = { Text(if (isConfigured) "Update API key" else "Enter API key") },
            placeholder = { Text(if (isConfigured) "Paste new key to replace stored key" else "Paste API key") },
            visualTransformation = if (showPlaintext) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done,
            ),
            trailingIcon = {
                IconButton(
                    onClick = { showPlaintext = !showPlaintext },
                    modifier = Modifier.testTag(toggleVisibilityTag),
                ) {
                    Icon(
                        imageVector = if (showPlaintext) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = if (showPlaintext) "Hide API key" else "Show API key",
                    )
                }
            },
            modifier = Modifier.fillMaxWidth().testTag(inputTag),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = {
                    val trimmed = draftKey.trim()
                    if (trimmed.isNotEmpty()) {
                        onSave(trimmed)
                        draftKey = ""
                        showPlaintext = false
                    }
                },
                enabled = draftKey.isNotBlank(),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier.weight(1f).height(48.dp).testTag(saveTag),
            ) {
                Text(if (isConfigured) "Update Key" else "Save Key")
            }
            OutlinedButton(
                onClick = {
                    draftKey = ""
                    showPlaintext = false
                    onRemove()
                },
                enabled = isConfigured,
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.16f)),
                modifier = Modifier.height(48.dp).testTag(removeTag),
            ) {
                Text("Remove")
            }
        }
    }
}

@Composable
private fun SettingsPillChip(
    selected: Boolean,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        shape = RoundedCornerShape(999.dp),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.20f),
            selectedLabelColor = MaterialTheme.colorScheme.primary,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = Color.White.copy(alpha = 0.12f),
            selectedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
        ),
        modifier = modifier,
    )
}

@Composable
private fun SettingsSwitch(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    testTag: String? = null,
) {
    val rowModifier = Modifier
        .fillMaxWidth()
        .clickable { onChange(!checked) }
        .padding(vertical = 2.dp)
        .let { if (testTag != null) it.testTag(testTag) else it }
    Row(
        modifier = rowModifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun StatusRow(label: String, status: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall)
        Text(status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
    }
}
