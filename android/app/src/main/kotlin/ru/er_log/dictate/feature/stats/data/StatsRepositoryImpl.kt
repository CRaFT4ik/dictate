package ru.er_log.dictate.feature.stats.data

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import ru.er_log.dictate.core.db.RecognitionEvent
import ru.er_log.dictate.core.db.RecognitionEventDao
import ru.er_log.dictate.core.diagnostics.Journal
import ru.er_log.dictate.feature.stats.domain.DailyWords
import ru.er_log.dictate.feature.stats.domain.StatsRepository
import ru.er_log.dictate.feature.stats.domain.WeekStats

/** A cold flow so resuming the app also refreshes the system date and time zone. */
internal class StatsRepositoryImpl(dao: RecognitionEventDao) : StatsRepository {
    @OptIn(ExperimentalCoroutinesApi::class)
    override val week = flow {
        while (true) {
            val zone = ZoneId.systemDefault()
            val week = LocalWeek(LocalDate.now(zone), zone)
            emit(week)
            delay(Duration.between(Instant.now(), week.end).toMillis().coerceAtLeast(1L))
        }
    }.flatMapLatest { week ->
        dao.eventsBetween(week.start.toEpochMilli(), week.end.toEpochMilli()).map { week.summarize(it) }
    }.catch { Journal.event("Statistics unavailable", it) }
        .flowOn(Dispatchers.Default)
}

/** The seven local calendar days through today can span 167, 168 or 169 hours. */
internal class LocalWeek(today: LocalDate, private val zone: ZoneId) {
    private val first = today.minusDays(6)
    val start: Instant = first.atStartOfDay(zone).toInstant()
    val end: Instant = today.plusDays(1).atStartOfDay(zone).toInstant()

    fun summarize(events: List<RecognitionEvent>): WeekStats {
        val totals = LongArray(7)
        var seconds: Double? = 0.0
        for (event in events) {
            val date = Instant.ofEpochMilli(event.timestampUtcMs).atZone(zone).toLocalDate()
            val index = (date.toEpochDay() - first.toEpochDay()).toInt()
            totals[index] += event.words.toLong()
            seconds = if (event.durationSec.isFinite() && event.durationSec > 0) {
                seconds?.plus(event.durationSec)
            } else null
        }
        val days = totals.mapIndexed { i, words -> DailyWords(first.plusDays(i.toLong()), words) }
        return WeekStats(days, events.size, seconds)
    }
}
