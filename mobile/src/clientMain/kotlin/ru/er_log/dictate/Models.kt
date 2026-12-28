package ru.er_log.dictate

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ru.er_log.dictate.core.theme.*
import ru.er_log.dictate.core.models.SpeechModel

@Composable
internal fun Confirm(c: MobileClient, title: String, action: String, close: () -> Unit, confirm: () -> Unit) {
    AlertDialog(onDismissRequest = close, title = { Title(title) },
        confirmButton = { TextButton({ close(); confirm() }) { Text(action, color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(close) { Text(c.t("model_cancel")) } })
}

@Composable
internal fun Page(c: MobileClient, title: String, back: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, c.t("settings_back")) }
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
    }
}

@Composable
private fun Progress(c: MobileClient, model: SpeechModel, percent: Int) {
    val progress by animateFloatAsState(percent / 100f, tween(240))
    Row {
        Text(model.language, Modifier.weight(1f))
        Text(if (percent >= 100) c.t("model_installing") else "$percent%", color = MaterialTheme.colorScheme.primary)
    }
    LinearProgressIndicator({ progress }, Modifier.fillMaxWidth().height(7.dp).clip(CircleShape))
}

@Composable
internal fun Downloads(c: MobileClient) {
    if (c.pending) Panel {
        for (model in SpeechModel.entries) c.installations[model]?.progress?.let { Progress(c, model, it) }
    }
}

@Composable
internal fun Models(c: MobileClient, setup: Boolean, back: () -> Unit) {
    var deleting by remember { mutableStateOf<SpeechModel?>(null) }
    Page(c, c.t("models_title"), back) {
        Hint(c.t("model_help"))
        for (model in SpeechModel.entries) Panel {
            val state = c.installations[model] ?: Installation()
            val active = c.active == model
            Row(verticalAlignment = Alignment.CenterVertically) {
                Title(model.language)
                if (active) {
                    Spacer(Modifier.weight(1f))
                    Icon(Icons.Default.Check, c.t("model_active"), tint = MaterialTheme.colorScheme.primary)
                }
            }
            Hint(model.title + " · " + c.t("model_size").replace("%1\$s", "${model.diskBytes / 1000000} MB"))
            when {
                state.path != null -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (active) Hint(c.t("model_active"))
                        else TextButton({ c.select(model); if (setup) back() }, enabled = c.stage == Stage.Idle) {
                            Text(c.t("model_activate"))
                        }
                        Spacer(Modifier.weight(1f))
                        IconButton({ deleting = model }, enabled = c.stage == Stage.Idle) {
                            Icon(Icons.Default.Delete, c.t("model_delete"), tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
                state.progress != null -> {
                    Progress(c, model, state.progress)
                    if (state.progress < 100) TextButton({ c.platform.cancelDownload(model.id) }) {
                        Text(c.t("model_cancel"))
                    }
                }
                else -> {
                    state.failure?.let { Text(c.t(it), color = MaterialTheme.colorScheme.error) }
                    FilledTonalButton({
                        c.fetch(model)
                        if (setup) back()
                    }, Modifier.fillMaxWidth()) {
                        Text(if (state.failure != null) c.t("model_retry")
                            else c.t("model_download").replace("%1\$s", "${model.archiveBytes / 1000000} MB"))
                    }
                }
            }
        }
    }
    deleting?.let { model ->
        Confirm(c, c.t("model_confirm").replace("%1\$s", model.language), c.t("model_delete"), { deleting = null }) {
            c.remove(model)
        }
    }
}
