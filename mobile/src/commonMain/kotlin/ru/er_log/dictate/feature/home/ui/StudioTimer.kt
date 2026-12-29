package ru.er_log.dictate.feature.home.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import ru.er_log.dictate.clock
import ru.er_log.dictate.core.theme.Mint

@Composable
fun StudioTimer(elapsed: Long) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        AnimatedContent(elapsed / 10, transitionSpec = {
            val direction = if (targetState > initialState) 1 else -1
            slideInVertically(tween(190)) { it * direction } togetherWith
                slideOutVertically(tween(190)) { -it * direction }
        }, label = "Timer seconds") { seconds ->
            Text(clock(seconds.toInt()), color = Color.White,
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"))
        }
        Text("." + elapsed % 10, color = Mint, style = MaterialTheme.typography.titleMedium)
    }
}
