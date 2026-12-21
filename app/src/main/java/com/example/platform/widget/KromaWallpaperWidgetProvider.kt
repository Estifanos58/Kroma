package com.example.platform.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.core.database.KromaDatabase
import com.example.data.local.toDomain
import com.example.platform.wallpaper.WallpaperApplyManager
import kotlinx.coroutines.runBlocking
import java.io.File

class KromaWallpaperWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        appWidgetIds.forEach { widgetId ->
            updateSingleWidget(context, appWidgetManager, widgetId, null, null)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_NEXT) {
            val pending = goAsync()
            Thread {
                try {
                    runBlocking {
                        val db = KromaDatabase.getInstance(context.applicationContext)
                        val schedule = db.playlistDao().getSchedule()?.toDomain()
                        val playlist = schedule?.let { db.playlistDao().getById(it.playlistId)?.toDomain() }
                        val candidateId = playlist?.itemIds?.shuffled()?.firstOrNull()
                        val entity = candidateId?.let { db.wallpaperDao().getById(it) }
                        val file = entity?.localFilePath?.let { File(it) }
                        if (entity != null && file != null && file.exists()) {
                            WallpaperApplyManager(context).applyStaticWallpaper(file, schedule.target)
                            requestRefresh(context, entity.title, file.absolutePath)
                        } else {
                            requestRefresh(context, "Kroma", null)
                        }
                    }
                } finally {
                    pending.finish()
                }
            }.start()
        }
    }

    companion object {
        const val ACTION_NEXT = "com.aistudio.kroma.vqnzxk.WIDGET_NEXT"

        fun requestRefresh(context: Context, title: String?, imagePath: String?) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, KromaWallpaperWidgetProvider::class.java))
            ids.forEach { id -> updateSingleWidget(context, manager, id, title, imagePath) }
        }

        private fun updateSingleWidget(
            context: Context,
            manager: AppWidgetManager,
            widgetId: Int,
            title: String?,
            imagePath: String?,
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_kroma_wallpaper)
            views.setTextViewText(R.id.widget_title, title?.ifBlank { "Kroma" } ?: context.getString(R.string.widget_empty_title))
            views.setTextViewText(
                R.id.widget_subtitle,
                if (imagePath != null) "Tap to open · Next to rotate" else context.getString(R.string.widget_empty_subtitle),
            )
            if (imagePath != null) {
                val bmp = WallpaperApplyManager.decodeBoundedBitmap(File(imagePath), maxDimension = 640)
                if (bmp != null) {
                    views.setImageViewBitmap(R.id.widget_preview_image, bmp)
                }
            }

            val openIntent = Intent(context, MainActivity::class.java)
            val openPi = PendingIntent.getActivity(
                context,
                0,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_root, openPi)

            val nextIntent = Intent(context, KromaWallpaperWidgetProvider::class.java).apply {
                action = ACTION_NEXT
            }
            val nextPi = PendingIntent.getBroadcast(
                context,
                1,
                nextIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_next_button, nextPi)

            manager.updateAppWidget(widgetId, views)
        }
    }
}
