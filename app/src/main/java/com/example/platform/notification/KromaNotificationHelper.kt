package com.example.platform.notification

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.domain.model.AppSettings
import com.example.domain.policy.RotationLogic
import java.util.Calendar

class KromaNotificationHelper(private val context: Context) {

    companion object {
        const val CHANNEL_DOWNLOADS = "kroma_downloads"
        const val CHANNEL_DAILY = "kroma_daily"
        const val CHANNEL_ROTATION = "kroma_rotation"
    }

    fun ensureChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channels = listOf(
                NotificationChannel(
                    CHANNEL_DOWNLOADS,
                    context.getString(R.string.notification_channel_downloads),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = context.getString(R.string.notification_channel_downloads_desc)
                },
                NotificationChannel(
                    CHANNEL_DAILY,
                    context.getString(R.string.notification_channel_daily),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    description = context.getString(R.string.notification_channel_daily_desc)
                },
                NotificationChannel(
                    CHANNEL_ROTATION,
                    context.getString(R.string.notification_channel_rotation),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = context.getString(R.string.notification_channel_rotation_desc)
                },
            )
            channels.forEach { nm.createNotificationChannel(it) }
        }
    }

    fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun canNotify(settings: AppSettings, categoryEnabled: Boolean): Boolean {
        if (!categoryEnabled || !hasNotificationPermission()) return false
        if (settings.quietHoursEnabled) {
            val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            if (RotationLogic.isInQuietHours(hour, settings.quietHoursStart, settings.quietHoursEnd)) {
                return false
            }
        }
        return true
    }

    fun notifyDownloadCompleted(settings: AppSettings, title: String) {
        if (!canNotify(settings, settings.notificationsDownloads)) return
        post(
            channelId = CHANNEL_DOWNLOADS,
            id = title.hashCode(),
            title = "Download complete",
            body = "$title is ready offline.",
        )
    }

    fun notifyDownloadFailed(settings: AppSettings, title: String, reason: String) {
        if (!canNotify(settings, settings.notificationsDownloads)) return
        post(
            channelId = CHANNEL_DOWNLOADS,
            id = title.hashCode(),
            title = "Download failed",
            body = "$title — $reason",
        )
    }

    fun notifyRotationApplied(settings: AppSettings, title: String) {
        if (!canNotify(settings, settings.notificationsRotation)) return
        post(
            channelId = CHANNEL_ROTATION,
            id = 4001,
            title = "Wallpaper rotated",
            body = "Now showing \"$title\".",
        )
    }

    private fun post(channelId: String, id: Int, title: String, body: String) {
        ensureChannels()
        val intent = Intent(context, MainActivity::class.java)
        val pi = PendingIntent.getActivity(
            context,
            id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notif = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        if (!hasNotificationPermission()) return
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        try {
            manager.notify(id, notif)
        } catch (_: SecurityException) {
            // Permission revoked concurrently; fail silently.
        }
    }
}
