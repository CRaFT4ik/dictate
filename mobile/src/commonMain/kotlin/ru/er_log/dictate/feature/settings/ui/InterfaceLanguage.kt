package ru.er_log.dictate.feature.settings.ui

import ru.er_log.dictate.core.i18n.InterfaceLanguage
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

@Composable
internal fun LanguagePreference(
    labels: SettingsLabels, language: InterfaceLanguage, select: (InterfaceLanguage) -> Unit,
) {
    var choosing by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { choosing = true }.padding(18.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f).animateContentSize(tween(280))) {
            Text(labels.language, style = MaterialTheme.typography.titleMedium)
            AnimatedContent(language to language.label(labels.systemLanguage), transitionSpec = {
                slideInVertically(tween(280)) { it } togetherWith slideOutVertically(tween(280)) { -it }
            }, label = "Interface language") { (option, name) ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LanguageFlag(option)
                    Text(name, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (choosing) AlertDialog(
        onDismissRequest = { choosing = false },
        title = { Text(labels.language) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                InterfaceLanguage.entries.forEach { option ->
                    val selected = option == language
                    Row(Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton) {
                        choosing = false
                        if (!selected) select(option)
                    }.heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        RadioButton(selected, onClick = null)
                        LanguageFlag(option)
                        Text(option.label(labels.systemLanguage), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton({ choosing = false }) { Text(labels.cancel) } },
    )
}

@Composable
private fun LanguageFlag(language: InterfaceLanguage) {
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    val shape = RoundedCornerShape(3.dp)
    val frame = Modifier.size(24.dp, 16.dp)
    if (language == InterfaceLanguage.System) {
        Canvas(frame) {
            val stroke = Stroke(1.3.dp.toPx())
            val r = size.height / 2 - stroke.width / 2
            drawCircle(ink, r, style = stroke)
            drawOval(ink, center - Offset(r * .45f, r), Size(r * .9f, r * 2), style = stroke)
            drawLine(ink, center - Offset(r, 0f), center + Offset(r, 0f), stroke.width)
        }
        return
    }
    Canvas(frame.clip(shape).border(.5.dp, ink.copy(alpha = .22f), shape)) {
        fun band(color: Color, start: Float, end: Float) {
            drawRect(color, Offset(0f, size.height * start), Size(size.width, size.height * (end - start)))
        }
        drawRect(Color.White)
        when (language) {
            InterfaceLanguage.Russian -> {
                band(Color(0xFF0039A6), 1f / 3, 2f / 3)
                band(Color(0xFFD52B1E), 2f / 3, 1f)
            }
            InterfaceLanguage.Tatar -> {
                band(Color(0xFF009A49), 0f, 7f / 15)
                band(Color(0xFFDA291C), 8f / 15, 1f)
            }
            InterfaceLanguage.English -> {
                for (i in 0..12 step 2) band(Color(0xFFB22234), i / 13f, (i + 1) / 13f)
                val canton = Size(size.width * .42f, size.height * 7 / 13)
                drawRect(Color(0xFF3C3B6E), size = canton)
                repeat(9) { row ->
                    repeat(6 - row % 2) { col ->
                        drawCircle(Color.White, canton.height / 30,
                            Offset(canton.width * (2 * col + 1 + row % 2) / 12, canton.height * (row + 1) / 10))
                    }
                }
            }
            InterfaceLanguage.System -> Unit
        }
    }
}
