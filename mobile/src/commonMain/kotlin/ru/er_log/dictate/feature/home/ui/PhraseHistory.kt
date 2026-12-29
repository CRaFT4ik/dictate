package ru.er_log.dictate.feature.home.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import kotlinx.coroutines.delay
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

import ru.er_log.dictate.core.transcribe.Phrase

data class HistoryLabels(
    val clear: String,
    val clearHistory: String,
    val copied: String,
    val copy: String,
    val history: String,
    val historyHint: String,
    val modelCancel: String
)

@Composable
fun PhraseHistory(
    phrases: List<Phrase>, labels: HistoryLabels,
    timeLabel: (Long) -> String, onClear: () -> Unit, onCopy: (String) -> Unit,
) {
    // Only animate new results. Returning from Settings should preserve the existing list.
    val initial = remember { phrases.map { it.timestamp }.toSet() }
    var copied by remember { mutableStateOf<ru.er_log.dictate.core.transcribe.Phrase?>(null) }
    LaunchedEffect(copied) { if (copied != null) { delay(1400); copied = null } }
    var confirm by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Column {
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(labels.history, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold)
            AnimatedVisibility(phrases.isNotEmpty(), enter = scaleIn(), exit = scaleOut()) {
                IconButton(onClick = { confirm = true }) {
                    Icon(Icons.Default.Delete, labels.clearHistory, tint = colors.onSurfaceVariant)
                }
            }
        }
        Surface(color = colors.surfaceContainer, border = BorderStroke(1.dp, colors.outlineVariant),
            shape = MaterialTheme.shapes.large) {
            Column(Modifier.fillMaxWidth().animateContentSize(spring(.88f, 400f))) {
                if (phrases.isEmpty()) Text(labels.historyHint, Modifier.padding(18.dp),
                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                phrases.forEachIndexed { index, phrase ->
                    key(phrase) {
                        val shown = remember { MutableTransitionState(phrase.timestamp in initial).apply { targetState = true } }
                        AnimatedVisibility(shown,
                            enter = expandVertically(spring(.8f, 370f), expandFrom = Alignment.Top) +
                                slideInHorizontally(tween(380)) { -it / 3 } + scaleIn(initialScale = .9f)) {
                            Column {
                                if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                                Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                                    Text(phrase.text, Modifier.padding(top = 8.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(timeLabel(phrase.timestamp),
                                            Modifier.weight(1f), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                                        TextButton(onClick = {
                                            onCopy(phrase.text)
                                            copied = phrase
                                        }) {
                                            AnimatedContent(copied == phrase, transitionSpec = {
                                                slideInVertically { it } togetherWith slideOutVertically { -it }
                                            }, label = "Copy feedback") { done ->
                                                Text(if (done) labels.copied else labels.copy)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text(labels.clearHistory) },
        confirmButton = { TextButton(onClick = { onClear(); copied = null; confirm = false }) {
            Text(labels.clear, color = colors.error)
        } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(labels.modelCancel) } })
}
