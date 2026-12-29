package ru.er_log.dictate.feature.home.ui

import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.*
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import ru.er_log.dictate.feature.models.DownloadCards
import ru.er_log.dictate.feature.models.rememberModelJobs
import ru.er_log.dictate.R
import ru.er_log.dictate.feature.updates.UpdateCard
import ru.er_log.dictate.core.models.ModelStore
import ru.er_log.dictate.core.transcribe.*
import ru.er_log.dictate.feature.permissions.domain.Permission
import ru.er_log.dictate.feature.permissions.domain.PermissionStatus
import ru.er_log.dictate.feature.permissions.ui.*

@Composable
fun HomeScreen(viewModel: PermissionsViewModel = koinViewModel(), onNavigateToSettings: () -> Unit) {
    val session = koinInject<DictationSession>()
    val capture by session.capture.collectAsStateWithLifecycle()
    val library by koinInject<ModelStore>().library.collectAsStateWithLifecycle()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val mic = state.statuses[Permission.Microphone] == PermissionStatus.GRANTED
    val jobs = rememberModelJobs()
    val downloading = jobs?.values?.any { !it.state.isFinished } == true
    val hasModel = library.active != null
    val access = rememberPermissionRequest(viewModel)
    LifecycleStartEffect(session) {
        onStopOrDispose { session.finish(Source.Studio) }
    }
    val preview by session.preview.collectAsStateWithLifecycle()
    StudioDashboard(
        title = stringResource(R.string.app_name),
        status = stringResource(when {
            capture?.processing == true -> R.string.working
            capture != null -> R.string.listening
            hasModel && mic -> R.string.ready
            else -> R.string.setup
        }),
        settingsLabel = stringResource(R.string.settings_title),
        copyright = stringResource(R.string.copyright),
        busy = capture != null,
        ready = hasModel && mic,
        onNavigateToSettings = onNavigateToSettings,
        studio = {
            Studio(capture, session.level, hasModel, mic, downloading, onAction = {
                when {
                    capture != null -> session.finish(Source.Studio)
                    !hasModel -> onNavigateToSettings()
                    !mic -> access(Permission.Microphone)
                    else -> session.start(Source.Studio)
                }
            }, onCancel = { session.finish(Source.Studio, discard = true) })
        },
        permissions = { PermissionWarning(state, access) },
        downloads = { DownloadCards(onNavigateToSettings, jobs) },
        preview = if (capture?.source == Source.Studio) preview else "",
        updates = { UpdateCard() },
        stats = { StatsCard() },
        history = { RecentPhrases(session) },
    )
}
