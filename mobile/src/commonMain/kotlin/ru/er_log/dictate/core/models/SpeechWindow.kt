package ru.er_log.dictate.core.models

import kotlin.math.abs
import kotlin.math.sqrt

internal const val SAMPLE_RATE = 16_000

// Silence closes a sentence, not the input session. Keep the surrounding
// speech available to the decoder and cap long gaps to one pause.
internal class SpeechWindow {
    private val pcm = FloatArray(18 * SAMPLE_RATE)
    private var quiet = 0
    private var voiced = 0
    private var peak = 0.0
    private val boundaries = mutableListOf<Float>()
    private var checkpoint: String? = null
    private var checkpointSize = 0
    private var checkpointVoice = 0
    var size = 0
        private set
    val hasSpeech get() = voiced >= SAMPLE_RATE / 12
    val paused get() = quiet >= PAUSE && hasSpeech
    val speaking get() = quiet == 0 && voiced >= SAMPLE_RATE / 3

    // Prefer a natural boundary near the phrase model's context limit.
    fun needsSplit(count: Int) = size + count > pcm.size ||
        (size >= 16 * SAMPLE_RATE && paused)

    fun append(block: FloatArray): Boolean {
        if (block.isEmpty()) return false
        val rms = sqrt(block.sumOf { (it * it).toDouble() } / block.size)
        peak = maxOf(peak * .997, rms)
        val silent = rms <= (peak * .06).coerceIn(.004, .012)
        if (silent && quiet >= PAUSE) return false
        if (!silent) {
            if (paused) boundaries += (size - quiet / 2f) / SAMPLE_RATE
            voiced += block.size
            quiet = 0
        } else quiet += block.size
        block.copyInto(pcm, size)
        size += block.size
        return true
    }

    // FastConformer can emit the previous sentence again while catching up.
    fun waitingForContinuation(times: FloatArray, latency: Float): Boolean {
        val pause = boundaries.lastOrNull() ?: return false
        return (times.lastOrNull() ?: 0f) <= pause + latency
    }

    fun audio() = pcm.copyOf(size)

    fun transcript(text: String, tokens: Array<String>, times: FloatArray, latency: Float = 0f): String {
        val result = punctuate(text, tokens, times, boundaries, paused, latency)
        if (paused && result.isNotEmpty()) {
            checkpoint = result
            checkpointSize = size
            checkpointVoice = voiced
        }
        return result
    }

    // When the buffer fills mid-word, retain all audio since the last
    // sentence boundary. The next decode starts at that boundary, not mid-word.
    fun takeCompletedPrefix(): String? {
        val prefix = checkpoint ?: return null
        pcm.copyInto(pcm, 0, checkpointSize, size)
        size -= checkpointSize
        voiced -= checkpointVoice
        quiet = minOf(quiet, size)
        boundaries.clear()
        checkpoint = null
        return prefix
    }

    fun clear() {
        checkpoint = null
        size = 0
        quiet = 0
        voiced = 0
        peak = 0.0
        boundaries.clear()
    }

    private companion object {
        const val PAUSE = SAMPLE_RATE * 4 / 5
    }
}

// Re-map silence to the revised token timings on every decode. A word count
// from a preview would put the period in the wrong place after a correction.
internal fun punctuate(
    text: String, tokens: Array<String>, times: FloatArray,
    pauses: List<Float>, trailingPause: Boolean, latency: Float = 0f,
): String {
    val raw = text.trim()
    if (raw.isEmpty() || (pauses.isEmpty() && !trailingPause)) return raw
    val cuts = mutableSetOf<Int>()
    if (pauses.isNotEmpty() && tokens.size == times.size) {
        val decoded = tokens.joinToString("").replace('▁', ' ')
        if (decoded.trim() == raw) {
            var offset = -(decoded.length - decoded.trimStart().length)
            val gaps = mutableListOf<Pair<Float, Int>>()
            tokens.forEachIndexed { index, token ->
                if (index > 0 && offset > 0 && (token.startsWith(' ') || token.startsWith('▁'))) {
                    val gap = times[index] - times[index - 1]
                    if (gap >= .28f && offset < raw.length) gaps += (times[index] - latency - gap / 2) to offset
                }
                offset += token.length
            }
            for (pause in pauses) {
                val gap = gaps.minByOrNull { abs(it.first - pause) } ?: continue
                if (abs(gap.first - pause) <= .65f) cuts += gap.second
            }
        }
    }
    if (trailingPause) cuts += raw.length
    if (cuts.isEmpty()) return raw
    return buildString {
        var start = 0
        for (end in (cuts + raw.length).sorted()) {
            val part = raw.substring(start, end).trim()
            start = end
            if (part.isEmpty()) continue
            if (isNotEmpty()) append(' ')
            val sentence = part.replaceFirstChar { it.uppercaseChar() }
            if (end !in cuts) {
                append(sentence)
                continue
            }
            val body = sentence.trimEnd(',', ';', ':')
            append(body)
            val ending = body.trimEnd('»', '"', ')', '”').lastOrNull()
            if (ending != null && ending !in ".!?…") append('.')
        }
    }
}
