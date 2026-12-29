package ru.er_log.dictate.feature.models

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import android.app.ActivityManager
import org.koin.compose.koinInject
import ru.er_log.dictate.R
import ru.er_log.dictate.core.models.*

@Composable
internal fun ModelShortcut(onClick: () -> Unit, downloading: Boolean, modifier: Modifier = Modifier) {
    val store = koinInject<ModelStore>()
    val library by store.library.collectAsStateWithLifecycle()
    val choices by store.languages.collectAsStateWithLifecycle()
    val automatic by store.automatic.collectAsStateWithLifecycle()
    val label = library.active?.activeLabel(checkNotNull(library.code), choices, library.installed, automatic)
    ModelLink(library.active, stringResource(R.string.models_title),
        stringResource(if (downloading) R.string.model_loading else R.string.model_choose), onClick, modifier, label)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ModelsScreen(fromSetup: Boolean, onBack: () -> Unit) {
    val store = koinInject<ModelStore>()
    val library by store.library.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val work = remember(context) { WorkManager.getInstance(context) }
    val scope = rememberCoroutineScope()
    var deleting by rememberSaveable { mutableStateOf<SpeechModel?>(null) }
    var pending by rememberSaveable { mutableStateOf<SpeechModel?>(null) }
    val jobs = rememberModelJobs()
    val space by produceState(DeviceSpace(), library.installed) {
        value = withContext(Dispatchers.IO) {
            val info = ActivityManager.MemoryInfo()
            context.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
            DeviceSpace((info.availMem - info.threshold).coerceAtLeast(1L), store.root.usableSpace)
        }
    }
    val resources = ResourceLabels(mapOf(
        Capacity.Disk to stringResource(R.string.capacity_disk),
        Capacity.Memory to stringResource(R.string.capacity_memory),
        Capacity.Tight to stringResource(R.string.capacity_tight),
        Capacity.Fits to stringResource(R.string.capacity_fits),
        Capacity.Unknown to stringResource(R.string.capacity_unknown)),
        stringResource(R.string.capacity_plan), stringResource(R.string.capacity_ram), stringResource(R.string.capacity_no_ram))
    var requested by rememberSaveable { mutableStateOf<SpeechModel?>(null) }
    var pendingCode by rememberSaveable { mutableStateOf("") }
    fun download(model: SpeechModel, code: String) {
        if (fromSetup) requested = model
        work.download(model, code)
    }
    val queued = requested?.let { model ->
        model in library.installed || jobs?.get(model)?.state?.isFinished == false
    } == true
    LaunchedEffect(queued) {
        if (queued) {
            requested = null
            onBack()
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        // Android allows foreground work even when notifications are declined.
        pending?.let { download(it, pendingCode) }
        pending = null
    }

    Scaffold(topBar = {
        TopAppBar(title = { Text(stringResource(R.string.models_title)) }, navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.settings_back))
            }
        })
    }) { padding ->
        val choices by store.languages.collectAsStateWithLifecycle()
        val automatic by store.automatic.collectAsStateWithLifecycle()
        if (jobs == null) {
            LinearProgressIndicator(Modifier.padding(padding).fillMaxWidth())
        } else {
            SpeechCatalog(speechLabels(), choices, automatic, store::setAutomatic, store::setLanguages, library.installed,
                library.active, library.code, Modifier.fillMaxSize().padding(padding)) { model, code, selectCode ->
                ModelCard(model, code, selectCode, space, resources, library, jobs[model],
                    download = {
                        if (Build.VERSION.SDK_INT >= 33 &&
                            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                            pending = model
                            pendingCode = code
                            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else download(model, code)
                    },
                    cancel = { work.cancelUniqueWork(model.workName) },
                    activate = { scope.launch { store.activate(model, code); if (fromSetup) onBack() } },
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
    model: SpeechModel, code: String, selectCode: (String) -> Unit, space: DeviceSpace, resources: ResourceLabels, library: Library, job: WorkInfo?,
    download: () -> Unit, cancel: () -> Unit, activate: () -> Unit, delete: () -> Unit,
) {
    val active = library.active == model && library.code == code
    val installed = model in library.installed
    val context = LocalContext.current
    fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)
    val archive = size(model.archiveBytes)
    val failure = job?.takeIf { it.state == WorkInfo.State.FAILED }?.let { stringResource(it.failureMessage()) }
    ModelPanel(
        model, code, selectCode, space, resources, active, installed, stringResource(R.string.model_size, size(model.diskBytes)),
        stringResource(R.string.model_active), stringResource(R.string.model_activate),
        stringResource(R.string.model_delete),
        if (failure != null) stringResource(R.string.model_retry) else stringResource(R.string.model_download, archive),
        failure, download, activate, delete,
        progress = if (job != null && !job.state.isFinished) {
            { ModelProgress(model, job, cancel) }
        } else null,
    )
}

@Composable
internal fun speechLabels() = SpeechLabels(
    stringResource(R.string.speech_main),
    stringResource(R.string.speech_extra),
    stringResource(R.string.speech_find),
    stringResource(R.string.speech_all),
    stringResource(R.string.speech_installed),
    stringResource(R.string.speech_done),
    stringResource(R.string.speech_empty),
    stringResource(R.string.speech_detect),
    stringResource(R.string.speech_detect_hint),
)
