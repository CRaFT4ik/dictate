package ru.er_log.dictate.core.models

import com.k2fsa.sherpa.onnx.*
import java.io.File
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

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
    // Measured offset of FastConformer token emission relative to the waveform.
    private val tokenLatency = .4f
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
        val window = SpeechWindow()
        val finished = mutableListOf<String>()
        var stream: OnlineStream? = null
        var hypothesis = ""

        suspend fun decode(block: FloatArray?, final: Boolean) {
            val current = stream ?: recognizer.createStream().also { stream = it }
            // After a pause the old stream is final. Replay the bounded context
            // once on resume, without publishing incomplete replay results.
            if (block != null) current.acceptWaveform(block, SAMPLE_RATE)
            if (final) {
                current.acceptWaveform(FloatArray(SAMPLE_RATE * 4 / 5), SAMPLE_RATE)
                current.inputFinished()
            }
            var changed = false
            while (recognizer.isReady(current)) {
                currentCoroutineContext().ensureActive()
                recognizer.decode(current)
                changed = true
            }
            if (final || (changed && preview != null)) {
                val result = recognizer.getResult(current)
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
        val window = SpeechWindow()
        var previewAfter = 2 * SAMPLE_RATE
        var hypothesis = ""
        var decodedSize = 0

        fun decode() {
            if (!window.hasSpeech || window.size == decodedSize) return
            val stream = recognizer.createStream()
            try {
                stream.acceptWaveform(window.audio(), SAMPLE_RATE)
                recognizer.decode(stream)
                val result = recognizer.getResult(stream)
                hypothesis = window.transcript(result.text, result.tokens, result.timestamps)
                decodedSize = window.size
                if (hypothesis.isNotBlank()) preview?.invoke((phrases + hypothesis).joinToString(" "))
            } finally {
                stream.release()
            }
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
                val start = System.nanoTime()
                decode()
                val elapsed = (System.nanoTime() - start) / 1e9
                previewAfter = window.size + (SAMPLE_RATE * maxOf(2.0, elapsed * 6)).toInt()
            }
        }
        flush()
        return phrases.joinToString(" ")
    }

    override fun close() = recognizer.release()
}
