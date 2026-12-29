package ru.er_log.dictate.feature.home.ui

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.NumberFormat
import java.time.format.DateTimeFormatter
import kotlin.math.roundToLong
import org.koin.compose.koinInject
import ru.er_log.dictate.R
import ru.er_log.dictate.feature.stats.domain.StatsRepository

@Composable
internal fun StatsCard() {
    val result by koinInject<StatsRepository>().week.collectAsStateWithLifecycle(initialValue = null)
    val stats = result ?: return
    val locale = LocalConfiguration.current.locales[0]
    val shortDay = remember(locale) { DateTimeFormatter.ofPattern("EEE", locale) }
    val fullDay = remember(locale) { DateTimeFormatter.ofPattern("EEEE, d MMMM", locale) }
    val numbers = remember(locale) { NumberFormat.getIntegerInstance(locale) }
    WeekPanel(
        title = stringResource(R.string.stats_last_seven),
        pace = stats.wordsPerMinute?.let { stringResource(R.string.stats_pace, it) },
        emptyHint = stringResource(R.string.stats_empty),
        chartTitle = stringResource(R.string.stats_daily),
        metrics = if (stats.phrases == 0) emptyList() else listOf(
            stringResource(R.string.stats_words) to numbers.format(stats.words),
            stringResource(R.string.stats_phrases) to numbers.format(stats.phrases),
            stringResource(R.string.stats_duration) to duration(stats.seconds),
        ),
        days = stats.days.map { day ->
            ChartDay(day.date.format(shortDay),
                stringResource(R.string.stats_daily_description, day.date.format(fullDay), day.words), day.words)
        },
    )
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
