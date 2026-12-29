package ru.er_log.dictate

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ru.er_log.dictate.core.theme.*
import ru.er_log.dictate.core.models.label
import androidx.compose.ui.geometry.*
import androidx.compose.ui.semantics.*
import ru.er_log.dictate.feature.home.ui.*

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
    // The dashboard and settings already handle their own system insets.
    Surface(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.widthIn(max = 620.dp).fillMaxSize()) {
                DictateNavigation(start, models, { models = false }, { c.platform.save("setup", "done") },
                    setup = { open, done ->
                        Box(Modifier.safeDrawingPadding()) { Setup(c, open, done) }
                    },
                    home = { settings -> Home(c, settings) { models = true } },
                    models = { setup, back ->
                        Box(Modifier.safeDrawingPadding()) { Models(c, setup, back) }
                    },
                    settings = { open, back -> Settings(c, open, back) })
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).safeDrawingPadding())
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
    StudioDashboard(
        title = "Dictate",
        status = when {
            c.recording -> c.t("listening")
            c.stage == Stage.Decoding -> c.t("working")
            c.active != null && c.microphone -> c.active!!.let { it.label(c.activeCode(it)) }
            else -> c.t("setup")
        },
        settingsLabel = c.t("settings_title"),
        copyright = "Eldar Tim. © 2026-now",
        busy = c.stage != Stage.Idle,
        ready = c.active != null && c.microphone,
        onNavigateToSettings = settings,
        studio = {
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
                    }, c::cancel, { StudioTimer(c.elapsed.toLong()) }) {
                    Mic(it, if (it) c.t("dictate_stop") else label)
                }
            }
        },
        permissions = { if (!c.microphone) Permission(c, false) },
        downloads = { Downloads(c) },
        preview = c.preview,
        updates = { if (c.updateLink.isNotBlank()) Update(c) },
        stats = { Stats(c) },
        history = {
            PhraseHistory(c.history, HistoryLabels(
                c.t("clear"),
                c.t("clear_history"),
                c.t("copied"),
                c.t("copy"),
                c.t("history"),
                c.t("history_hint"),
                c.t("model_cancel"),
            ), c.platform::timeLabel, c.history::clear, c.platform::writeClipboard)
        }
    )
}

internal fun clock(seconds: Int) = (seconds / 60).toString().padStart(2, '0') + ":" +
    (seconds % 60).toString().padStart(2, '0')

@Composable
private fun Stats(c: MobileClient) {
    val words = c.days.sumOf { it.words }
    val seconds = c.days.sumOf { it.seconds }
    val phrases = c.days.sumOf { it.phrases }
    WeekPanel(
        title = c.t("stats_last_seven"),
        pace = if (seconds >= 30) c.t("stats_pace").replace("%1\$d", (words * 60 / seconds + .5).toInt().toString()) else null,
        emptyHint = c.t("stats_empty"),
        chartTitle = c.t("stats_daily"),
        metrics = if (phrases == 0) emptyList() else listOf(
            c.t("stats_words") to words.toString(),
            c.t("stats_phrases") to phrases.toString(),
            c.t("stats_duration") to clock(seconds.toInt()),
        ),
        days = c.days.map { day ->
            ChartDay(day.label, c.t("stats_daily_description").replace("%1\$s", day.label)
                .replace("%2\$d", day.words.toString()), day.words.toLong())
        },
    )
}
