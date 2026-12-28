package ru.er_log.dictate.feature.stats.domain

import java.time.LocalDate
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.Flow

internal data class DailyWords(val date: LocalDate, val words: Long)

internal data class WeekStats(
    val days: List<DailyWords>,
    val phrases: Int,
    val seconds: Double?,
) {
    val words = days.sumOf { it.words }

    // One short utterance can give a misleading rate. Weight the sample by recorded time.
    val wordsPerMinute = seconds?.takeIf { it >= 30 }?.let { (words * 60.0 / it).roundToInt() }
}

internal interface StatsRepository {
    val week: Flow<WeekStats>
}
