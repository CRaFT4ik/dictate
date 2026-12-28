package ru.er_log.dictate.feature.home.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.NumberFormat
import java.time.format.DateTimeFormatter
import kotlin.math.roundToLong
import org.koin.compose.koinInject
import ru.er_log.dictate.R
import ru.er_log.dictate.feature.stats.domain.DailyWords
import ru.er_log.dictate.feature.stats.domain.StatsRepository
import ru.er_log.dictate.feature.stats.domain.WeekStats

@Composable
internal fun StatsCard() {
    val result by koinInject<StatsRepository>().week.collectAsStateWithLifecycle(initialValue = null)
    val stats = result ?: return
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.stats_last_seven), Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            stats.wordsPerMinute?.let {
                Text(stringResource(R.string.stats_pace, it),
                    Modifier.background(colors.primaryContainer, CircleShape).padding(horizontal = 10.dp, vertical = 4.dp),
                    color = colors.onPrimaryContainer, style = MaterialTheme.typography.labelMedium)
            }
        }
        Surface(color = colors.surfaceContainer, shape = MaterialTheme.shapes.large,
            border = BorderStroke(1.dp, colors.outlineVariant)) {
            Column(Modifier.fillMaxWidth().animateContentSize(tween(320)).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (stats.phrases == 0) {
                    Text(stringResource(R.string.stats_empty), style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant)
                } else {
                    Totals(stats)
                    HorizontalDivider(color = colors.outlineVariant)
                    WordsChart(stats.days)
                }
            }
        }
    }
}

@Composable
private fun Totals(stats: WeekStats) {
    val locale = LocalConfiguration.current.locales[0]
    val numbers = remember(locale) { NumberFormat.getIntegerInstance(locale) }
    val metrics = listOf(
        stringResource(R.string.stats_words) to numbers.format(stats.words),
        stringResource(R.string.stats_phrases) to numbers.format(stats.phrases),
        stringResource(R.string.stats_duration) to duration(stats.seconds),
    )
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale
        if (maxWidth < 252.dp * scale || metrics.any { it.second.length > 7 }) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                metrics.forEach { (label, value) ->
                    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium)
                        MetricValue(value)
                    }
                }
            }
        } else {
            Row(Modifier.fillMaxWidth()) {
                metrics.forEach { (label, value) ->
                    Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                        MetricValue(value)
                        Text(label, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricValue(value: String) {
    AnimatedContent(value, transitionSpec = {
        slideInVertically(tween(280)) { it } togetherWith slideOutVertically(tween(280)) { -it }
    }, label = "Weekly total") {
        Text(it, color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun duration(seconds: Double?): String {
    if (seconds == null) return "—"
    val total = seconds.roundToLong()
    return when {
        total == 0L -> stringResource(R.string.stats_subsecond)
        total < 60 -> stringResource(R.string.stats_seconds, total)
        total < 3600 -> stringResource(R.string.stats_minutes, total / 60, total % 60)
        else -> stringResource(R.string.stats_hours, total / 3600, total / 60 % 60)
    }
}

@Composable
private fun WordsChart(days: List<DailyWords>) {
    val colors = MaterialTheme.colorScheme
    val locale = LocalConfiguration.current.locales[0]
    val shortDay = remember(locale) { DateTimeFormatter.ofPattern("EEE", locale) }
    val fullDay = remember(locale) { DateTimeFormatter.ofPattern("EEEE, d MMMM", locale) }
    val peak = days.maxOf { it.words }.coerceAtLeast(1)
    var shown by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    Text(stringResource(R.string.stats_daily), style = MaterialTheme.typography.labelLarge)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // At large font sizes transpose the chart so each day keeps its exact value.
        val scale = LocalDensity.current.fontScale
        val digits = peak.toString().length
        val wideLabels = maxWidth < (maxOf(3, digits) * days.size * 8).dp * scale
        @Composable
        fun Day(day: DailyWords, modifier: Modifier) {
            val today = day == days.last()
            val description = stringResource(R.string.stats_daily_description, day.date.format(fullDay), day.words)
            val group = modifier.clearAndSetSemantics { contentDescription = description }
            val label = day.date.format(shortDay).trimEnd('.').take(3)
            val value = if (day.words > 0) day.words.toString() else "–"
            val ink = if (today) colors.primary else colors.onSurfaceVariant
            val weight = if (today) FontWeight.Bold else FontWeight.Normal
            val style = MaterialTheme.typography.labelSmall
            val fraction = if (shown) day.words.toFloat() / peak else 0f
            if (wideLabels) {
                Row(group, verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(label, Modifier.width(36.dp * scale), color = ink,
                        fontWeight = weight, style = style)
                    WordBar(fraction, today, true, Modifier.weight(1f).height(10.dp))
                    Text(value, Modifier.width((digits * 9).dp * scale), textAlign = TextAlign.End,
                        style = style, color = ink, fontWeight = weight)
                }
            } else {
                Column(group, horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(value, style = style, color = ink, fontWeight = weight)
                    WordBar(fraction, today, false, Modifier.width(17.dp).height(48.dp))
                    Text(label, color = ink, fontWeight = weight, style = style)
                }
            }
        }
        if (wideLabels) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                days.forEach { Day(it, Modifier.fillMaxWidth()) }
            }
        } else {
            Row(Modifier.fillMaxWidth()) {
                days.forEach { Day(it, Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun WordBar(fraction: Float, today: Boolean, horizontal: Boolean, modifier: Modifier) {
    val scale by animateFloatAsState(fraction, tween(360), label = "Words per day")
    val colors = MaterialTheme.colorScheme
    val fill = colors.primary.copy(alpha = if (today) 1f else .68f)
    Canvas(modifier) {
        val corner = CornerRadius(size.minDimension / 2)
        drawRoundRect(colors.surfaceContainerHigh, cornerRadius = corner)
        if (scale > 0f) {
            val width = if (horizontal) (size.width * scale).coerceAtLeast(2.dp.toPx()) else size.width
            val height = if (horizontal) size.height else (size.height * scale).coerceAtLeast(2.dp.toPx())
            drawRoundRect(fill, Offset(0f, size.height - height), Size(width, height), corner)
        }
    }
}
