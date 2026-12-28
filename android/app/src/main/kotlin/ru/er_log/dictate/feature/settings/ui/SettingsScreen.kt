package ru.er_log.dictate.feature.settings.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import ru.er_log.dictate.R
import ru.er_log.dictate.feature.updates.UpdateCard
import ru.er_log.dictate.core.diagnostics.Journal
import ru.er_log.dictate.feature.models.DownloadCards
import ru.er_log.dictate.feature.models.ModelShortcut
import ru.er_log.dictate.feature.models.rememberModelJobs
import ru.er_log.dictate.feature.permissions.ui.*
import ru.er_log.dictate.core.overlay.FloatingButtonService
import androidx.lifecycle.compose.LifecycleResumeEffect

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onModels: () -> Unit, viewModel: SettingsViewModel = koinViewModel(), onBack: () -> Unit) {
    val overlay by viewModel.overlay.collectAsStateWithLifecycle()
    val clipboard by viewModel.clipboardOnPaste.collectAsStateWithLifecycle()
    val vibrate by viewModel.vibrateOnRecord.collectAsStateWithLifecycle()
    val colors = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val permissions = koinViewModel<PermissionsViewModel>()
    val status by permissions.uiState.collectAsStateWithLifecycle()
    val grant = rememberPermissionRequest(permissions)
    var enabled by remember { mutableStateOf(FloatingButtonService.enabled(context)) }
    LifecycleResumeEffect(context) {
        enabled = FloatingButtonService.enabled(context)
        onPauseOrDispose { }
    }
    Scaffold(topBar = {
        TopAppBar(title = { Text(stringResource(R.string.settings_title)) },
            navigationIcon = { IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.settings_back))
            } })
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            PermissionWarning(status, grant)
            val jobs = rememberModelJobs()
            ModelShortcut(onModels, downloading = jobs?.values?.any { !it.state.isFinished } == true)
            DownloadCards(onModels, jobs)
            overlay?.let {
                Surface(shape = MaterialTheme.shapes.large, color = colors.surfaceContainer,
                    border = BorderStroke(1.dp, colors.outlineVariant)) {
                    OverlayControls(it, enabled, { value ->
                        enabled = value
                        FloatingButtonService.setEnabled(context, value)
                    }, viewModel::setOverlay)
                }
            }
            Surface(shape = MaterialTheme.shapes.large, color = colors.surfaceContainer,
                border = BorderStroke(1.dp, colors.outlineVariant)) {
                Column {
                    Preference(stringResource(R.string.settings_clipboard_on_paste), clipboard,
                        viewModel::setClipboardOnPaste, stringResource(R.string.settings_clipboard_on_paste_desc))
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    Preference(stringResource(R.string.settings_vibrate_on_record), vibrate, viewModel::setVibrateOnRecord)
                }
            }
            UpdateCard(settings = true)
            Spacer(Modifier.weight(1f))
            Column(Modifier.align(Alignment.CenterHorizontally), horizontalAlignment = Alignment.CenterHorizontally) {
                TextButton(onClick = { scope.launch { Journal.share(context) } },
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.onSurfaceVariant)) {
                    Icon(Icons.Default.Share, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.share_log), style = MaterialTheme.typography.labelMedium)
                }
                Text(stringResource(R.string.log_explain), style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}

@Composable
private fun Preference(label: String, checked: Boolean, change: (Boolean) -> Unit, detail: String? = null) {
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = change).padding(18.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleMedium)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}
