package ru.er_log.dictate.feature.settings.ui

import ru.er_log.dictate.core.i18n.InterfaceLanguage
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

data class SettingsLabels(
    val settingsTitle: String,
    val settingsBack: String,
    val settingsClipboardOnPaste: String,
    val settingsClipboardOnPasteDesc: String,
    val settingsVibrateOnRecord: String,
    val shareLog: String,
    val logExplain: String,
    val language: String,
    val systemLanguage: String,
    val cancel: String,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsPage(
    labels: SettingsLabels,
    onBack: () -> Unit,
    clipboard: Boolean,
    setClipboardOnPaste: (Boolean) -> Unit,
    vibrate: Boolean,
    setVibrateOnRecord: (Boolean) -> Unit,
    language: InterfaceLanguage,
    setLanguage: (InterfaceLanguage) -> Unit,
    shareLog: () -> Unit,
    updates: @Composable () -> Unit,
    platformControls: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Scaffold(topBar = {
        TopAppBar(title = {
            AnimatedContent(labels.settingsTitle, transitionSpec = {
                slideInVertically(tween(280)) { it } togetherWith slideOutVertically(tween(280)) { -it }
            }, label = "Settings title") { Text(it) }
        },
            navigationIcon = { IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, labels.settingsBack)
            } })
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            platformControls()
            Surface(shape = MaterialTheme.shapes.large, color = colors.surfaceContainer,
                border = BorderStroke(1.dp, colors.outlineVariant)) {
                Column {
                    LanguagePreference(labels, language, setLanguage)
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    Preference(labels.settingsClipboardOnPaste, clipboard,
                        setClipboardOnPaste, labels.settingsClipboardOnPasteDesc)
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    Preference(labels.settingsVibrateOnRecord, vibrate, setVibrateOnRecord)
                }
            }
            updates()
            Spacer(Modifier.weight(1f))
            Column(Modifier.align(Alignment.CenterHorizontally).animateContentSize(tween(280)),
                horizontalAlignment = Alignment.CenterHorizontally) {
                TextButton(onClick = shareLog,
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.onSurfaceVariant)) {
                    Icon(Icons.Default.Share, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(labels.shareLog, style = MaterialTheme.typography.labelMedium)
                }
                Text(labels.logExplain, style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}

@Composable
private fun Preference(label: String, checked: Boolean, change: (Boolean) -> Unit, detail: String? = null) {
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = change).padding(18.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(Modifier.weight(1f).animateContentSize(tween(280))) {
            Text(label, style = MaterialTheme.typography.titleMedium)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}
