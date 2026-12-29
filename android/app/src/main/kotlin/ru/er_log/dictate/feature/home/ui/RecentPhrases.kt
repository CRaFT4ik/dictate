package ru.er_log.dictate.feature.home.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.text.format.DateFormat
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.er_log.dictate.R
import ru.er_log.dictate.core.transcribe.DictationSession
import java.util.Date

@Composable
internal fun RecentPhrases(session: DictationSession) {
    val context = LocalContext.current
    val clock = remember(context, LocalConfiguration.current) { DateFormat.getTimeFormat(context) }
    val phrases by session.history.collectAsStateWithLifecycle()
    PhraseHistory(phrases, HistoryLabels(
        stringResource(R.string.clear),
        stringResource(R.string.clear_history),
        stringResource(R.string.copied),
        stringResource(R.string.copy),
        stringResource(R.string.history),
        stringResource(R.string.history_hint),
        stringResource(R.string.model_cancel),
    ), { clock.format(Date(it)) }, session::clearHistory) { text ->
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Dictate", text))
    }
}
