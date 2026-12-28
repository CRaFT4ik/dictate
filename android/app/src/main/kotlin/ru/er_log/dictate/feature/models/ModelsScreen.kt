package ru.er_log.dictate.feature.models

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import ru.er_log.dictate.R
import ru.er_log.dictate.core.models.*

@Composable
internal fun ModelShortcut(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val library by koinInject<ModelStore>().library.collectAsStateWithLifecycle()
    val colors = MaterialTheme.colorScheme
    Surface(onClick = onClick, modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large, border = BorderStroke(1.dp, colors.outlineVariant),
        color = if (library.active == null) colors.primaryContainer else colors.surfaceContainer) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.models_title), style = MaterialTheme.typography.titleMedium)
                AnimatedContent(library.active, transitionSpec = {
                    slideInVertically { it } togetherWith slideOutVertically { -it }
                }, label = "Active model") { model ->
                    Text(model?.let { it.language + " · Vosk Small " + it.version } ?: stringResource(R.string.model_choose),
                        color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ModelsScreen(onBack: () -> Unit) {
    val store = koinInject<ModelStore>()
    val library by store.library.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val work = remember(context) { WorkManager.getInstance(context) }
    val scope = rememberCoroutineScope()
    var deleting by rememberSaveable { mutableStateOf<SpeechModel?>(null) }
    var pending by rememberSaveable { mutableStateOf<SpeechModel?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        // Android allows foreground work even when notifications are declined.
        pending?.let { work.download(it) }
        pending = null
    }

    Scaffold(topBar = {
        TopAppBar(title = { Text(stringResource(R.string.models_title)) }, navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.settings_back))
            }
        })
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.model_help), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            SpeechModel.entries.forEach { model ->
                val jobs by remember(work, model) {
                    work.getWorkInfosForUniqueWorkFlow(model.workName)
                }.collectAsStateWithLifecycle(initialValue = emptyList())
                ModelCard(model, library, jobs.firstOrNull { !it.state.isFinished } ?: jobs.firstOrNull(),
                    download = {
                        if (Build.VERSION.SDK_INT >= 33 &&
                            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                            pending = model
                            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else work.download(model)
                    },
                    cancel = { work.cancelUniqueWork(model.workName) },
                    activate = { scope.launch { store.activate(model) } },
                    delete = { deleting = model })
            }
        }
    }
    deleting?.let { model ->
        AlertDialog(onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.model_delete)) },
            text = { Text(stringResource(R.string.model_confirm, model.language)) },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.model_cancel)) }
            },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    scope.launch {
                        if (!store.delete(model)) {
                            Toast.makeText(context, R.string.model_delete_error, Toast.LENGTH_SHORT).show()
                        }
                    }
                }) { Text(stringResource(R.string.model_delete), color = MaterialTheme.colorScheme.error) }
            })
    }
}

@Composable
private fun ModelCard(
    model: SpeechModel, library: Library, job: WorkInfo?,
    download: () -> Unit, cancel: () -> Unit, activate: () -> Unit, delete: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val active = library.active == model
    val installed = model in library.installed
    val context = LocalContext.current
    fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)
    val archive = size(model.archiveBytes)
    val background by animateColorAsState(if (active) colors.primaryContainer else colors.surfaceContainer,
        tween(300), label = "Model selection")
    Surface(shape = MaterialTheme.shapes.extraLarge,
        border = BorderStroke(1.dp, if (active) colors.primary else colors.outlineVariant),
        color = background) {
        Column(Modifier.fillMaxWidth().animateContentSize(spring(.84f, 450f)).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(shape = CircleShape, color = if (active) colors.primary else colors.secondaryContainer) {
                    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                        Text(model.name, style = MaterialTheme.typography.titleMedium)
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(model.language, style = MaterialTheme.typography.titleLarge)
                    Text("Vosk Small " + model.version, style = MaterialTheme.typography.bodyMedium)
                }
                AnimatedVisibility(installed, enter = expandHorizontally() + scaleIn(spring(.58f, 500f)),
                    exit = shrinkHorizontally() + scaleOut()) {
                    IconButton(onClick = delete) { Icon(Icons.Default.Delete, stringResource(R.string.model_delete)) }
                }
            }
            Text(stringResource(R.string.model_size, size(model.diskBytes)), style = MaterialTheme.typography.bodySmall)
            when {
                active -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Default.Check, null)
                    Text(stringResource(R.string.model_active), style = MaterialTheme.typography.labelLarge)
                }
                installed -> FilledTonalButton(onClick = activate, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.model_activate))
                }
                job != null && !job.state.isFinished -> {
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
                            else -> stringResource(R.string.model_progress, percent, size(job.progress.getLong("bytes", 0L)), archive)
                        }
                        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                        TextButton(onClick = cancel) { Text(stringResource(R.string.model_cancel)) }
                    }
                }
                else -> {
                    val failed = job?.state == WorkInfo.State.FAILED
                    if (failed) {
                        val reason = when (job?.outputData?.getString("error")) {
                            "network" -> R.string.model_network
                            "storage" -> R.string.model_storage
                            "invalid" -> R.string.model_invalid
                            else -> R.string.model_error
                        }
                        Text(stringResource(reason), color = colors.error, style = MaterialTheme.typography.bodyMedium)
                    }
                    Button(onClick = download, modifier = Modifier.fillMaxWidth()) {
                        Text(if (failed) stringResource(R.string.model_retry) else stringResource(R.string.model_download, archive))
                    }
                }
            }
        }
    }
}
