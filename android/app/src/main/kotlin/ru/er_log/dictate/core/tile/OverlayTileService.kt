package ru.er_log.dictate.core.tile

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.*
import org.koin.android.ext.android.inject
import ru.er_log.dictate.MainActivity
import ru.er_log.dictate.core.models.ModelStore
import ru.er_log.dictate.core.overlay.FloatingButtonService

class OverlayTileService : TileService() {
    private val models: ModelStore by inject()
    private var subscription: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        subscription?.cancel()
        subscription = CoroutineScope(Dispatchers.Main.immediate).launch {
            FloatingButtonService.isRunning.collect { running ->
                qsTile?.apply {
                    state = if (running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                    updateTile()
                }
            }
        }
    }

    override fun onStopListening() {
        subscription?.cancel()
        super.onStopListening()
    }

    // Android 8–13 expose only the Intent overload. API 34+ uses PendingIntent below.
    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    override fun onClick() {
        super.onClick()
        if (FloatingButtonService.isRunning.value) {
            FloatingButtonService.setEnabled(this, false)
            return
        }
        // Microphone foreground services must be started while an activity is visible.
        val intent = Intent(this, MainActivity::class.java).setAction(OPEN_OVERLAY)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (models.library.value.active == null) intent.action = ru.er_log.dictate.core.models.MODEL_SCREEN
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(
            PendingIntent.getActivity(this, 1, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        else startActivityAndCollapse(intent)
    }

    companion object { const val OPEN_OVERLAY = "ru.er_log.dictate.OVERLAY" }
}
