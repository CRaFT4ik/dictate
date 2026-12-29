package ru.er_log.dictate.feature.settings.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import ru.er_log.dictate.R
import ru.er_log.dictate.core.theme.Ink
import ru.er_log.dictate.core.theme.Mint
import ru.er_log.dictate.core.prefs.OverlayPreferences

@Composable
internal fun OverlayControls(style: OverlayPreferences, enabled: Boolean, toggle: (Boolean) -> Unit, change: (OverlayPreferences) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val size by animateDpAsState(style.sizeDp.dp, spring(.82f, 450f), label = "Button diameter")
    val alpha by animateFloatAsState(style.opacity, tween(150), label = "Preview opacity")
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth().toggleable(enabled, role = Role.Switch, onValueChange = toggle).padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.overlay_title), Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium, color = colors.primary)
            Box(Modifier.size(96.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(size).alpha(alpha).padding(2.dp).background(Color(0xF5123834), CircleShape),
                    contentAlignment = Alignment.Center) {
                    Box(Modifier.fillMaxSize(.68f).background(Mint, CircleShape), contentAlignment = Alignment.Center) {
                        Icon(painterResource(R.drawable.ic_mic), null, Modifier.fillMaxSize(.62f), tint = Ink)
                    }
                }
            }
            Switch(checked = enabled, onCheckedChange = null)
        }
        OverlayOption(style.keyboardOnly, R.string.overlay_keyboard_only,
            R.string.overlay_keyboard_hint, R.string.overlay_focus_hint) {
            change(style.copy(keyboardOnly = it))
        }
        OverlayOption(style.tapToToggle, R.string.overlay_toggle,
            R.string.overlay_tap_hint, R.string.overlay_hint) {
            change(style.copy(tapToToggle = it))
        }
        Column(Modifier.padding(horizontal = 18.dp)) {
            Adjustment(stringResource(R.string.overlay_size), style.sizeDp, " dp",
                OverlayPreferences.MIN_SIZE, OverlayPreferences.MAX_SIZE, 4) {
                change(style.copy(sizeDp = it))
            }
            Adjustment(stringResource(R.string.overlay_transparency), style.transparency, "%",
                0, OverlayPreferences.MAX_TRANSPARENCY, 5) { change(style.copy(transparency = it)) }
        }
    }
}

@Composable
private fun OverlayOption(checked: Boolean, title: Int, onHint: Int, offHint: Int, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox, onValueChange = change)
        .padding(horizontal = 18.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).animateContentSize()) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            AnimatedContent(checked, transitionSpec = {
                slideInVertically { it } togetherWith slideOutVertically { -it }
            }, label = "Overlay option") { enabled ->
                Text(stringResource(if (enabled) onHint else offHint),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Checkbox(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun Adjustment(title: String, value: Int, unit: String, min: Int, max: Int, step: Int,
                       change: (Int) -> Unit) {
    val display = "$value$unit"
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).animateContentSize(tween(280)), style = MaterialTheme.typography.bodyLarge)
        Text(display, style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.primary)
    }
    Slider(value.toFloat(), onValueChange = { change(it.roundToInt()) },
        modifier = Modifier.semantics { contentDescription = title; stateDescription = display },
        valueRange = min.toFloat()..max.toFloat(), steps = (max - min) / step - 1)
}
