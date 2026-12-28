package ru.er_log.dictate.feature.home.ui

import android.os.SystemClock
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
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
    val config = LocalConfiguration.current
    val stop = stringResource(R.string.dictate_stop)
    StudioPanel(live, busy, studio, label, stop, stringResource(R.string.recording_cancel),
        level, config.screenWidthDp < 360 || config.fontScale > 1.15f,
        android.animation.ValueAnimator.areAnimatorsEnabled(), onAction, onCancel, { Timer(capture) }) { active ->
        if (active) Icon(painterResource(R.drawable.ic_stop), stop, tint = Ink)
        else Icon(painterResource(R.drawable.ic_mic), label, Modifier.size(28.dp), tint = Ink)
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
