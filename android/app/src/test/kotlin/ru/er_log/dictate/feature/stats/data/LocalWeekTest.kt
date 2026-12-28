package ru.er_log.dictate.feature.stats.data

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.er_log.dictate.core.db.RecognitionEvent

class LocalWeekTest {
    private val week = LocalWeek(LocalDate.of(2026, 11, 1), ZoneId.of("America/New_York"))

    private fun event(time: String, words: Int, seconds: Double) = RecognitionEvent(
        timestampUtcMs = Instant.parse(time).toEpochMilli(), words = words, durationSec = seconds)

    @Test fun repeatedHourAndLateEveningCountForSameLocalDay() {
        assertEquals(169L, Duration.between(week.start, week.end).toHours())
        val result = week.summarize(listOf(
            event("2026-10-26T04:00:00Z", 5, 5.0),
            event("2026-11-01T05:30:00Z", 8, 4.0),
            event("2026-11-01T06:30:00Z", 16, 8.0),
            event("2026-11-02T04:59:59Z", 31, 13.0),
        ))
        assertEquals(listOf(5L, 0L, 0L, 0L, 0L, 0L, 55L), result.days.map { it.words })
        assertEquals(4, result.phrases)
        assertEquals(120, result.wordsPerMinute)
    }

    @Test fun incompleteOrBriefSamplesDoNotShowAFalseSpeakingRate() {
        val phrase = event("2026-10-31T12:00:00Z", 4, 1.0)
        assertNull(week.summarize(listOf(phrase)).wordsPerMinute)
        val missing = week.summarize(listOf(phrase.copy(durationSec = 60.0), phrase.copy(durationSec = 0.0)))
        assertEquals(8L, missing.words)
        assertNull(missing.seconds)
        assertNull(missing.wordsPerMinute)
    }
}
