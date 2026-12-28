package ru.er_log.dictate.core.overlay

import android.Manifest
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import ru.er_log.dictate.core.prefs.SettingsStore
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import org.koin.android.ext.android.inject
import ru.er_log.dictate.MainActivity
import ru.er_log.dictate.R
import ru.er_log.dictate.core.diagnostics.Journal
import ru.er_log.dictate.core.accessibility.PasteAccessibilityService
import ru.er_log.dictate.core.prefs.OverlayPositionStore
import ru.er_log.dictate.core.transcribe.DictationSession
import ru.er_log.dictate.core.transcribe.Source

class FloatingButtonService : LifecycleService(), SavedStateRegistryOwner {
    private val saved = SavedStateRegistryController.create(this)
    override val savedStateRegistry get() = saved.savedStateRegistry
    private val position: OverlayPositionStore by inject()
    private val settings: SettingsStore by inject()
    private val session: DictationSession by inject()
    private lateinit var manager: WindowManager
    private lateinit var params: WindowManager.LayoutParams
    private var button: ComposeView? = null
    private val density get() = resources.displayMetrics.density

    override fun onCreate() {
        saved.performAttach()
        saved.performRestore(null)
        super.onCreate()
        try {
            if (!allowed(this)) return fail()
            val notifications = getSystemService(NotificationManager::class.java)
            notifications.createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.floating_notification_channel),
                    NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
            startForeground(NOTICE, notification(recording = false))
            val type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            val window = if (Build.VERSION.SDK_INT >= 30) {
                val display = getSystemService(android.hardware.display.DisplayManager::class.java)
                    .getDisplay(android.view.Display.DEFAULT_DISPLAY)
                createDisplayContext(display).createWindowContext(type, null)
            } else this
            manager = window.getSystemService(WINDOW_SERVICE) as WindowManager
            lifecycleScope.launch {
                try {
                    val initial = settings.overlay.first()
                    val size = (initial.sizeDp * density).roundToInt()
                    params = WindowManager.LayoutParams(size, size, type,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply {
                        gravity = Gravity.TOP or Gravity.START
                    }
                    val savedPosition = position.position.catch { Journal.event("Position read failed", it); emit(null) }.first()
                    params.x = savedPosition?.let { (it.first * density).toInt() } ?: Int.MAX_VALUE
                    params.y = savedPosition?.let { (it.second * density).toInt() } ?: resources.displayMetrics.heightPixels / 2
                    clamp()
                    val view = ComposeView(window).apply {
                        setViewTreeLifecycleOwner(this@FloatingButtonService)
                        setViewTreeSavedStateRegistryOwner(this@FloatingButtonService)
                        setContent {
                            val style by settings.overlay.collectAsState(initial)
                            val diameter by animateDpAsState(style.sizeDp.dp, spring(.82f, 450f),
                                label = "Floating window diameter")
                            val pixels = with(LocalDensity.current) { diameter.roundToPx() }
                            SideEffect { resize(pixels) }
                            OverlayButton(session, style, ::move, ::savePosition)
                        }
                    }
                    view.visibility = View.INVISIBLE
                    manager.addView(view, params)
                    button = view
                    starting = false
                    running.value = true
                    Journal.event("Overlay attached")
                    launch {
                        session.capture.map { it?.source == Source.Overlay && !it.processing }
                            .onStart { emit(false) }.distinctUntilChanged().drop(1).collect { recording ->
                                // Update the existing notice without starting a microphone service from the background.
                                if (Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                                    == PackageManager.PERMISSION_GRANTED) {
                                    try {
                                        notifications.notify(NOTICE, notification(recording))
                                    } catch (e: SecurityException) {
                                        Journal.event("Overlay notification permission changed", e)
                                    }
                                }
                            }
                    }
                    val keyboardOnly = settings.overlay.map { it.keyboardOnly }.distinctUntilChanged()
                    combine(PasteAccessibilityService.editor, keyboardOnly, session.capture) { editor, required, capture ->
                        val visible = editor != null && (!required || editor.keyboardVisible)
                        Triple(editor?.target, visible, capture)
                    }.collect { (field, visible, recording) ->
                        if (recording?.source == Source.Overlay && !recording.processing &&
                            (!visible || recording.target !== field)) {
                            // Never leave an invisible microphone running. Closing just the
                            // keyboard ends dictation normally if the editor is unchanged.
                            session.finish(Source.Overlay, discard = recording.target !== field)
                        }
                        view.visibility = if (visible) View.VISIBLE else View.INVISIBLE
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: RuntimeException) { fail(e) }
            }
        } catch (e: RuntimeException) { fail(e) }
    }

    private fun resize(size: Int) {
        if (button == null || params.width == size) return
        val offset = params.width / 2 - size / 2
        params.width = size
        params.height = size
        move(offset, offset)
    }

    private fun clamp() {
        val bounds = if (Build.VERSION.SDK_INT >= 30) manager.currentWindowMetrics.bounds else null
        val metrics = resources.displayMetrics
        val margin = (8 * density).toInt()
        params.x = params.x.coerceIn(margin, maxOf(margin, (bounds?.width() ?: metrics.widthPixels) - params.width - margin))
        params.y = params.y.coerceIn(margin, maxOf(margin, (bounds?.height() ?: metrics.heightPixels) - params.height - margin))
    }

    private fun move(dx: Int, dy: Int) {
        val view = button ?: return
        try {
            params.x += if (resources.configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL) -dx else dx
            params.y += dy
            clamp()
            manager.updateViewLayout(view, params)
        } catch (e: RuntimeException) { fail(e) }
    }

    private fun savePosition() {
        lifecycleScope.launch {
            try {
                position.setPosition(params.x / density, params.y / density)
            } catch (e: java.io.IOException) { Journal.event("Position write failed", e) }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        move(0, 0)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            STOP_RECORDING -> session.finish(Source.Overlay)
            DISABLE -> {
                val capture = session.capture.value
                if (capture?.source != Source.Overlay || capture.processing) setEnabled(this, false)
            }
        }
        return START_NOT_STICKY
    }

    private fun fail(error: Throwable? = null) {
        Journal.event("Overlay unavailable", error)
        Toast.makeText(this, R.string.overlay_failed, Toast.LENGTH_LONG).show()
        stopSelf()
    }

    override fun onDestroy() {
        starting = false
        running.value = false
        button?.let {
            session.finish(Source.Overlay, discard = true)
            runCatching { manager.removeViewImmediate(it) }.onFailure { e -> Journal.event("Overlay removal failed", e) }
            it.disposeComposition()
        }
        button = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        Journal.event("Overlay stopped")
        super.onDestroy()
    }

    private fun notification(recording: Boolean): Notification {
        val action = if (recording) STOP_RECORDING else DISABLE
        val label = if (recording) R.string.dictate_stop else R.string.disable_overlay
        val control = PendingIntent.getService(this, 0,
            Intent(this, FloatingButtonService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE)
        // Android requires a foreground notification for the microphone service.
        // Leave the download channel alone when the user silences the overlay.
        val preferences = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            .putExtra(Settings.EXTRA_CHANNEL_ID, CHANNEL)
        val configure = PendingIntent.getActivity(this, 0, preferences, PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_mic)
            .setContentTitle(getString(if (recording) R.string.listening else R.string.overlay_notification))
            .setSilent(true).setOnlyAlertOnce(true).setShowWhen(false)
            .setContentIntent(open).setOngoing(true)
            .addAction(0, getString(label), control)
            .apply {
                if (!recording) addAction(0, getString(R.string.overlay_notification_settings), configure)
            }.build()
    }

    companion object {
        private const val CHANNEL = "dictate_overlay"
        private const val NOTICE = 1001
        private const val DISABLE = "ru.er_log.dictate.DISABLE_OVERLAY"
        private const val STOP_RECORDING = "ru.er_log.dictate.STOP_OVERLAY_RECORDING"
        private val running = MutableStateFlow(false)
        val isRunning = running.asStateFlow()

        private fun allowed(context: Context) = PasteAccessibilityService.holder.get() != null &&
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED &&
            Settings.canDrawOverlays(context)

        fun enabled(context: Context) =
            context.getSharedPreferences("setup", MODE_PRIVATE).getBoolean("overlay", true)

        fun setEnabled(context: Context, value: Boolean) {
            context.getSharedPreferences("setup", MODE_PRIVATE).edit().putBoolean("overlay", value).apply()
            reconcile(context, value && allowed(context))
        }

        internal suspend fun onResume(context: Context) {
            val allowed = withContext(Dispatchers.IO) { allowed(context) }
            reconcile(context, allowed && enabled(context))
        }

        private var starting = false

        private fun reconcile(context: Context, enable: Boolean) {
            if (enable == (running.value || starting)) return
            val intent = Intent(context, FloatingButtonService::class.java)
            try {
                if (!enable) context.stopService(intent)
                else ContextCompat.startForegroundService(context, intent)
                starting = enable
            } catch (e: RuntimeException) {
                Journal.event("Overlay request denied", e)
                Toast.makeText(context, R.string.overlay_failed, Toast.LENGTH_LONG).show()
            }
        }
    }
}
