package ru.er_log.dictate.feature.home.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.*
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import ru.er_log.dictate.feature.models.DownloadCards
import ru.er_log.dictate.feature.models.rememberModelJobs
import ru.er_log.dictate.R
import ru.er_log.dictate.feature.updates.UpdateCard
import ru.er_log.dictate.core.models.ModelStore
import ru.er_log.dictate.core.theme.Coral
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
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxSize(), color = colors.background) {
        Column(Modifier.safeDrawingPadding().widthIn(max = 680.dp).fillMaxSize()) {
            Column(Modifier.weight(1f).fillMaxWidth()
                .verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val ink = colors.primary
                    Canvas(Modifier.size(28.dp)) {
                        listOf(.25f, .65f, .88f, .42f, .2f).forEachIndexed { index, h ->
                            val x = size.width * (0.08f + index * 0.21f)
                            drawLine(ink, Offset(x, center.y * (1 - h)), Offset(x, center.y * (1 + h)),
                                3.2.dp.toPx(), StrokeCap.Round)
                        }
                    }
                    Text(stringResource(R.string.app_name), Modifier.padding(start = 9.dp).weight(1f),
                        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    val ready = hasModel && mic
                    val dot = when {
                        capture != null -> Coral
                        ready -> colors.primary
                        else -> androidx.compose.ui.graphics.Color(0xFFCE9236)
                    }
                    Box(Modifier.size(14.dp).background(dot.copy(alpha = 0.14f), CircleShape)
                        .padding(3.dp).background(dot, CircleShape))
                    Text(stringResource(when {
                        capture?.processing == true -> R.string.working
                        capture != null -> R.string.listening
                        ready -> R.string.ready
                        else -> R.string.setup
                    }), Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.labelMedium)
                    OutlinedIconButton(onClick = onNavigateToSettings, shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, colors.outlineVariant)) {
                        Icon(Icons.Default.Settings, stringResource(R.string.settings_title), Modifier.size(21.dp))
                    }
                }
                Studio(capture, session.level, hasModel, mic, downloading, onAction = {
                    when {
                        capture != null -> session.finish(Source.Studio)
                        !hasModel -> onNavigateToSettings()
                        !mic -> access(Permission.Microphone)
                        else -> session.start(Source.Studio)
                    }
                }, onCancel = { session.finish(Source.Studio, discard = true) })
                PermissionWarning(state, access)
                DownloadCards(onNavigateToSettings, jobs)
                val preview by session.preview.collectAsStateWithLifecycle()
                if (preview.isNotBlank() && capture?.source == Source.Studio) {
                    Text(preview.takeLast(250), style = MaterialTheme.typography.bodyLarge,
                        color = colors.onSurface, modifier = Modifier.padding(horizontal = 8.dp))
                }
                UpdateCard()
                StatsCard()
                RecentPhrases(session)
            }
            val underline = SpanStyle(textDecoration = TextDecoration.Underline)
            val copyright = stringResource(R.string.copyright)
            Text(buildAnnotatedString {
                withLink(LinkAnnotation.Url("https://eldar.tv/", TextLinkStyles(hoveredStyle = underline,
                    focusedStyle = underline))) { append(copyright) }
            }, Modifier.align(Alignment.CenterHorizontally).padding(10.dp),
                color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}
