package ru.er_log.dictate.core.overlay

import android.view.MotionEvent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import ru.er_log.dictate.core.prefs.OverlayPreferences
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.er_log.dictate.R
import ru.er_log.dictate.core.transcribe.DictationSession
import ru.er_log.dictate.core.transcribe.Source
import kotlin.math.hypot
import kotlin.math.roundToInt

private class Gesture {
    var x = 0f
    var y = 0f
    var tap = true
    var started = false
    var dragging = false
    var hold: Job? = null
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun OverlayButton(session: DictationSession, style: OverlayPreferences,
                           start: () -> Unit, finish: (Boolean) -> Unit, move: (Int, Int) -> Unit, save: () -> Unit,
                           visible: Boolean, onHidden: () -> Unit) {
    val presence = remember { Animatable(0f) }
    LaunchedEffect(visible) {
        if (visible) {
            presence.animateTo(1f, tween(210, easing = LinearOutSlowInEasing))
        } else {
            presence.animateTo(0f, tween(145, easing = FastOutLinearInEasing))
            onHidden()
        }
    }
    val gesture = remember { Gesture() }
    val slop = LocalViewConfiguration.current.touchSlop
    val scope = rememberCoroutineScope()
    val capture by session.capture.collectAsState()
    val active = capture?.source == Source.Overlay && capture?.processing == false
    var pressed by remember { mutableStateOf(false) }
    val tint by animateColorAsState(if (active) Color(0xFFFF917F) else Color(0xFF81F1C5),
        tween(210), label = "Overlay color")
    val scale by animateFloatAsState(when {
        active -> 1.12f
        pressed -> .8f
        else -> 1f
    }, spring(.53f, 530f), label = "Hold microphone")
    val opacity by animateFloatAsState(
        if (pressed || active || capture?.processing == true) 1f else style.opacity,
        tween(160), label = "Overlay opacity")
    fun toggle() {
        when (session.capture.value?.source) {
            null -> start()
            Source.Overlay -> finish(false)
            else -> Unit
        }
    }
    DisposableEffect(Unit) { onDispose { gesture.hold?.cancel() } }
    Box(Modifier.fillMaxSize().graphicsLayer {
        val progress = presence.value
        alpha = opacity * progress
        scaleX = .76f + .24f * progress
        scaleY = scaleX
    }.semantics {
        role = Role.Button
        onClick { toggle(); true }
    }.pointerInteropFilter { event ->
        with(gesture) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    pressed = true
                    x = event.rawX
                    y = event.rawY
                    dragging = false
                    // Freeze the mode for the whole gesture. A running toggle
                    // recording must still stop if the user switches to hold.
                    tap = style.tapToToggle || active
                    started = false
                    hold = if (tap || session.capture.value != null) null else scope.launch {
                        delay(210)
                        if (session.capture.value == null) {
                            started = true
                            start()
                        }
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - x
                    val dy = event.rawY - y
                    if (!dragging && !started && hypot(dx, dy) > slop) {
                        hold?.cancel()
                        pressed = false
                        dragging = true
                    }
                    if (dragging) {
                        move(dx.roundToInt(), dy.roundToInt())
                        x = event.rawX
                        y = event.rawY
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    pressed = false
                    hold?.cancel()
                    val cancelled = event.actionMasked == MotionEvent.ACTION_CANCEL
                    when {
                        dragging -> save()
                        started -> finish(cancelled)
                        tap && !cancelled -> toggle()
                    }
                    started = false
                }
            }
        }
        true
    }.padding(2.dp).background(Color(0xF5123834), CircleShape), contentAlignment = Alignment.Center) {
        if (capture?.processing == true) {
            CircularProgressIndicator(Modifier.fillMaxSize(.5f), color = tint, strokeWidth = 3.dp)
        } else {
            if (active) {
                val level by session.level.collectAsState()
                val pulse by animateFloatAsState(level, spring(.8f, 850f), label = "Speech level")
                Box(Modifier.fillMaxSize(.96f).graphicsLayer {
                    scaleX = .79f + .21f * pulse
                    scaleY = scaleX
                }.background(tint.copy(alpha = 0.3f), CircleShape))
            }
            Box(Modifier.fillMaxSize(.68f).graphicsLayer { scaleX = scale; scaleY = scale }.background(tint, CircleShape), contentAlignment = Alignment.Center) {
                Icon(painterResource(if (active) R.drawable.ic_stop else R.drawable.ic_mic),
                    stringResource(when {
                        active -> R.string.dictate_stop
                        style.tapToToggle -> R.string.overlay_tap_hint
                        else -> R.string.overlay_hint
                    }), Modifier.fillMaxSize(.62f), tint = Color(0xFF103B34))
            }
        }
    }
}
