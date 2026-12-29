package ru.er_log.dictate.core.models

import com.k2fsa.sherpa.onnx.*
import java.io.File

internal fun loadSpeechEngine(model: SpeechModel, dir: File, code: String): SpeechEngine = when (model) {
    SpeechModel.RU -> RussianEngine(dir)
    SpeechModel.EN -> EnglishEngine(dir)
    else -> TinyEngine(dir, code)
}

internal object TinyNative {
    init { System.loadLibrary("dictate_asr") }
    external fun open(model: String, vad: String, language: String): Long
    external fun addLanguage(handle: Long, lid: String, model: String, language: String): Boolean
    external fun decode(handle: Long, pcm: FloatArray): ByteArray?
    external fun close(handle: Long)
}

private class TinyEngine(dir: File, code: String) : TinySpeech() {
    private var handle = TinyNative.open(dir.resolve("model.tzf").path,
        dir.resolve("silero_vad.onnx").path, code).also { check(it != 0L) { "TinyASR load failed" } }

    private val lid = dir.resolve("tinylid.bin").path

    override fun addLanguage(path: String, code: String) {
        check(TinyNative.addLanguage(handle, lid, File(path, "model.tzf").path, code)) { "TinyLID load failed" }
    }

    override fun decode(samples: FloatArray) =
        checkNotNull(TinyNative.decode(handle, samples)) { "TinyASR inference failed" }.decodeToString()

    override fun close() {
        TinyNative.close(handle)
        handle = 0
    }
}

private class EnglishEngine(dir: File) : StreamingSpeech() {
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

    override fun createStream() = object : AudioStream {
        private val stream = recognizer.createStream()
        override fun acceptWaveform(samples: FloatArray, rate: Int) = stream.acceptWaveform(samples, rate)
        override fun inputFinished() = stream.inputFinished()
        override fun ready() = recognizer.isReady(stream)
        override fun decode() = recognizer.decode(stream)
        override fun result() = recognizer.getResult(stream).run { Hypothesis(text, tokens, timestamps) }
        override fun release() = stream.release()
    }

    override fun close() = recognizer.release()
}

// GigaAM is a phrase model. Decode completed phrases on pauses while capture continues.
private class RussianEngine(dir: File) : PhraseSpeech() {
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

    override fun infer(samples: FloatArray): Hypothesis {
        val stream = recognizer.createStream()
        try {
            stream.acceptWaveform(samples, SAMPLE_RATE)
            recognizer.decode(stream)
            return recognizer.getResult(stream).run { Hypothesis(text, tokens, timestamps) }
        } finally {
            stream.release()
        }
    }

    override fun close() = recognizer.release()
}
