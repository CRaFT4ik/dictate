package ru.er_log.dictate.core.models

import kotlin.time.TimeSource
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal interface SpeechEngine : AutoCloseable {
    suspend fun recognize(audio: ReceiveChannel<FloatArray>, preview: ((String) -> Unit)?): String
}

internal class Hypothesis(val text: String, val tokens: Array<String>, val timestamps: FloatArray)

internal interface AudioStream {
    fun acceptWaveform(samples: FloatArray, rate: Int)
    fun inputFinished()
    fun ready(): Boolean
    fun decode()
    fun result(): Hypothesis
    fun release()
}

internal abstract class StreamingSpeech : SpeechEngine {
    protected abstract fun createStream(): AudioStream
    private val tokenLatency = .4f

    override suspend fun recognize(audio: ReceiveChannel<FloatArray>, preview: ((String) -> Unit)?): String {
        val window = SpeechWindow()
        val finished = mutableListOf<String>()
        var stream: AudioStream? = null
        var hypothesis = ""

        suspend fun decode(block: FloatArray?, final: Boolean) {
            val current = stream ?: createStream().also { stream = it }
            // After a pause the old stream is final. Replay the bounded context
            // once on resume, without publishing incomplete replay results.
            if (block != null) current.acceptWaveform(block, SAMPLE_RATE)
            if (final) {
                current.acceptWaveform(FloatArray(SAMPLE_RATE * 4 / 5), SAMPLE_RATE)
                current.inputFinished()
            }
            var changed = false
            while (current.ready()) {
                currentCoroutineContext().ensureActive()
                current.decode()
                changed = true
            }
            if (final || (changed && preview != null)) {
                val result = current.result()
                if (!final && window.waitingForContinuation(result.timestamps, tokenLatency)) return
                // The streaming model emits tokens with a chunk of right context.
                hypothesis = window.transcript(result.text, result.tokens, result.timestamps, latency = tokenLatency)
                if (hypothesis.isNotBlank()) preview?.invoke((finished + hypothesis).joinToString(" "))
            }
            if (final) {
                current.release()
                stream = null
            }
        }

        suspend fun flush() {
            if (stream != null) decode(null, true)
            if (hypothesis.isNotBlank()) finished += hypothesis
            hypothesis = ""
            window.clear()
        }

        try {
            for (samples in audio) {
                currentCoroutineContext().ensureActive()
                if (window.needsSplit(samples.size)) {
                    val prefix = window.takeCompletedPrefix()
                    if (prefix == null) flush() else {
                        finished += prefix
                        stream?.release()
                        stream = null
                        hypothesis = ""
                    }
                }
                val resume = stream == null && window.size > 0
                if (!window.append(samples)) continue
                decode(if (resume) window.audio() else samples, window.paused)
            }
            flush()
            return finished.joinToString(" ")
        } finally {
            stream?.release()
        }
    }

}

internal abstract class PhraseSpeech : SpeechEngine {
    protected abstract fun infer(samples: FloatArray): Hypothesis

    override suspend fun recognize(audio: ReceiveChannel<FloatArray>, preview: ((String) -> Unit)?): String {
        val phrases = mutableListOf<String>()
        val window = SpeechWindow()
        var previewAfter = 2 * SAMPLE_RATE
        var hypothesis = ""
        var decodedSize = 0

        fun decode() {
            if (!window.hasSpeech || window.size == decodedSize) return
            val result = infer(window.audio())
            hypothesis = window.transcript(result.text, result.tokens, result.timestamps)
            decodedSize = window.size
            if (hypothesis.isNotBlank()) preview?.invoke((phrases + hypothesis).joinToString(" "))
        }

        fun flush() {
            decode()
            if (hypothesis.isNotBlank()) phrases += hypothesis
            window.clear()
            hypothesis = ""
            decodedSize = 0
            previewAfter = 2 * SAMPLE_RATE
        }
        for (samples in audio) {
            currentCoroutineContext().ensureActive()
            if (window.needsSplit(samples.size)) {
                val prefix = window.takeCompletedPrefix()
                if (prefix == null) flush() else {
                    phrases += prefix
                    hypothesis = ""
                    decodedSize = 0
                    previewAfter = 2 * SAMPLE_RATE
                }
            }
            if (!window.append(samples)) continue
            if (window.paused || (preview != null && window.size >= previewAfter && window.speaking)) {
                // Refine the whole hypothesis, replacing the preview. Commit it
                // only at the context limit or when the user stops recording.
                val start = TimeSource.Monotonic.markNow()
                decode()
                val elapsed = start.elapsedNow().inWholeNanoseconds / 1e9
                previewAfter = window.size + (SAMPLE_RATE * maxOf(2.0, elapsed * 6)).toInt()
            }
        }
        flush()
        return phrases.joinToString(" ")
    }

}
