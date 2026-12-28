package ru.er_log.dictate.core.audio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.util.concurrent.FutureTask
import kotlin.concurrent.thread
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import ru.er_log.dictate.core.models.SAMPLE_RATE

/** Never run inference on the microphone thread. Each PCM block is owned by the receiver. */
internal class AudioCapture(private val context: Context) {
    private val amplitude = MutableStateFlow(0f)
    val level = amplitude.asStateFlow()
    @Volatile private var recording = false
    private var capture: FutureTask<Int>? = null

    fun start(onSamples: (FloatArray) -> Boolean, onFinished: () -> Unit) {
        check(capture == null)
        check(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
        recording = true
        val task = FutureTask {
            try {
                record(onSamples)
            } finally {
                amplitude.value = 0f
                if (recording) onFinished()
            }
        }
        capture = task
        thread(name = "Dictate microphone", isDaemon = true) { task.run() }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun record(send: (FloatArray) -> Boolean): Int {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO)
        val channel = AudioFormat.CHANNEL_IN_MONO
        val format = AudioFormat.ENCODING_PCM_16BIT
        val min = AudioRecord.getMinBufferSize(SAMPLE_RATE, channel, format)
        check(min > 0)
        val audio = AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE, channel, format, maxOf(min, 8192))
        try {
            check(audio.state == AudioRecord.STATE_INITIALIZED)
            audio.startRecording()
            check(audio.recordingState == AudioRecord.RECORDSTATE_RECORDING)
            val pcm = ShortArray(512)
            var total = 0
            while (recording && total < SAMPLE_RATE * 300) {
                val n = audio.read(pcm, 0, pcm.size)
                check(n > 0) { "AudioRecord read failed ($n)" }
                var power = 0.0
                val samples = FloatArray(n) {
                    val value = pcm[it].toFloat()
                    power += value * value
                    value / 32768f
                }
                if (!send(samples)) break
                total += n
                amplitude.value = (sqrt(power / n) / 4200).toFloat().coerceIn(0f, 1f)
            }
            return total
        } finally {
            audio.release()
        }
    }

    suspend fun stop(): Double {
        recording = false
        val task = checkNotNull(capture)
        return try {
            withContext(Dispatchers.IO) { task.get() } / SAMPLE_RATE.toDouble()
        } finally {
            capture = null
        }
    }
}
