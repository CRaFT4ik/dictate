package ru.er_log.dictate

import ru.er_log.dictate.feature.settings.ui.SettingsLabels
import ru.er_log.dictate.feature.settings.ui.SettingsPage
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ru.er_log.dictate.core.theme.*
import ru.er_log.dictate.feature.models.ModelLink
import ru.er_log.dictate.feature.models.LanguageChoices
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import kotlin.math.roundToInt

@Composable
internal fun Permission(c: MobileClient, keyboard: Boolean) {
    val amber = Color(0xFFEE963B)
    Column(Modifier.fillMaxWidth().background(amber.copy(alpha = .10f), RoundedCornerShape(20.dp))
        .border(1.dp, amber.copy(alpha = .45f), RoundedCornerShape(20.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Info, null, tint = amber)
            Title(c.t(if (keyboard) "keyboard" else "allow_mic"))
        }
        Hint(c.t(if (keyboard) "keyboard_help" else "setup_mic"))
        if (keyboard) {
            var sample by remember { mutableStateOf("") }
            OutlinedTextField(sample, { sample = it.take(128) }, Modifier.fillMaxWidth(),
                label = { Text(c.t("try_keyboard")) }, singleLine = true)
        }
        Button(if (keyboard) c.platform::openSettings else c.platform::requestMicrophone) {
            Text(c.t(if (keyboard) "accessibility_help_open_settings" else "allow_mic"))
        }
    }
}

@Composable
internal fun Setup(c: MobileClient, models: () -> Unit, done: () -> Unit) {
    val step = when {
        !c.microphone -> 0
        c.active == null && !c.pending -> 1
        !c.keyboard -> 2
        else -> 3
    }
    Column(Modifier.fillMaxSize().padding(22.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Brand()
            Text("Dictate", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(4) {
                val color by animateColorAsState(when {
                    it < step -> MaterialTheme.colorScheme.primary.copy(alpha = .48f)
                    it == step -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.surfaceVariant
                })
                Box(Modifier.weight(1f).height(5.dp).background(color, CircleShape))
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            AnimatedContent(step, transitionSpec = {
                (slideInHorizontally { it } + fadeIn()) togetherWith (slideOutHorizontally { -it } + fadeOut())
            }) { page ->
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    when (page) {
                        0 -> Permission(c, false)
                        1 -> Panel {
                            Title(c.t("select_language"))
                            Hint(c.t("model_help"))
                            LanguageChoices(speechLabels(c), c.preferences, c.automatic, c::changeAutomatic, c::changePreferences)
                            Button(models) { Text(c.t("models_title")) }
                        }
                        2 -> Permission(c, true)
                        else -> Panel { Title(c.t("ready")); Hint(c.t("keyboard_usage")) }
                    }
                }
            }
            Downloads(c)
            if (c.pending) Hint(c.t("setup_background"))
        }
        if (step == 3) Button(done, Modifier.fillMaxWidth()) { Text(c.t("setup_continue")) }
        else TextButton(done, Modifier.fillMaxWidth()) { Text(c.t("setup_later"), color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun Toggle(c: MobileClient, key: String, default: Boolean) {
    var checked by remember(key) { mutableStateOf(c.platform.preference(key)?.toBoolean() ?: default) }
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch) {
        checked = it
        c.platform.save(key, it.toString())
    }.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(c.t(key), Modifier.weight(1f))
        Switch(checked, null)
    }
}

@Composable
private fun KeyboardOptions(c: MobileClient) = Panel {
    var size by remember { mutableIntStateOf(c.platform.preference("size")?.toIntOrNull() ?: 56) }
    var alpha by remember { mutableIntStateOf(c.platform.preference("transparency")?.toIntOrNull() ?: 0) }
    val diameter by animateDpAsState(size.dp, spring(.75f, 600f))
    val opacity by animateFloatAsState(1f - alpha / 100f)
    Title(c.t("keyboard"))
    Hint(c.t("keyboard_usage"))
    Box(Modifier.fillMaxWidth().height(78.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(diameter).graphicsLayer { this.alpha = opacity }.background(Mint, CircleShape),
            contentAlignment = Alignment.Center) { Mic(false, c.t("dictate_now")) }
    }
    Toggle(c, "overlay_toggle", true)
    Hint(c.t("overlay_size") + " · $size pt")
    Slider(size.toFloat(), { size = it.roundToInt() }, valueRange = 44f..72f,
        onValueChangeFinished = { c.platform.save("size", size.toString()) })
    Hint(c.t("overlay_transparency") + " · $alpha%")
    Slider(alpha.toFloat(), { alpha = it.roundToInt() }, valueRange = 0f..75f,
        onValueChangeFinished = { c.platform.save("transparency", alpha.toString()) })
    Toggle(c, "standby", false)
    Hint(c.t("standby_hint"))
}

@Composable
internal fun Update(c: MobileClient) = Panel {
    if (c.update.isNotBlank()) Title(c.update)
    if (c.updateLink.isNotBlank()) {
        Button({ c.platform.visit(c.updateLink) }) { Text(c.t("open_update")) }
        TextButton({
            c.platform.save("dismissed", c.update)
            c.versionStatus("", "")
        }) { Text(c.t("update_later")) }
    } else TextButton({ c.platform.checkUpdates() }) { Text(c.t("check_updates")) }
}

@Composable
internal fun Settings(c: MobileClient, models: () -> Unit, back: () -> Unit) {
    val copyKey = "settings_clipboard_on_paste"
    val vibrateKey = "settings_vibrate_on_record"
    var clipboard by remember { mutableStateOf(c.platform.preference(copyKey)?.toBoolean() ?: false) }
    var vibrate by remember { mutableStateOf(c.platform.preference(vibrateKey)?.toBoolean() ?: true) }
    SettingsPage(
        labels = SettingsLabels(
            settingsTitle = c.t("settings_title"),
            settingsBack = c.t("settings_back"),
            settingsClipboardOnPaste = c.t("settings_clipboard_on_paste"),
            settingsClipboardOnPasteDesc = c.t("settings_clipboard_on_paste_desc"),
            settingsVibrateOnRecord = c.t("settings_vibrate_on_record"),
            shareLog = c.t("share_log"),
            logExplain = c.t("log_explain"),
            language = c.t("interface_language"),
            systemLanguage = c.t("system_language"),
            cancel = c.t("model_cancel"),
        ),
        onBack = back,
        clipboard = clipboard,
        setClipboardOnPaste = {
            clipboard = it
            c.platform.save(copyKey, it.toString())
        },
        vibrate = vibrate,
        setVibrateOnRecord = {
            vibrate = it
            c.platform.save(vibrateKey, it.toString())
        },
        language = c.language,
        setLanguage = c::chooseLanguage,
        shareLog = c.platform::shareLog,
        updates = { Update(c) },
    ) {
        if (!c.microphone) Permission(c, false)
        if (!c.keyboard) Permission(c, true)
        ModelLink(c.active, c.t("models_title"), c.t(if (c.pending) "model_loading" else "model_choose"), models, languages = c.active?.let(c::activeLabel))
        Downloads(c)
        KeyboardOptions(c)
    }
}
