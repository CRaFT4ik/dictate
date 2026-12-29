package ru.er_log.dictate.feature.models

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.saveable.rememberSaveable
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
import ru.er_log.dictate.core.models.*

@Composable
fun ModelLink(
    active: SpeechModel?, title: String, emptyLabel: String,
    onClick: () -> Unit, modifier: Modifier = Modifier, languages: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick = onClick, modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large, border = BorderStroke(1.dp, colors.outlineVariant),
        color = if (active == null) colors.primaryContainer else colors.surfaceContainer) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                AnimatedContent(active to languages, transitionSpec = {
                    slideInVertically { it } togetherWith slideOutVertically { -it }
                }, label = "Active model") { (model, label) ->
                    Text(model?.let { it.title + " · " + (label ?: it.label(it.codes.first())) } ?:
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModelPanel(
    model: SpeechModel, space: DeviceSpace, resources: ResourceLabels, active: Boolean, installed: Boolean,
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
                    Row(Modifier.size(40.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally)) {
                        for (height in listOf(7, 14, 21, 12, 6)) {
                            Box(Modifier.size(2.dp, height.dp).background(LocalContentColor.current, CircleShape))
                        }
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(model.title, style = MaterialTheme.typography.titleMedium)
                    Text(model.language, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                AnimatedVisibility(installed, enter = expandHorizontally() + scaleIn(spring(.58f, 500f)),
                    exit = shrinkHorizontally() + scaleOut()) {
                    IconButton(onClick = delete, enabled = canEdit) { Icon(Icons.Default.Delete, deleteLabel) }
                }
            }
            var expanded by rememberSaveable { mutableStateOf(false) }
            val capacity = model.capacity(space, installed, active)
            val warning = capacity in listOf(Capacity.Memory, Capacity.Disk, Capacity.Tight)
            Column(Modifier.fillMaxWidth().clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { expanded = !expanded }.padding(vertical = 6.dp)) {
                Text(diskLabel, style = MaterialTheme.typography.bodySmall)
                Text(resources.status.getValue(capacity) + if (expanded) "  −" else "  +",
                    color = if (warning) colors.error else colors.primary, style = MaterialTheme.typography.labelLarge)
                AnimatedVisibility(expanded) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (!installed) Text(resources.plan.replace("%1\$s", mb(model.installBytes)),
                            style = MaterialTheme.typography.bodySmall)
                        if (model.tinyPack != null) Text(resources.ram.replace("%1\$s", TINY_RAM_MIB.toString()),
                            style = MaterialTheme.typography.bodySmall)
                        Text(resources.processing, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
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

class ResourceLabels(val status: Map<Capacity, String>, val plan: String, val ram: String, val processing: String)

private fun mb(bytes: Long) = "${(bytes + 999_999) / 1_000_000} MB"
