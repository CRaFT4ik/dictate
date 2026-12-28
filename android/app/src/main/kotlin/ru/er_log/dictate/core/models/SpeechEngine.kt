package ru.er_log.dictate.core.models

import com.k2fsa.sherpa.onnx.*
import java.io.File
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.sqrt

internal const val SAMPLE_RATE = 16_000

internal interface SpeechEngine : AutoCloseable {
    suspend fun recognize(audio: ReceiveChannel<FloatArray>, preview: ((String) -> Unit)?): String

    companion object {
        fun load(model: SpeechModel, dir: File): SpeechEngine = when (model) {
            SpeechModel.RU -> RussianEngine(dir)
            SpeechModel.EN -> EnglishEngine(dir)
        }
    }
}

private class EnglishEngine(dir: File) : SpeechEngine {
    private val recognizer = OnlineRecognizer(null, OnlineRecognizerConfig().apply {
        enableEndpoint = false
        modelConfig = OnlineModelConfig().apply {
            numThreads = 2
            tokens = dir.resolve("tokens.txt").path
            transducer = OnlineTransducerModelConfig().apply {
                encoder = dir.resolve("encoder.int8.onnx").path
                decoder = dir.resolve("decoder.int8.onnx").path
                joiner = dir.resolve("joiner.int8.onnx").path
            }
        }
    })

    override suspend fun recognize(audio: ReceiveChannel<FloatArray>, preview: ((String) -> Unit)?): String {
        val stream = recognizer.createStream()
        try {
            var silence = 0
            for (samples in audio) {
                // A slow decoder should not build a backlog of digital silence.
                // Keep up to a second for context and never discard non-zero samples.
                silence = if (samples.all { it == 0f }) silence + samples.size else 0
                if (silence > SAMPLE_RATE) continue
                stream.acceptWaveform(samples, SAMPLE_RATE)
                while (recognizer.isReady(stream)) {
                    currentCoroutineContext().ensureActive()
                    recognizer.decode(stream)
                    preview?.invoke(recognizer.getResult(stream).text.trim())
                }
            }
            // Flush right context so the last word survives an immediate release.
            val padding = SAMPLE_RATE * 4 / 5 - silence
            if (padding > 0) stream.acceptWaveform(FloatArray(padding), SAMPLE_RATE)
            stream.inputFinished()
            while (recognizer.isReady(stream)) recognizer.decode(stream)
            return recognizer.getResult(stream).text.trim()
        } finally {
            stream.release()
        }
    }

    override fun close() = recognizer.release()
}

// GigaAM is a phrase model. Decode completed phrases on pauses while capture continues.
private class RussianEngine(dir: File) : SpeechEngine {
    private val recognizer = OfflineRecognizer(null, OfflineRecognizerConfig().apply {
        modelConfig = OfflineModelConfig().apply {
            numThreads = 2
            modelType = "nemo_transducer"
            tokens = dir.resolve("tokens.txt").path
            transducer = OfflineTransducerModelConfig().apply {
                encoder = dir.resolve("encoder.int8.onnx").path
                decoder = dir.resolve("decoder.onnx").path
                joiner = dir.resolve("joiner.onnx").path
            }
        }
    })

    override suspend fun recognize(audio: ReceiveChannel<FloatArray>, preview: ((String) -> Unit)?): String {
        val phrases = mutableListOf<String>()
        val buffer = FloatArray(SAMPLE_RATE * 18)
        var used = 0
        var quiet = 0
        var voiced = 0
        var peak = 0.0
        var previewAfter = 2 * SAMPLE_RATE
        var lastHypothesis = ""
        var previewSize = 0

        fun decode(): String {
            if (used == previewSize) return lastHypothesis
            val stream = recognizer.createStream()
            try {
                stream.acceptWaveform(buffer.copyOf(used), SAMPLE_RATE)
                recognizer.decode(stream)
                return recognizer.getResult(stream).text.trim()
            } finally {
                stream.release()
            }
        }

        fun flush() {
            if (voiced >= SAMPLE_RATE / 12) {
                val text = decode()
                if (text.isNotBlank()) {
                    phrases.add(text)
                    preview?.invoke(phrases.joinToString(" "))
                }
            }
            used = 0
            quiet = 0
            voiced = 0
            peak = 0.0
            previewSize = 0
            previewAfter = 2 * SAMPLE_RATE
        }
        for (samples in audio) {
            currentCoroutineContext().ensureActive()
            if (used + samples.size > buffer.size) flush()
            if (used == 0 && samples.all { it == 0f }) continue
            samples.copyInto(buffer, used)
            used += samples.size
            val rms = sqrt(samples.sumOf { (it * it).toDouble() } / samples.size)
            // The adaptive threshold is for finding a pause in a long phrase only.
            // A loud transient must never raise the minimum level of the next phrase.
            if (rms > .004) voiced += samples.size
            peak = maxOf(peak * .997, rms)
            val longPhrase = used > SAMPLE_RATE * 8
            val pauseLevel = if (longPhrase) (peak * .2).coerceIn(.004, .018) else .004
            quiet = if (rms <= pauseLevel) quiet + samples.size else 0
            if (quiet >= SAMPLE_RATE / (if (longPhrase) 5 else 2)) {
                flush()
            } else if (preview != null && used >= previewAfter && voiced >= SAMPLE_RATE / 3 && quiet == 0) {
                // In the studio only, refine the unfinished phrase even during continuous
                // speech. Back off on slow CPUs. Only a final decode appends to phrases.
                val start = System.nanoTime()
                lastHypothesis = decode()
                previewSize = used
                val elapsed = (System.nanoTime() - start) / 1e9
                previewAfter = used + (SAMPLE_RATE * maxOf(2.0, elapsed * 6)).toInt()
                if (lastHypothesis.isNotBlank()) preview((phrases + lastHypothesis).joinToString(" "))
            }
        }
        flush()
        return phrases.joinToString(" ")
    }

    override fun close() = recognizer.release()
}
