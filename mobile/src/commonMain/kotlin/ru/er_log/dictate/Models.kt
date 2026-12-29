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
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ru.er_log.dictate.core.theme.*
import ru.er_log.dictate.core.models.*
import ru.er_log.dictate.feature.models.*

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
        content()
    }
}

@Composable
private fun Progress(c: MobileClient, model: SpeechModel, percent: Int, cancellable: Boolean = false) {
    val label = if (percent >= 100) c.t("model_installing") else "$percent%"
    DownloadProgress(percent, false, model.language + " · " + label, c.t("model_cancel"),
        if (cancellable && percent < 100) ({ c.platform.cancelDownload(model.id) }) else null)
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
    LaunchedEffect(c.pending) { c.platform.measureSpace() }
    val resources = ResourceLabels(mapOf(
        Capacity.Disk to c.t("capacity_disk"), Capacity.Memory to c.t("capacity_memory"),
        Capacity.Tight to c.t("capacity_tight"), Capacity.Fits to c.t("capacity_fits"),
        Capacity.Unknown to c.t("capacity_unknown")), c.t("capacity_plan"), c.t("capacity_ram"), c.t("capacity_no_ram"))
    Page(c, c.t("models_title"), back) {
        SpeechCatalog(speechLabels(c), c.preferences, c.automatic, c::changeAutomatic, c::changePreferences,
            c.installations.filterValues { it.path != null }.keys, c.active, c.active?.let(c::activeCode),
            Modifier.fillMaxSize()) { model, code, selectCode ->
            val state = c.installations[model] ?: Installation()
            ModelPanel(
                model, code, selectCode, c.space, resources, c.active == model && c.activeCode(model) == code, state.path != null,
                c.t("model_size").replace("%1\$s", "${model.diskBytes / 1000000} MB"),
                c.t("model_active"), c.t("model_activate"), c.t("model_delete"),
                if (state.failure != null) c.t("model_retry") else
                    c.t("model_download").replace("%1\$s", "${model.archiveBytes / 1000000} MB"),
                state.failure?.let(c::t),
                download = { c.fetch(model, code); if (setup) back() },
                activate = { c.select(model, code); if (setup) back() },
                delete = { deleting = model },
                canEdit = c.stage == Stage.Idle,
                progress = if (state.progress != null) {
                    { Progress(c, model, state.progress, cancellable = true) }
                } else null,
            )
        }
    }
    deleting?.let { model ->
        Confirm(c, c.t("model_confirm").replace("%1\$s", model.language), c.t("model_delete"), { deleting = null }) {
            c.remove(model)
        }
    }
}

@Composable
internal fun speechLabels(c: MobileClient) = SpeechLabels(
    c.t("speech_main"),
    c.t("speech_extra"),
    c.t("speech_find"),
    c.t("speech_all"),
    c.t("speech_installed"),
    c.t("speech_done"),
    c.t("speech_empty"),
    c.t("speech_detect"),
    c.t("speech_detect_hint"),
)
