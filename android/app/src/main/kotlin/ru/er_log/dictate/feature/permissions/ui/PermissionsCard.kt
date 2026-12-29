package ru.er_log.dictate.feature.permissions.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.*
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import ru.er_log.dictate.R
import ru.er_log.dictate.core.models.ModelStore
import ru.er_log.dictate.feature.models.LanguageChoices
import ru.er_log.dictate.feature.models.speechLabels
import ru.er_log.dictate.feature.home.ui.VoiceRibbon
import ru.er_log.dictate.feature.models.DownloadCards
import ru.er_log.dictate.feature.models.rememberModelJobs
import ru.er_log.dictate.feature.permissions.domain.Permission
import ru.er_log.dictate.feature.permissions.domain.PermissionStatus
import kotlinx.coroutines.flow.MutableStateFlow

private val steps = listOf(Permission.Microphone, Permission.Overlay, Permission.Accessibility)
private fun PermissionsUiState.missing() = steps.firstOrNull { statuses[it] == PermissionStatus.DENIED }
private val Permission.title get() = when (this) {
    Permission.Microphone -> R.string.allow_mic
    Permission.Overlay -> R.string.overlay_access
    Permission.Accessibility -> R.string.auto_paste
}
private val Permission.detail get() = when (this) {
    Permission.Microphone -> R.string.setup_mic
    Permission.Overlay -> R.string.overlay_instructions
    Permission.Accessibility -> R.string.auto_paste_hint
}

@Composable
internal fun rememberPermissionRequest(vm: PermissionsViewModel): (Permission) -> Unit {
    var denied by rememberSaveable { mutableStateOf(false) }
    var help by remember { mutableStateOf<Permission?>(null) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        denied = !granted
        vm.refresh()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }
    help?.let { permission ->
        val state by vm.uiState.collectAsStateWithLifecycle()
        if (state.statuses[permission] == PermissionStatus.GRANTED) {
            LaunchedEffect(permission) { help = null }
        } else {
            PermissionHelpSheet(permission, onDismiss = { help = null }, onOpenSettings = { vm.openSettings(permission) })
        }
    }
    return { permission ->
        when {
            permission != Permission.Microphone -> help = permission
            denied -> vm.openSettings(permission)
            else -> request.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
}

@Composable
internal fun PermissionWarning(state: PermissionsUiState, grant: (Permission) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val missing = state.missing()
    AnimatedVisibility(missing != null, enter = expandVertically() + slideInVertically { -it / 4 },
        exit = shrinkVertically()) {
        val permission = missing ?: return@AnimatedVisibility
        val amber = if (colors.background.luminance() < .5f) Color(0xFFFFB870) else Color(0xFF984700)
        Surface(onClick = { grant(permission) }, shape = MaterialTheme.shapes.large,
            color = colors.surfaceContainer, border = BorderStroke(1.dp, amber.copy(alpha = .46f))) {
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(34.dp).background(amber.copy(alpha = .12f), CircleShape),
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Warning, null, Modifier.size(19.dp), tint = amber)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(permission.title), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(permission.detail), color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(if (permission == Permission.Accessibility) R.string.configure_access
                            else R.string.setup_continue), color = amber, style = MaterialTheme.typography.labelLarge)
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(18.dp), tint = amber)
                    }
                }
            }
        }
    }
}

@Composable
private fun SetupProgress(completed: List<Boolean>, current: Int) {
    val colors = MaterialTheme.colorScheme
    val accent = if (colors.background.luminance() < .5f) Color(0xFFFFB870) else Color(0xFF984700)
    Row(Modifier.fillMaxWidth().height(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        completed.forEachIndexed { index, done ->
            val active = index == current
            val color by animateColorAsState(when {
                active -> accent
                done -> colors.primary
                else -> colors.outline
            }, label = "Setup segment color")
            val height by animateDpAsState(when {
                active -> 8.dp
                done -> 5.dp
                else -> 3.dp
            }, spring(.85f, 450f), label = "Setup segment height")
            Box(Modifier.weight(1f).height(height).background(color, CircleShape))
        }
    }
}

@Composable
internal fun SetupScreen(models: () -> Unit, finish: () -> Unit) {
    val vm = koinViewModel<PermissionsViewModel>()
    val state by vm.uiState.collectAsStateWithLifecycle()
    val store = koinInject<ModelStore>()
    val library by store.library.collectAsStateWithLifecycle()
    val choices by store.languages.collectAsStateWithLifecycle()
    val automatic by store.automatic.collectAsStateWithLifecycle()
    val grant = rememberPermissionRequest(vm)
    val colors = MaterialTheme.colorScheme
    val jobs = rememberModelJobs()
    if (jobs == null || state.statuses.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    val downloading = jobs.values.any { !it.state.isFinished }
    val completed = listOf(library.active != null || downloading) +
        steps.map { state.statuses[it] == PermissionStatus.GRANTED }
    val step = completed.indexOf(false).takeIf { it >= 0 } ?: completed.size
    Surface(Modifier.fillMaxSize(), color = colors.background) {
        Column(Modifier.safeDrawingPadding().widthIn(max = 600.dp).fillMaxHeight()) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall)
                    if (step < completed.size) {
                        Text(stringResource(R.string.setup_step, step + 1, completed.size),
                            color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                    }
                }
                Surface(shape = MaterialTheme.shapes.extraLarge, color = Color(0xFF102E2A)) {
                    VoiceRibbon(remember { MutableStateFlow(0f) }, false, false, Modifier.fillMaxWidth().height(135.dp))
                }
                SetupProgress(completed, step)
                AnimatedContent(step, transitionSpec = {
                    slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Start) togetherWith
                        slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.Start)
                }, label = "Setup step") { index ->
                    val permission = steps.getOrNull(index - 1)
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text(stringResource(permission?.title ?: when {
                            index == 0 -> R.string.models_title
                            library.active == null -> R.string.setup_configured
                            else -> R.string.ready
                        }),
                            style = MaterialTheme.typography.headlineSmall)
                        Text(stringResource(permission?.detail ?: when {
                            index == 0 -> R.string.model_help
                            library.active == null -> R.string.setup_background
                            else -> R.string.overlay_tap_hint
                        }),
                            style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
                        if (index == 0) LanguageChoices(speechLabels(), choices, automatic, store::setAutomatic, store::setLanguages)
                        Button(onClick = {
                            when {
                                permission != null -> grant(permission)
                                index == 0 -> models()
                                else -> finish()
                            }
                        }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                            Text(stringResource(if (index == 0) R.string.select_language else R.string.setup_continue))
                        }
                    }
                }
                DownloadCards(models, jobs)
            }
            if (step < completed.size) TextButton(
                onClick = finish,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 8.dp),
                colors = ButtonDefaults.textButtonColors(
                    contentColor = if (colors.background.luminance() < .5f) Color(0xFFB2B7B6) else Color(0xFF626767)
                )
            ) {
                Text(stringResource(R.string.setup_later), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
