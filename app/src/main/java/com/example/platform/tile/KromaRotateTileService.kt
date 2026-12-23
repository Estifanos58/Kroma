package com.example.platform.tile

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.example.MainActivity
import com.example.R
import com.example.core.coroutines.runCatchingCancellable
import com.example.core.database.KromaDatabase
import com.example.data.local.toDomain
import com.example.platform.scheduling.RotationExecutionOutcome
import com.example.platform.scheduling.WallpaperRotationWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Android Quick Settings tile allowing one-tap wallpaper rotation without opening Kroma.
 * Uses local cached/imported wallpapers immediately and stays completely API 24-safe.
 */
class KromaRotateTileService : TileService() {

    private val tileScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var isRotating = false

    override fun onStartListening() {
        super.onStartListening()
        tileScope.launch {
            val db = KromaDatabase.getInstance(applicationContext)
            val schedule = runCatchingCancellable { db.playlistDao().getSchedule()?.toDomain() }.getOrNull()
            val isScheduledActive = schedule?.enabled == true && !schedule.paused
            val subtitle = when {
                isRotating -> getString(R.string.qs_tile_rotate_switching)
                isScheduledActive -> getString(R.string.qs_tile_rotate_ready)
                else -> getString(R.string.qs_tile_rotate_ready)
            }
            withContext(Dispatchers.Main) {
                renderTile(
                    state = if (isRotating || isScheduledActive) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE,
                    subtitle = subtitle,
                )
            }
        }
    }

    override fun onClick() {
        super.onClick()
        if (isRotating) return
        isRotating = true
        renderTile(state = Tile.STATE_ACTIVE, subtitle = getString(R.string.qs_tile_rotate_switching))

        tileScope.launch {
            val outcome = runCatchingCancellable {
                WallpaperRotationWorker.createExecutor(
                    appContext = applicationContext,
                    useDefaultScheduleIfMissing = true,
                ).execute(
                    ignoreScheduleWindow = true,
                    ignoreEnabledState = true,
                    persistSchedule = false,
                    persistRotationProgress = true,
                    resetActiveTimerOnManualRun = true,
                )
            }.getOrElse { err ->
                RotationExecutionOutcome.RetryLater(err.message ?: getString(R.string.qs_tile_rotate_error))
            }

            isRotating = false
            withContext(Dispatchers.Main) {
                when (outcome) {
                    is RotationExecutionOutcome.Applied -> {
                        renderTile(
                            state = Tile.STATE_ACTIVE,
                            subtitle = outcome.title.take(26),
                        )
                    }
                    is RotationExecutionOutcome.Skipped -> {
                        renderTile(
                            state = Tile.STATE_INACTIVE,
                            subtitle = getString(R.string.qs_tile_rotate_empty),
                        )
                        openKromaLibraryIfEmpty()
                    }
                    is RotationExecutionOutcome.RetryLater -> {
                        renderTile(
                            state = Tile.STATE_INACTIVE,
                            subtitle = getString(R.string.qs_tile_rotate_error),
                        )
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        tileScope.cancel()
        super.onDestroy()
    }

    private fun renderTile(state: Int, subtitle: String) {
        val tile = qsTile ?: return
        tile.state = state
        tile.label = getString(R.string.qs_tile_rotate_label)
        tile.icon = Icon.createWithResource(this, R.drawable.ic_qs_rotate)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = subtitle
        }
        tile.updateTile()
    }

    private fun openKromaLibraryIfEmpty() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra("kroma_shortcut", "favorites")
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pendingIntent = PendingIntent.getActivity(
                    this,
                    REQUEST_CODE_OPEN_KROMA,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                startActivityAndCollapse(pendingIntent)
            } else {
                startActivityAndCollapseLegacy(intent)
            }
        }
    }

    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    private fun startActivityAndCollapseLegacy(intent: Intent) {
        startActivityAndCollapse(intent)
    }

    companion object {
        private const val REQUEST_CODE_OPEN_KROMA = 4107

        internal fun resolveTileSubtitleForOutcome(
            outcome: RotationExecutionOutcome,
            emptyLabel: String,
            errorLabel: String,
        ): Pair<Int, String> = when (outcome) {
            is RotationExecutionOutcome.Applied -> Tile.STATE_ACTIVE to outcome.title.take(26)
            is RotationExecutionOutcome.Skipped -> Tile.STATE_INACTIVE to emptyLabel
            is RotationExecutionOutcome.RetryLater -> Tile.STATE_INACTIVE to errorLabel
        }
    }
}
