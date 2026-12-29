package ru.er_log.dictate.feature.settings.ui

import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import ru.er_log.dictate.core.i18n.InterfaceLanguage
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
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

private fun applicationLanguage() =
    InterfaceLanguage.from(AppCompatDelegate.getApplicationLocales()[0]?.language)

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
    // A switch between System and an identical explicit locale may not emit
    // a configuration change. Also re-read the choice on return from Settings.
    var language by remember(LocalConfiguration.current) { mutableStateOf(applicationLanguage()) }
    var enabled by remember { mutableStateOf(FloatingButtonService.enabled(context)) }
    LifecycleResumeEffect(context) {
        language = applicationLanguage()
        enabled = FloatingButtonService.enabled(context)
        onPauseOrDispose { }
    }
    SettingsPage(
        labels = SettingsLabels(
            settingsTitle = stringResource(R.string.settings_title),
            settingsBack = stringResource(R.string.settings_back),
            settingsClipboardOnPaste = stringResource(R.string.settings_clipboard_on_paste),
            settingsClipboardOnPasteDesc = stringResource(R.string.settings_clipboard_on_paste_desc),
            settingsVibrateOnRecord = stringResource(R.string.settings_vibrate_on_record),
            shareLog = stringResource(R.string.share_log),
            logExplain = stringResource(R.string.log_explain),
            language = stringResource(R.string.interface_language),
            systemLanguage = stringResource(R.string.system_language),
            cancel = stringResource(R.string.model_cancel),
        ),
        onBack = onBack,
        clipboard = clipboard,
        setClipboardOnPaste = viewModel::setClipboardOnPaste,
        vibrate = vibrate,
        setVibrateOnRecord = viewModel::setVibrateOnRecord,
        language = language,
        setLanguage = { choice ->
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(choice.tag))
            language = choice
        },
        shareLog = { scope.launch { Journal.share(context) } },
        updates = { UpdateCard(settings = true) },
    ) {
        PermissionWarning(status, grant)
        val jobs = rememberModelJobs()
        ModelShortcut(onModels, downloading = jobs?.values?.any { !it.state.isFinished } == true,
            modifier = Modifier.animateContentSize(tween(280)))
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
    }
}
