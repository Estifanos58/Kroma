package com.example.platform.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.example.MainActivity
import com.example.platform.scheduling.RotationExecutionOutcome
import com.example.platform.scheduling.WallpaperRotationWorker
import com.example.platform.wallpaper.WallpaperApplyManager
import java.io.File

/**
 * Jetpack Glance home-screen widget displaying the latest wallpaper preview with
 * one-tap open and instant Home-screen rotation actions.
 */
class KromaGlanceWidget : GlanceAppWidget() {

    override val stateDefinition = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            val title = currentState(key = KEY_TITLE) ?: "Kroma"
            val imagePath = currentState(key = KEY_IMAGE_PATH)
            WidgetContent(title = title, imagePath = imagePath)
        }
    }

    @Composable
    private fun WidgetContent(title: String, imagePath: String?) {
        val previewBitmap = imagePath?.let { path ->
            val file = File(path)
            if (file.exists()) WallpaperApplyManager.decodeBoundedBitmap(file, maxDimension = 540) else null
        }

        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .cornerRadius(22.dp)
                .background(Color(0xFF0A0D12))
                .clickable(actionStartActivity<MainActivity>()),
        ) {
            if (previewBitmap != null) {
                Image(
                    provider = ImageProvider(previewBitmap),
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = GlanceModifier.fillMaxSize(),
                )
            }
            Column(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .background(Color(0x78000000))
                    .padding(14.dp),
                verticalAlignment = Alignment.Vertical.Bottom,
            ) {
                Text(
                    text = title.ifBlank { "Kroma" },
                    style = TextStyle(
                        color = ColorProvider(Color.White),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                )
                Spacer(modifier = GlanceModifier.height(4.dp))
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Vertical.CenterVertically,
                ) {
                    Text(
                        text = if (previewBitmap != null) "Tap to open" else "Open library",
                        style = TextStyle(
                            color = ColorProvider(Color(0xCCFFFFFF)),
                            fontSize = 11.sp,
                        ),
                        modifier = GlanceModifier.defaultWeight(),
                    )
                    Spacer(modifier = GlanceModifier.width(8.dp))
                    Box(
                        modifier = GlanceModifier
                            .cornerRadius(999.dp)
                            .background(Color(0xFF7DF9C6))
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .clickable(actionRunCallback<RotateNextWallpaperAction>()),
                    ) {
                        Text(
                            text = "Next",
                            style = TextStyle(
                                color = ColorProvider(Color(0xFF041A13)),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                        )
                    }
                }
            }
        }
    }

    companion object {
        val KEY_TITLE = stringPreferencesKey("glance_widget_title")
        val KEY_IMAGE_PATH = stringPreferencesKey("glance_widget_image_path")

        suspend fun updateAll(context: Context, title: String?, imagePath: String?) {
            val manager = GlanceAppWidgetManager(context)
            val widget = KromaGlanceWidget()
            val ids = manager.getGlanceIds(KromaGlanceWidget::class.java)
            ids.forEach { glanceId ->
                updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
                    prefs.toMutablePreferences().apply {
                        this[KEY_TITLE] = title?.ifBlank { "Kroma" } ?: "Kroma"
                        if (imagePath != null) {
                            this[KEY_IMAGE_PATH] = imagePath
                        } else {
                            remove(KEY_IMAGE_PATH)
                        }
                    }
                }
                widget.update(context, glanceId)
            }
        }
    }
}

class RotateNextWallpaperAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val appCtx = context.applicationContext
        val outcome = runCatching {
            WallpaperRotationWorker.createExecutor(
                appContext = appCtx,
                useDefaultScheduleIfMissing = true,
            ).execute(
                ignoreScheduleWindow = true,
                ignoreEnabledState = true,
                persistSchedule = false,
                persistRotationProgress = true,
                resetActiveTimerOnManualRun = true,
            )
        }.getOrNull()
        if (outcome is RotationExecutionOutcome.Applied) {
            KromaWallpaperWidgetProvider.requestRefresh(appCtx, outcome.title, outcome.filePath)
        } else {
            val openIntent = Intent(appCtx, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { appCtx.startActivity(openIntent) }
        }
    }
}

class KromaGlanceWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = KromaGlanceWidget()
}
