package ru.er_log.dictate.feature.models

import android.text.format.Formatter
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.flow.combine
import org.koin.compose.koinInject
import ru.er_log.dictate.R
import ru.er_log.dictate.core.models.ModelStore
import ru.er_log.dictate.core.models.SpeechModel

// Keep observing the same unique jobs across navigation and process recreation.
@Composable
internal fun rememberModelJobs(): Map<SpeechModel, WorkInfo>? {
    val context = LocalContext.current
    val jobs by remember(context) {
        val work = WorkManager.getInstance(context)
        combine(SpeechModel.entries.map { work.getWorkInfosForUniqueWorkFlow(it.workName) }) { groups ->
            SpeechModel.entries.mapIndexedNotNull { i, model ->
                val jobs = groups[i]
                val job = jobs.firstOrNull { !it.state.isFinished } ?: jobs.firstOrNull()
                job?.let { model to it }
            }.toMap()
        }
    }.collectAsStateWithLifecycle(initialValue = null)
    return jobs
}

internal fun WorkInfo.failureMessage() = when (outputData.getString("error")) {
    "network" -> R.string.model_network
    "storage" -> R.string.model_storage
    "invalid" -> R.string.model_invalid
    else -> R.string.model_error
}

@Composable
internal fun ModelProgress(model: SpeechModel, job: WorkInfo, cancel: (() -> Unit)? = null) {
    val context = LocalContext.current
    fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)
    val percent = job.progress.getInt("percent", 0)
    val waiting = job.state != WorkInfo.State.RUNNING
    if (waiting || percent == 100) LinearProgressIndicator(Modifier.fillMaxWidth())
    else {
        val fraction by animateFloatAsState(percent / 100f, tween(340), label = "Model download")
        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        val label = when {
            waiting -> stringResource(R.string.model_wait)
            percent == 100 -> stringResource(R.string.model_installing)
            else -> stringResource(R.string.model_progress, percent, size(job.progress.getLong("bytes", 0L)),
                size(model.archiveBytes))
        }
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
        if (cancel != null) TextButton(onClick = cancel) { Text(stringResource(R.string.model_cancel)) }
    }
}

@Composable
internal fun DownloadCards(onClick: () -> Unit, jobs: Map<SpeechModel, WorkInfo>?) {
    val library by koinInject<ModelStore>().library.collectAsStateWithLifecycle()
    val colors = MaterialTheme.colorScheme
    jobs?.forEach { (model, job) ->
        key(model) {
            val failed = job.state == WorkInfo.State.FAILED
            val show = model !in library.installed && (!job.state.isFinished || failed)
            AnimatedVisibility(show, enter = expandVertically() + slideInVertically { -it / 4 },
                exit = shrinkVertically()) {
                Surface(onClick = onClick, shape = MaterialTheme.shapes.large,
                    color = if (failed) colors.errorContainer else colors.primaryContainer) {
                    Column(Modifier.fillMaxWidth().animateContentSize().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(model.language + " · " + model.title, Modifier.weight(1f),
                                style = MaterialTheme.typography.titleSmall)
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.models_title))
                        }
                        if (failed) Text(stringResource(job.failureMessage()), style = MaterialTheme.typography.bodyMedium)
                        else ModelProgress(model, job)
                    }
                }
            }
        }
    }
}
