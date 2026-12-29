package ru.er_log.dictate.feature.models

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.er_log.dictate.core.models.SpeechModel

@Composable
fun ModelLink(
    active: SpeechModel?, title: String, emptyLabel: String,
    onClick: () -> Unit, modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick = onClick, modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large, border = BorderStroke(1.dp, colors.outlineVariant),
        color = if (active == null) colors.primaryContainer else colors.surfaceContainer) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                AnimatedContent(active, transitionSpec = {
                    slideInVertically { it } togetherWith slideOutVertically { -it }
                }, label = "Active model") { model ->
                    Text(model?.let { it.language + " · " + it.title } ?:
                        emptyLabel,
                        color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
        }
    }
}

@Composable
fun DownloadProgress(
    percent: Int, waiting: Boolean, label: String, cancelLabel: String, cancel: (() -> Unit)?,
) {
    if (waiting || percent == 100) LinearProgressIndicator(Modifier.fillMaxWidth())
    else {
        val fraction by animateFloatAsState(percent / 100f, tween(340), label = "Model download")
        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
        if (cancel != null) TextButton(onClick = cancel) { Text(cancelLabel) }
    }
}

@Composable
fun ModelPanel(
    model: SpeechModel, active: Boolean, installed: Boolean,
    diskLabel: String, activeLabel: String, activateLabel: String,
    deleteLabel: String, downloadLabel: String, failure: String?,
    download: () -> Unit, activate: () -> Unit, delete: () -> Unit,
    canEdit: Boolean = true, progress: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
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
                    Text(model.title, style = MaterialTheme.typography.bodyMedium)
                }
                AnimatedVisibility(installed, enter = expandHorizontally() + scaleIn(spring(.58f, 500f)),
                    exit = shrinkHorizontally() + scaleOut()) {
                    IconButton(onClick = delete, enabled = canEdit) { Icon(Icons.Default.Delete, deleteLabel) }
                }
            }
            Text(diskLabel, style = MaterialTheme.typography.bodySmall)
            when {
                active -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Default.Check, null)
                    Text(activeLabel, style = MaterialTheme.typography.labelLarge)
                }
                installed -> FilledTonalButton(onClick = activate, enabled = canEdit, modifier = Modifier.fillMaxWidth()) {
                    Text(activateLabel)
                }
                progress != null -> progress()
                else -> {
                    if (failure != null) {
                        Text(failure, color = colors.error, style = MaterialTheme.typography.bodyMedium)
                    }
                    Button(onClick = download, modifier = Modifier.fillMaxWidth()) {
                        Text(downloadLabel)
                    }
                }
            }
        }
    }
}
