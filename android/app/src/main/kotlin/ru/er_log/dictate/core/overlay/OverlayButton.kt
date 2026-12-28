package ru.er_log.dictate.core.overlay

import android.view.MotionEvent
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
    var dragging = false
    var hold: Job? = null
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun OverlayButton(session: DictationSession, move: (Int, Int) -> Unit, save: () -> Unit) {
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
    Box(Modifier.fillMaxSize().pointerInteropFilter { event ->
        with(gesture) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    pressed = true
                    x = event.rawX
                    y = event.rawY
                    dragging = false
                    hold = scope.launch { delay(210); session.start(Source.Overlay) }
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - x
                    val dy = event.rawY - y
                    if (!dragging && hold?.isActive == true && hypot(dx, dy) > slop) {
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
                    if (dragging) save()
                    else session.finish(Source.Overlay, discard = event.actionMasked == MotionEvent.ACTION_CANCEL)
                }
            }
        }
        true
    }.padding(2.dp).background(Color(0xF5123834), CircleShape), contentAlignment = Alignment.Center) {
        if (capture?.processing == true) {
            CircularProgressIndicator(Modifier.size(28.dp), color = tint, strokeWidth = 3.dp)
        } else {
            if (active) {
                val level by session.level.collectAsState()
                val pulse by animateFloatAsState(level, spring(.8f, 850f), label = "Speech level")
                Box(Modifier.size(54.dp).graphicsLayer {
                    scaleX = .79f + .21f * pulse
                    scaleY = scaleX
                }.background(tint.copy(alpha = 0.3f), CircleShape))
            }
            Box(Modifier.size(38.dp).graphicsLayer { scaleX = scale; scaleY = scale }.background(tint, CircleShape), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_mic), stringResource(R.string.overlay_hint), tint = Color(0xFF103B34))
            }
        }
    }
}
