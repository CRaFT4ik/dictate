package ru.er_log.dictate.core.overlay

import android.Manifest
import android.app.*
import android.content.ComponentName
import android.content.ServiceConnection
import android.content.Context
import android.os.Binder
import android.os.IBinder
import android.os.SystemClock
import kotlinx.coroutines.delay
import ru.er_log.dictate.core.accessibility.InputTarget
import ru.er_log.dictate.core.accessibility.overlayState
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
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
    private var shown by mutableStateOf(false)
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
            instance = this
            // The accessibility service supplies the window token. A normal
            // application overlay can be covered by the IME itself.
            val window = PasteAccessibilityService.holder.get() ?: return fail()
            val type = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            manager = window.getSystemService(WINDOW_SERVICE) as WindowManager
            lifecycleScope.launch {
                try {
                    val initial = settings.overlay.first()
                    val size = (initial.sizeDp * density).roundToInt()
                    params = WindowManager.LayoutParams(size, size, type,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT).apply {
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
                            OverlayButton(session, style, ::requestStart, ::finishRecording, ::move, ::savePosition,
                                visible = shown, onHidden = {
                                    if (!shown) button?.visibility = View.INVISIBLE
                                })
                        }
                    }
                    view.visibility = View.INVISIBLE
                    manager.addView(view, params)
                    button = view
                    running.value = true
                    Journal.event("Overlay attached")
                    launch {
                        session.capture.collect { capture ->
                            if (capture?.source != Source.Overlay || capture.processing) leaveForeground()
                        }
                    }
                    launch {
                        // Never debounce the target used for recording or insertion.
                        PasteAccessibilityService.editor.map { it?.target }.distinctUntilChanged().collect { field ->
                            if (pendingField !== field) cancelStart()
                            val capture = session.capture.value
                            if (capture?.source == Source.Overlay && capture.target !== field) {
                                session.finish(Source.Overlay, discard = true)
                            }
                        }
                    }
                    val keyboardOnly = settings.overlay.map { it.keyboardOnly }.distinctUntilChanged()
                    combine(PasteAccessibilityService.editor, keyboardOnly) { editor, required ->
                        overlayState(editor, required)
                    }.distinctUntilChanged().collectLatest { state ->
                        if (state.visible == shown) return@collectLatest
                        // New window events cancel pending transitions, while
                        // selection updates never reset the visibility timer.
                        delay(state.settleMs)
                        if (!state.visible) finishRecording(discard = PasteAccessibilityService.target == null)
                        // Stop intercepting taps immediately. Compose hides the window
                        // only after the exit animation has actually finished.
                        shown = state.visible
                        val passThrough = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        params.flags = if (shown) params.flags and passThrough.inv() else params.flags or passThrough
                        view.importantForAccessibility = if (shown) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                            else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                        manager.updateViewLayout(view, params)
                        if (shown) view.visibility = View.VISIBLE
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

    private var pendingField: InputTarget? = null
    private var pendingRequest = 0L
    private var foreground = false

    override fun onBind(intent: Intent): IBinder {
        super.onBind(intent)
        return Binder()
    }

    private fun requestStart() {
        if (pendingField != null) return cancelStart()
        if (!shown || button?.isShown != true || session.capture.value != null) return
        val field = PasteAccessibilityService.target ?: return
        pendingField = field
        val request = SystemClock.elapsedRealtimeNanos()
        pendingRequest = request
        if (Build.VERSION.SDK_INT < 30) return beginRecording(request)
        try {
            startActivity(Intent(this, RecordingStartActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .putExtra(RecordingStartActivity.REQUEST, request))
            lifecycleScope.launch {
                delay(2000)
                if (pendingRequest == request) startFailed()
            }
        } catch (e: RuntimeException) {
            startFailed(e)
        }
    }

    private fun beginRecording(request: Long) {
        if (request != pendingRequest) return
        val field = pendingField ?: return
        cancelStart()
        if (!shown || field !== PasteAccessibilityService.target || button?.isShown != true ||
            session.capture.value != null) return
        try {
            session.start(Source.Overlay) {
                val notification = recordingNotification()
                val intent = Intent(this, FloatingButtonService::class.java)
                // A binding keeps the window alive, but does not start the service.
                if (Build.VERSION.SDK_INT >= 30) startService(intent)
                else startForegroundService(intent)
                try {
                    startForeground(NOTICE, notification)
                    foreground = true
                } catch (e: RuntimeException) {
                    stopSelf()
                    throw e
                }
            }
        } catch (e: RuntimeException) {
            startFailed(e)
        } finally {
            if (session.capture.value?.source != Source.Overlay) leaveForeground()
        }
    }

    private fun cancelStart() {
        pendingField = null
        pendingRequest = 0L
    }

    private fun startFailed(error: Throwable? = null) {
        cancelStart()
        Journal.event("Overlay recording unavailable", error)
        Toast.makeText(this, R.string.mic_failed, Toast.LENGTH_SHORT).show()
    }

    private fun finishRecording(discard: Boolean) {
        cancelStart()
        session.finish(Source.Overlay, discard)
    }

    private fun leaveForeground() {
        if (!foreground) return
        stopForeground(STOP_FOREGROUND_REMOVE)
        foreground = false
        stopSelf()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == STOP_RECORDING) finishRecording(false)
        if (!foreground) stopSelf(startId)
        return START_NOT_STICKY
    }

    private fun fail(error: Throwable? = null) {
        Journal.event("Overlay unavailable", error)
        Toast.makeText(this, R.string.overlay_failed, Toast.LENGTH_LONG).show()
        detach(this)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        cancelStart()
        running.value = false
        button?.let {
            session.finish(Source.Overlay, discard = true)
            runCatching { manager.removeViewImmediate(it) }.onFailure { e -> Journal.event("Overlay removal failed", e) }
            it.disposeComposition()
        }
        button = null
        leaveForeground()
        Journal.event("Overlay stopped")
        super.onDestroy()
    }

    private fun recordingNotification(): Notification {
        val control = PendingIntent.getService(this, 0,
            Intent(this, FloatingButtonService::class.java).setAction(STOP_RECORDING), PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_mic)
            .setContentTitle(getString(R.string.listening))
            .setSilent(true).setOnlyAlertOnce(true).setShowWhen(false)
            .setContentIntent(open).setOngoing(true)
            .addAction(0, getString(R.string.dictate_stop), control).build()
    }

    companion object {
        private const val CHANNEL = "dictate_overlay"
        private const val NOTICE = 1001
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

        // A bound service owns the idle window. Only the microphone needs
        // foreground lifetime and the corresponding system notification.
        private var bound = false
        private var instance: FloatingButtonService? = null
        private val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) = Unit
            override fun onServiceDisconnected(name: ComponentName) = Unit
        }

        internal fun confirmStart(request: Long) {
            instance?.beginRecording(request)
        }

        internal fun detach(context: Context) = reconcile(context, false)

        private fun reconcile(context: Context, enable: Boolean) {
            if (enable == bound) return
            val app = context.applicationContext
            try {
                if (enable) {
                    bound = app.bindService(Intent(app, FloatingButtonService::class.java),
                        connection, Context.BIND_AUTO_CREATE)
                    if (!bound) Toast.makeText(app, R.string.overlay_failed, Toast.LENGTH_LONG).show()
                } else {
                    bound = false
                    instance?.finishRecording(discard = true)
                    instance?.leaveForeground()
                    app.unbindService(connection)
                }
            } catch (e: RuntimeException) {
                Journal.event("Overlay request denied", e)
                Toast.makeText(context, R.string.overlay_failed, Toast.LENGTH_LONG).show()
            }
        }
    }
}
