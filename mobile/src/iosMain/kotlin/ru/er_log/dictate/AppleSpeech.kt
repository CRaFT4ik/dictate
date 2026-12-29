@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package ru.er_log.dictate

import dictate.sherpa.*
import kotlinx.cinterop.*
import platform.Foundation.NSData
import platform.posix.memcpy
import ru.er_log.dictate.core.models.*

fun feed(client: MobileClient, bytes: NSData) {
    if (bytes.length == 0uL || bytes.length > 4uL * SAMPLE_RATE.toULong() || bytes.length % 4uL != 0uL) return
    val samples = FloatArray(bytes.length.toInt() / 4)
    samples.usePinned { memcpy(it.addressOf(0), bytes.bytes, bytes.length) }
    client.audio(samples)
}

internal fun loadAppleEngine(model: SpeechModel, path: String, code: String): SpeechEngine = when (model) {
    SpeechModel.EN -> English(path)
    SpeechModel.RU -> Russian(path)
    else -> TinyEngine(path, code)
}

private class TinyEngine(path: String, language: String) : TinySpeech() {
    private var handle: COpaquePointer? = checkNotNull(
        dictate_open("$path/model.tzf", "$path/silero_vad.onnx", language)
    ) { "TinyASR load failed" }

    private val lid = "$path/tinylid.bin"

    override fun addLanguage(path: String, code: String) {
        check(dictate_add_language(handle, lid, "$path/model.tzf", code) == 1) { "TinyLID load failed" }
    }

    override fun decode(samples: FloatArray) = samples.usePinned {
        checkNotNull(dictate_decode(handle, it.addressOf(0), samples.size.toULong())) {
            "TinyASR inference failed"
        }.toKString()
    }

    override fun close() {
        dictate_close(handle)
        handle = null
    }
}

private class English(dir: String) : StreamingSpeech() {
    private val recognizer = checkNotNull(createEnglish("$dir/encoder.int8.onnx", "$dir/decoder.int8.onnx",
        "$dir/joiner.int8.onnx", "$dir/tokens.txt"))

    override fun createStream() = object : AudioStream {
        val stream = checkNotNull(SherpaOnnxCreateOnlineStream(recognizer))
        override fun acceptWaveform(samples: FloatArray, rate: Int) {
            samples.usePinned { SherpaOnnxOnlineStreamAcceptWaveform(stream, rate, it.addressOf(0), samples.size) }
        }
        override fun ready() = SherpaOnnxIsOnlineStreamReady(recognizer, stream) != 0
        override fun decode() = SherpaOnnxDecodeOnlineStream(recognizer, stream)
        override fun inputFinished() = SherpaOnnxOnlineStreamInputFinished(stream)
        override fun release() = SherpaOnnxDestroyOnlineStream(stream)
        override fun result(): Hypothesis {
            val result = checkNotNull(SherpaOnnxGetOnlineStreamResult(recognizer, stream))
            try {
                with(result.pointed) {
                    return Hypothesis(text?.toKString().orEmpty(), Array(count) { tokens_arr?.get(it)?.toKString().orEmpty() },
                        timestamps?.let { times -> FloatArray(count) { times[it] } } ?: floatArrayOf())
                }
            } finally {
                SherpaOnnxDestroyOnlineRecognizerResult(result)
            }
        }
    }
    override fun close() = SherpaOnnxDestroyOnlineRecognizer(recognizer)
}

private class Russian(dir: String) : PhraseSpeech() {
    private val recognizer = checkNotNull(createRussian("$dir/encoder.int8.onnx", "$dir/decoder.onnx",
        "$dir/joiner.onnx", "$dir/tokens.txt"))
    override fun infer(samples: FloatArray): Hypothesis {
        val stream = checkNotNull(SherpaOnnxCreateOfflineStream(recognizer))
        try {
            samples.usePinned { SherpaOnnxAcceptWaveformOffline(stream, SAMPLE_RATE, it.addressOf(0), samples.size) }
            SherpaOnnxDecodeOfflineStream(recognizer, stream)
            val result = checkNotNull(SherpaOnnxGetOfflineStreamResult(stream))
            try {
                with(result.pointed) {
                    return Hypothesis(text?.toKString().orEmpty(), Array(count) { tokens_arr?.get(it)?.toKString().orEmpty() },
                        timestamps?.let { times -> FloatArray(count) { times[it] } } ?: floatArrayOf())
                }
            } finally {
                SherpaOnnxDestroyOfflineRecognizerResult(result)
            }
        } finally {
            SherpaOnnxDestroyOfflineStream(stream)
        }
    }
    override fun close() = SherpaOnnxDestroyOfflineRecognizer(recognizer)
}
