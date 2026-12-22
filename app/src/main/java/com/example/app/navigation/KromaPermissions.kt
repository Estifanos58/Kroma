package com.example.app.navigation

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * Type-safe representation of launcher shortcut / deep-link intents handled by Kroma.
 */
sealed interface ShortcutDestination {
    data object Favorites : ShortcutDestination
    data object RandomWallpaper : ShortcutDestination
    data object ImportMedia : ShortcutDestination
}

object KromaDeepLinks {
    const val EXTRA_SHORTCUT = "kroma_shortcut"

    fun parseShortcut(intent: Intent?): ShortcutDestination? =
        when (intent?.getStringExtra(EXTRA_SHORTCUT)) {
            "favorites" -> ShortcutDestination.Favorites
            "random" -> ShortcutDestination.RandomWallpaper
            "import" -> ShortcutDestination.ImportMedia
            else -> null
        }
}

/**
 * Runtime permission helpers kept outside Activity so UI and navigation layers remain focused.
 */
object KromaPermissions {
    fun notificationPermissionOrNull(): String? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.POST_NOTIFICATIONS
        } else {
            null
        }

    fun hasNotificationPermission(context: Context): Boolean {
        val permission = notificationPermissionOrNull() ?: return true
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }
}
