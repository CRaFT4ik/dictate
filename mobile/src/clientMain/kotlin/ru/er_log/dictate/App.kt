package ru.er_log.dictate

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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ru.er_log.dictate.core.theme.*
import androidx.compose.foundation.lazy.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.sp
import ru.er_log.dictate.feature.home.ui.StudioPanel

@Composable
internal fun MobileApp(c: MobileClient) = DictateTheme {
    val snackbar = remember { SnackbarHostState() }
    val start = remember { if (c.platform.preference("setup") == "done") "home" else "setup" }
    var models by remember { mutableStateOf(false) }
    LaunchedEffect(c.notice) {
        if (c.notice.isNotEmpty()) {
            snackbar.showSnackbar(c.notice)
            c.notice = ""
        }
    }
    Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { insets ->
        Box(Modifier.fillMaxSize().padding(insets), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.widthIn(max = 620.dp).fillMaxSize()) {
                DictateNavigation(start, models, { models = false }, { c.platform.save("setup", "done") },
                    setup = { open, done -> Setup(c, open, done) },
                    home = { settings -> Home(c, settings) { models = true } },
                    models = { setup, back -> Models(c, setup, back) },
                    settings = { open, back -> Settings(c, open, back) })
            }
        }
    }
}

@Composable
internal fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(22.dp))
        .animateContentSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
}

@Composable
internal fun Title(text: String) = Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

@Composable
internal fun Hint(text: String) = Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant,
    style = MaterialTheme.typography.bodyMedium)

@Composable
internal fun Brand() {
    Canvas(Modifier.size(38.dp).background(Ink, RoundedCornerShape(12.dp))) {
        listOf(.12f, .35f, .54f, .23f, .1f).forEachIndexed { index, h ->
            val x = size.width * (.21f + .145f * index)
            drawLine(Mint, Offset(x, center.y - size.height * h / 2), Offset(x, center.y + size.height * h / 2),
                size.width * .075f, StrokeCap.Round)
        }
    }
}

@Composable
internal fun Mic(stop: Boolean, label: String, modifier: Modifier = Modifier) {
    Canvas(modifier.size(26.dp).semantics { contentDescription = label }) {
        val u = size.minDimension / 24
        if (stop) drawRoundRect(Ink, Offset(5*u, 5*u), Size(14*u, 14*u), CornerRadius(3*u))
        else {
            drawRoundRect(Ink, Offset(8.5f*u, 2*u), Size(7*u, 12*u), CornerRadius(4*u))
            drawArc(Ink, 0f, 180f, false, Offset(5*u, 3*u), Size(14*u, 14*u),
                style = androidx.compose.ui.graphics.drawscope.Stroke(2*u, cap = StrokeCap.Round))
            drawLine(Ink, Offset(12*u, 17*u), Offset(12*u, 21*u), 2*u, StrokeCap.Round)
        }
    }
}

@Composable
private fun Home(c: MobileClient, settings: () -> Unit, models: () -> Unit) {
    var clear by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Brand()
                Column(Modifier.weight(1f)) {
                    Text("Dictate", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Hint(c.active?.language ?: c.t(if (c.pending) "model_loading" else "select_language"))
                }
                IconButton(settings) { Icon(Icons.Default.Settings, c.t("settings_title")) }
            }
        }
        item {
            val label = c.t(when {
                c.recording -> "listening"
                c.stage == Stage.Decoding -> "working"
                c.active == null && c.pending -> "model_loading"
                c.active == null -> "select_language"
                !c.microphone -> "allow_mic"
                else -> "dictate_now"
            })
            BoxWithConstraints {
                StudioPanel(c.recording, c.stage == Stage.Decoding, true, label, c.t("dictate_stop"),
                    c.t("recording_cancel"), c.level, maxWidth < 336.dp || androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.15f,
                    !c.reduceMotion, {
                        when {
                            c.recording -> c.stop()
                            c.active == null -> models()
                            else -> c.start()
                        }
                    }, c::cancel, {
                        val ticks = c.elapsed
                        Text(clock(ticks / 10) + "." + ticks % 10, color = Color.White,
                            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"))
                    }) { Mic(it, if (it) c.t("dictate_stop") else label) }
            }
        }
        if (!c.microphone) item { Permission(c, false) }
        if (c.preview.isNotBlank()) item { Panel { Text(c.preview) } }
        if (c.pending) item { Downloads(c) }
        if (c.updateLink.isNotBlank()) item { Update(c) }
        item { Stats(c) }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Title(c.t("history"))
                Spacer(Modifier.weight(1f))
                if (c.history.isNotEmpty()) TextButton({ clear = true }) { Text(c.t("clear")) }
            }
            if (c.history.isEmpty()) Hint(c.t("history_hint"))
        }
        items(c.history.size, key = { "phrase-" + (c.history.size - it) }) { index ->
            val text = c.history[index]
            Row(Modifier.animateItem().fillMaxWidth().clip(RoundedCornerShape(18.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer).clickable(onClickLabel = c.t("copy")) {
                    c.platform.writeClipboard(text)
                    c.notice = c.t("copied")
                }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(text, Modifier.weight(1f))
                Text(c.t("copy"), Modifier.padding(start = 8.dp), color = MaterialTheme.colorScheme.primary)
            }
        }
    }
    if (clear) Confirm(c, c.t("clear_history"), c.t("clear"), { clear = false }) { c.history.clear() }
}

internal fun clock(seconds: Int) = (seconds / 60).toString().padStart(2, '0') + ":" +
    (seconds % 60).toString().padStart(2, '0')

@Composable
private fun Stats(c: MobileClient) = Panel {
    val days = c.days
    val words = days.sumOf { it.words }
    val seconds = days.sumOf { it.seconds }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Title(c.t("stats_last_seven"))
        Spacer(Modifier.weight(1f))
        if (seconds >= 30) Hint(c.t("stats_pace").replace("%1\$d", (words * 60 / seconds + .5).toInt().toString()))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("stats_words" to words.toString(), "stats_phrases" to days.sumOf { it.phrases }.toString(),
            "stats_duration" to clock(seconds.toInt())).forEach { (key, value) ->
            Column(Modifier.weight(1f)) {
                Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Hint(c.t(key))
            }
        }
    }
    val peak = days.maxOfOrNull { it.words }?.coerceAtLeast(1) ?: 1
    if (words == 0) Hint(c.t("stats_empty")) else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        days.forEach { day ->
            val fraction by animateFloatAsState(day.words.toFloat() / peak, spring(.8f, 250f))
            Column(Modifier.weight(1f).semantics { contentDescription = day.label + ", " + day.words },
                horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().height(62.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(9.dp)),
                    contentAlignment = Alignment.BottomCenter) {
                    Box(Modifier.fillMaxWidth().fillMaxHeight(fraction.coerceIn(0f, 1f))
                        .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(9.dp)))
                }
                Hint(day.label)
            }
        }
    }
}
