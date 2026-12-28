package ru.er_log.dictate.feature.home.ui

import android.content.ClipData
import androidx.compose.animation.*
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import kotlinx.coroutines.delay
import android.content.ClipboardManager
import android.text.format.DateFormat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.er_log.dictate.R
import ru.er_log.dictate.core.transcribe.DictationSession
import java.util.Date

@Composable
internal fun RecentPhrases(session: DictationSession) {
    val context = LocalContext.current
    val clock = remember(context, LocalConfiguration.current) { DateFormat.getTimeFormat(context) }
    val phrases by session.history.collectAsStateWithLifecycle()
    // Only animate new results. Returning from Settings should preserve the existing list.
    val initial = remember { phrases.map { it.timestamp }.toSet() }
    var copied by remember { mutableStateOf<ru.er_log.dictate.core.transcribe.Phrase?>(null) }
    LaunchedEffect(copied) { if (copied != null) { delay(1400); copied = null } }
    var confirm by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Column {
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.history), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold)
            AnimatedVisibility(phrases.isNotEmpty(), enter = scaleIn(), exit = scaleOut()) {
                IconButton(onClick = { confirm = true }) {
                    Icon(Icons.Default.Delete, stringResource(R.string.clear_history), tint = colors.onSurfaceVariant)
                }
            }
        }
        Surface(color = colors.surfaceContainer, border = BorderStroke(1.dp, colors.outlineVariant),
            shape = MaterialTheme.shapes.large) {
            Column(Modifier.fillMaxWidth().animateContentSize(spring(.88f, 400f))) {
                if (phrases.isEmpty()) Text(stringResource(R.string.history_hint), Modifier.padding(18.dp),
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
                                        Text(remember(clock, phrase.timestamp) { clock.format(Date(phrase.timestamp)) },
                                            Modifier.weight(1f), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                                        TextButton(onClick = {
                                            context.getSystemService(ClipboardManager::class.java)
                                                .setPrimaryClip(ClipData.newPlainText("Dictate", phrase.text))
                                            copied = phrase
                                        }) {
                                            AnimatedContent(copied == phrase, transitionSpec = {
                                                slideInVertically { it } togetherWith slideOutVertically { -it }
                                            }, label = "Copy feedback") { done ->
                                                Text(stringResource(if (done) R.string.copied else R.string.copy))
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
        title = { Text(stringResource(R.string.clear_history)) },
        confirmButton = { TextButton(onClick = { session.clearHistory(); copied = null; confirm = false }) {
            Text(stringResource(R.string.clear), color = colors.error)
        } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.model_cancel)) } })
}
