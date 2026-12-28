package ru.er_log.dictate.core.models

import org.junit.Assert.*
import org.junit.Test

class SpeechWindowTest {
    private val voice = FloatArray(512) { .08f }
    private val quiet = FloatArray(512)

    @Test fun shortGapStaysInsidePhraseAndLongSilenceIsBounded() {
        val window = SpeechWindow()
        repeat(5) { window.append(voice) }
        repeat(12) { window.append(quiet) }
        assertFalse(window.paused)
        repeat(5) { window.append(voice) }
        repeat(25) { window.append(quiet) }
        assertTrue(window.paused)
        val size = window.size
        repeat(200) { assertFalse(window.append(quiet)) }
        assertEquals(size, window.size)
        assertEquals("Привет!", window.transcript("привет!", emptyArray(), floatArrayOf()))
        window.append(voice)
        assertFalse(window.paused)
        assertEquals(size + voice.size, window.audio().size)
        assertEquals(voice.first(), window.audio().first(), 0f)
    }

    @Test fun usesRevisedWordsAndKeepsExistingQuestionMarks() {
        val tokens = arrayOf(" куда", " мы", " идём", "?", " до", "мой", ",", " а", " потом")
        val times = floatArrayOf(0f, .3f, .5f, .7f, 1.6f, 1.8f, 1.9f, 3f, 3.2f)
        assertEquals("Куда мы идём? Домой. А потом", punctuate(
            tokens.joinToString(""), tokens, times, listOf(1.1f, 2.45f), false))
    }

    @Test fun streamingLatencyDoesNotMoveThePeriodOneWordEarlier() {
        val tokens = arrayOf(" turn", " the", " light", " on")
        assertEquals("Turn the light. On.", punctuate(
            "turn the light on", tokens, floatArrayOf(.2f, .7f, 1.1f, 2.1f), listOf(1.2f), true, .4f))
    }

    @Test fun bufferLimitDoesNotCutThroughTheResumedSentence() {
        val window = SpeechWindow()
        repeat(300) { window.append(voice) }
        repeat(25) { window.append(quiet) }
        window.transcript("первая", emptyArray(), floatArrayOf())
        val continuation = FloatArray(512) { .16f }
        repeat(237) { window.append(continuation) }
        assertTrue(window.needsSplit(512))
        assertEquals("Первая.", window.takeCompletedPrefix())
        assertNull(window.takeCompletedPrefix())
        assertEquals(237 * 512, window.size)
        assertTrue(window.audio().all { it == .16f })
        assertFalse(window.paused)
    }

    @Test fun contextRolloverKeepsTheLastSentenceAndResetsTiming() {
        val window = SpeechWindow()
        repeat(500) { window.append(voice) }
        repeat(24) { window.append(quiet) }
        assertFalse(window.needsSplit(512))
        window.append(quiet)
        assertTrue(window.needsSplit(512))
        window.clear()
        assertFalse(window.hasSpeech)
        assertFalse(window.paused)
        assertEquals(0, window.size)
    }
}
