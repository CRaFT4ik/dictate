package ru.er_log.dictate.feature.home.ui

import android.os.SystemClock
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import ru.er_log.dictate.R
import ru.er_log.dictate.core.theme.*
import ru.er_log.dictate.core.transcribe.Capture
import ru.er_log.dictate.core.transcribe.Source

@Composable
internal fun Studio(
    capture: Capture?, level: StateFlow<Float>, hasModel: Boolean, mic: Boolean, downloading: Boolean,
    onAction: () -> Unit, onCancel: () -> Unit,
) {
    val busy = capture?.processing == true
    val live = capture != null && !busy
    val studio = capture?.source == Source.Studio
    val label = stringResource(when {
        busy -> R.string.working
        live -> R.string.listening
        !hasModel && downloading -> R.string.model_loading
        !hasModel -> R.string.select_language
        !mic -> R.string.allow_mic
        else -> R.string.dictate_now
    })
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).drawWithCache {
        val background = Brush.radialGradient(listOf(Color(0xFF1D5147), Color(0xFF0B2728)),
            Offset(size.width * 0.42f, 0f), size.width * 0.77f)
        val dots = Path()
        val stride = 15.dp.toPx()
        val radius = 0.8.dp.toPx()
        var y = stride / 2
        while (y < size.height * 0.8f) {
            var x = stride / 2
            while (x < size.width) {
                dots.addOval(androidx.compose.ui.geometry.Rect(Offset(x, y), radius))
                x += stride
            }
            y += stride
        }
        val fade = Brush.verticalGradient(listOf(Color(0x4994DFC9), Color.Transparent), endY = size.height * 0.8f)
        onDrawBehind { drawRect(background); drawPath(dots, fade) }
    }) {
        val config = LocalConfiguration.current
        val compact = config.screenWidthDp < 360 || config.fontScale > 1.15f
        Box(Modifier.fillMaxWidth()) {
            VoiceRibbon(level, live, busy, Modifier.fillMaxWidth().height(135.dp))
            if (compact) {
                Box(Modifier.align(Alignment.TopEnd).padding(horizontal = 18.dp, vertical = 10.dp)) {
                    Timer(capture)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 18.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            RecordButton(live, busy, studio, label, onAction)
            Column(Modifier.weight(1f).animateContentSize()) {
                AnimatedContent(label, transitionSpec = {
                    (slideInVertically { it } + scaleIn(initialScale = .9f)) togetherWith
                        (slideOutVertically { -it } + scaleOut(targetScale = .9f))
                }, label = "Recording caption") {
                    Text(it, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                }
                AnimatedVisibility(live && studio, enter = expandVertically(), exit = shrinkVertically()) {
                    Text(stringResource(R.string.dictate_stop), style = MaterialTheme.typography.bodySmall, color = Mint)
                }
            }
            AnimatedVisibility(live && studio,
                enter = expandHorizontally() + scaleIn(spring(.62f, 450f)),
                exit = shrinkHorizontally() + scaleOut()) {
                IconButton(onClick = onCancel) {
                    Icon(Icons.Default.Close, stringResource(R.string.recording_cancel), tint = Color.White)
                }
            }
            if (!compact) Timer(capture)
        }
    }
}

@Composable
private fun Timer(capture: Capture?) {
    var elapsed by remember(capture?.started) { mutableLongStateOf(0L) }
    LaunchedEffect(capture) {
        while (capture != null && !capture.processing) {
            elapsed = (SystemClock.elapsedRealtime() - capture.started) / 100
            delay(100)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        AnimatedContent(elapsed / 10, transitionSpec = {
            val direction = if (targetState > initialState) 1 else -1
            slideInVertically(tween(190)) { it * direction } togetherWith
                slideOutVertically(tween(190)) { -it * direction }
        }, label = "Timer seconds") { seconds ->
            Text("%02d:%02d".format(seconds / 60, seconds % 60), color = Color.White,
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"))
        }
        Text("." + elapsed % 10, color = Mint, style = MaterialTheme.typography.titleMedium)
    }
}

private enum class RecordState { Idle, Live, Busy }

@Composable
private fun RecordButton(live: Boolean, busy: Boolean, studio: Boolean, label: String, onAction: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val state = when {
        live -> RecordState.Live
        busy -> RecordState.Busy
        else -> RecordState.Idle
    }
    val size by animateFloatAsState(
        when {
            pressed -> .84f
            live -> 1.09f
            busy -> .92f
            else -> 1f
        }, spring(dampingRatio = if (pressed) .9f else .49f, stiffness = if (pressed) 1300f else 480f),
        label = "Record press")
    val tint by animateColorAsState(if (live) Coral else Mint, tween(280), label = "Record color")
    val halo = remember { Animatable(0f) }
    LaunchedEffect(state) {
        halo.snapTo(0f)
        if (state != RecordState.Idle) halo.animateTo(1f, tween(520, easing = LinearOutSlowInEasing))
    }
    Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.matchParentSize().graphicsLayer {
            scaleX = 1f + .56f * halo.value
            scaleY = scaleX
            alpha = .32f * (1f - halo.value) * if (state == RecordState.Idle) 0f else 1f
        }.background(tint, CircleShape))
        Box(Modifier.graphicsLayer { scaleX = size; scaleY = size }
            .background(tint.copy(alpha = .14f), CircleShape).padding(5.dp)) {
            Surface(onClick = onAction, shape = CircleShape, color = tint,
                enabled = !busy && (!live || studio), interactionSource = interaction, modifier = Modifier.size(54.dp)) {
                AnimatedContent(state, contentAlignment = Alignment.Center, transitionSpec = {
                    scaleIn(spring(.56f, 560f), initialScale = .05f) togetherWith
                        scaleOut(tween(110), targetScale = .03f)
                }, label = "Record control") { mode ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        when (mode) {
                            RecordState.Busy -> CircularProgressIndicator(Modifier.size(24.dp), color = Ink, strokeWidth = 2.dp)
                            RecordState.Live -> Icon(painterResource(R.drawable.ic_stop), stringResource(R.string.dictate_stop), tint = Ink)
                            RecordState.Idle -> Icon(painterResource(R.drawable.ic_mic), label, Modifier.size(28.dp), tint = Ink)
                        }
                    }
                }
            }
        }
    }
}
