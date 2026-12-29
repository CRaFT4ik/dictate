package ru.er_log.dictate.feature.models

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.er_log.dictate.core.models.*

class SpeechLabels(
    val primary: String, val extra: String, val find: String, val all: String,
    val installed: String, val close: String, val noResults: String,
    val detect: String, val hint: String,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LanguageChoices(
    labels: SpeechLabels, choices: List<String>, automatic: Boolean, setAutomatic: (Boolean) -> Unit,
    change: (List<String>) -> Unit,
) {
    var selecting by rememberSaveable { mutableStateOf<String?>(null) }
    FlowRow(Modifier.fillMaxWidth().animateContentSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(true, { selecting = "main" },
            { Text(labels.primary + " · " + speechNames.getValue(choices.first())) })
        for (extra in choices.drop(1)) {
            InputChip(true, { change(choices - extra) }, { Text(speechNames.getValue(extra) + "  ×") })
        }
        AssistChip({ selecting = "extra" }, { Text("+ " + labels.extra) })
    }
    androidx.compose.animation.AnimatedVisibility(choices.size > 1) {
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(labels.detect, style = MaterialTheme.typography.titleSmall)
                Text(labels.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(automatic, setAutomatic)
        }
    }
    selecting?.let { mode ->
        var query by rememberSaveable { mutableStateOf("") }
        val matches = remember(query) {
            val filter = query.trim()
            speechNames.keys.filter {
                it.contains(filter, true) || speechNames.getValue(it).contains(filter, true) ||
                    searchNames[it].orEmpty().contains(filter, true)
            }.sortedBy { speechNames[it] }
        }
        AlertDialog(onDismissRequest = { selecting = null },
            title = { Text(if (mode == "main") labels.primary else labels.extra) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(labels.find) })
                    if (matches.isEmpty()) Text(labels.noResults)
                    LazyColumn(Modifier.heightIn(max = 350.dp)) {
                        items(matches, key = { it }) { code ->
                            val chosen = if (mode == "main") code == choices.first() else code in choices
                            Row(Modifier.fillMaxWidth().clickable(enabled = mode == "main" || code != choices.first()) {
                                if (mode == "main") {
                                    change(listOf(code) + (if (code in choices) choices - code else choices.drop(1)))
                                    selecting = null
                                } else change(if (chosen) choices - code else choices + code)
                            }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (mode == "main") RadioButton(chosen, null)
                                else Checkbox(chosen, null, enabled = code != choices.first())
                                Text(speechNames.getValue(code), Modifier.weight(1f).padding(horizontal = 10.dp))
                                Text(code, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton({ selecting = null }) { Text(labels.close) } })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SpeechCatalog(
    labels: SpeechLabels, choices: List<String>, automatic: Boolean, setAutomatic: (Boolean) -> Unit,
    change: (List<String>) -> Unit,
    installed: Set<SpeechModel>, active: SpeechModel?, activeCode: String?,
    modifier: Modifier = Modifier, card: @Composable (SpeechModel, String, (String) -> Unit) -> Unit,
) {
    var filter by rememberSaveable { mutableStateOf("") }
    val list = rememberLazyListState()
    val shown = remember(choices, filter, installed, active) {
        SpeechModel.entries.filter { model ->
            when (filter) {
                "*" -> true
                "#" -> model in installed
                else -> model == active || model.codes.any { it in choices }
            }
        }.sortedBy { model ->
            choices.indexOfFirst { it in model.codes }.let { if (it < 0) Int.MAX_VALUE else it }
        }
    }
    LaunchedEffect(filter, choices) { list.scrollToItem(0) }
    LazyColumn(modifier, state = list, contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item("languages") {
            LanguageChoices(labels, choices, automatic, setAutomatic) { filter = ""; change(it) }
            if (active?.tinyPack != null && activeCode != null && choices.size > 1 && automatic) {
                val extra = active.additionalLanguages(activeCode, choices, installed, true)
                val names = (listOf(activeCode) + extra.keys).joinToString(" · ") { speechNames.getValue(it) }
                Text("TinyASR · $names", style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(filter == "*", { filter = if (filter == "*") "" else "*" }, { Text(labels.all) })
                FilterChip(filter == "#", { filter = if (filter == "#") "" else "#" },
                    { Text(labels.installed + " · " + installed.size) })
            }
        }
        if (shown.isEmpty()) item { Text(labels.noResults) }
        items(shown, key = { it.id }) { model ->
            val initial = activeCode?.takeIf { active == model && it in model.codes } ?: model.preferredCode(choices)
            var code by rememberSaveable(initial) { mutableStateOf(initial) }
            Column(Modifier.animateItem()) {
                card(model, code) { code = it }
            }
        }
    }
}
