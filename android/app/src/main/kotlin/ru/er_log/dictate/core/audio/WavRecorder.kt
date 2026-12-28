package ru.er_log.dictate.core.audio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread
import java.util.concurrent.FutureTask
import kotlin.math.sqrt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Records audio via [AudioRecord] at 16 kHz mono PCM s16le and produces a
 * complete WAV [ByteArray] (44-byte standard header + samples) on [stop].
 *
 * One instance can be reused: after [stop] returns, the recorder is back in
 * the initial state and [start] can be called again.
 */
public class WavRecorder(private val context: Context) {

    private companion object {
        const val SAMPLE_RATE = 16_000
        const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
        const val READ_BUFFER_SIZE = 4096
    }

    private val amplitude = MutableStateFlow(0f)
    val level = amplitude.asStateFlow()
    @Volatile private var recording = false
    private var capture: FutureTask<ByteArray>? = null

    /** Main-thread start/stop. The task propagates microphone errors to stop(). */
    @Synchronized
    public fun start(onFinished: () -> Unit = {}) {
        check(capture == null)
        check(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
            == PackageManager.PERMISSION_GRANTED)
        recording = true
        val task = FutureTask {
            try {
                record()
            } finally {
                amplitude.value = 0f
                if (recording) onFinished()
            }
        }
        capture = task
        thread(name = "WavRecorder", isDaemon = true) { task.run() }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun record(): ByteArray {
        val min = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT)
        check(min > 0)
        val audio = AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE, CHANNEL_CONFIG,
            AUDIO_FORMAT, maxOf(min, READ_BUFFER_SIZE))
        try {
            check(audio.state == AudioRecord.STATE_INITIALIZED)
            audio.startRecording()
            check(audio.recordingState == AudioRecord.RECORDSTATE_RECORDING)
            val pcm = ByteArrayOutputStream()
            val chunk = ByteArray(1024)
            // Bound memory if a touch-up event is lost. Finish and transcribe at five minutes.
            while (recording && pcm.size() < SAMPLE_RATE * 2 * 300) {
                val n = audio.read(chunk, 0, chunk.size)
                check(n > 0) { "AudioRecord read failed ($n)" }
                pcm.write(chunk, 0, n)
                var power = 0.0
                for (i in 0 until n - 1 step 2) {
                    val sample = (chunk[i].toInt() and 255) or (chunk[i + 1].toInt() shl 8)
                    power += sample.toDouble() * sample
                }
                amplitude.value = (sqrt(power * 2 / n) / 4200).toFloat().coerceIn(0f, 1f)
            }
            return buildWav(pcm.toByteArray())
        } finally {
            audio.release()
        }
    }

    public suspend fun stop(): ByteArray {
        recording = false
        val task = checkNotNull(capture)
        return try {
            withContext(Dispatchers.IO) { task.get() }
        } finally {
            capture = null
        }
    }

    // WAV spec: RIFF/WAVE container, fmt chunk (PCM = AudioFormat 1), data chunk.
    // All multi-byte values are little-endian.
    private fun buildWav(pcm: ByteArray): ByteArray {
        val dataSize = pcm.size
        val totalSize = 36 + dataSize   // everything after the "RIFF" + size field itself

        val buf = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)

        // RIFF chunk descriptor
        buf.put("RIFF".toByteArray(Charsets.US_ASCII))
        buf.putInt(totalSize)
        buf.put("WAVE".toByteArray(Charsets.US_ASCII))

        // fmt sub-chunk
        buf.put("fmt ".toByteArray(Charsets.US_ASCII))
        buf.putInt(16)              // PCM sub-chunk size
        buf.putShort(1)             // AudioFormat: PCM
        buf.putShort(1)             // NumChannels: mono
        buf.putInt(SAMPLE_RATE)     // SampleRate: 16000
        buf.putInt(SAMPLE_RATE * 2) // ByteRate: sampleRate * numChannels * bitsPerSample/8
        buf.putShort(2)             // BlockAlign: numChannels * bitsPerSample/8
        buf.putShort(16)            // BitsPerSample: 16

        // data sub-chunk
        buf.put("data".toByteArray(Charsets.US_ASCII))
        buf.putInt(dataSize)
        buf.put(pcm)

        return buf.array()
    }
}
