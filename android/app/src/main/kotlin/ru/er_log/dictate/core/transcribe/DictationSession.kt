package ru.er_log.dictate.core.transcribe

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.Build
import android.os.VibratorManager
import android.media.AudioAttributes
import kotlinx.coroutines.channels.Channel
import ru.er_log.dictate.core.diagnostics.Journal
import android.widget.Toast
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import ru.er_log.dictate.R
import ru.er_log.dictate.core.accessibility.InputTarget
import ru.er_log.dictate.core.accessibility.PasteAccessibilityService
import ru.er_log.dictate.core.accessibility.PasteController
import ru.er_log.dictate.core.accessibility.PasteResult
import ru.er_log.dictate.core.audio.AudioCapture
import ru.er_log.dictate.core.updates.UpdateInstaller
import ru.er_log.dictate.core.models.ModelStore
import ru.er_log.dictate.core.models.progressLabel
import ru.er_log.dictate.core.prefs.SettingsStore
import ru.er_log.dictate.feature.stats.data.RecognitionLogger

internal enum class Source { Studio, Overlay }
internal data class Capture(
    val source: Source,
    val started: Long,
    val processing: Boolean = false,
    val target: InputTarget? = null,
)
internal data class Phrase(val text: String, val timestamp: Long)

/** The activity and overlay share one microphone. Only its owner may finish a recording. */
internal class DictationSession(
    private val context: Context,
    private val recorder: AudioCapture,
    private val models: ModelStore,
    private val repository: DictateRepository,
    private val paste: PasteController,
    private val settings: SettingsStore,
    private val stats: RecognitionLogger,
    private val installer: UpdateInstaller,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val state = MutableStateFlow<Capture?>(null)
    private val recent = MutableStateFlow<List<Phrase>>(emptyList())
    val history = recent.asStateFlow()
    val capture = state.asStateFlow()
    val level = recorder.level
    private val partial = MutableStateFlow("")
    val preview = partial.asStateFlow()
    private lateinit var samples: Channel<FloatArray>
    private var decoder: Deferred<TranscribeResult>? = null
    private val vibrate = settings.vibrateOnRecord.catch { emit(false) }
        .stateIn(scope, SharingStarted.Eagerly, true)

    init {
        // Load the selected native model before the first microphone packet. The store
        // serializes warmup, recognition and model removal, including rapid switches.
        scope.launch(Dispatchers.IO) {
            models.library.map { it.active }.distinctUntilChanged().collect { active ->
                if (active == null) return@collect
                try {
                    models.recognize { Unit }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Journal.event("Model warmup failed", e)
                } catch (e: LinkageError) {
                    Journal.event("Native decoder unavailable", e)
                }
            }
        }
    }

    fun clearHistory() { recent.value = emptyList() }

    fun start(source: Source, beforeCapture: () -> Unit = {}) {
        if (state.value != null) return
        if (installer.busy) return notify(R.string.model_installing)
        if (models.library.value.active == null) {
            scope.launch {
                val jobs = models.downloads.filterNotNull().first()
                val download = jobs.entries.firstOrNull { !it.value.state.isFinished }
                if (download != null) {
                    val (model, job) = download
                    Toast.makeText(context, model.language + " · " + model.progressLabel(context, job),
                        Toast.LENGTH_SHORT).show()
                } else notify(if (models.library.value.active == null) R.string.model_required else R.string.ready)
            }
            return
        }
        val target = if (source == Source.Overlay) PasteAccessibilityService.target ?: return else null
        beforeCapture()
        val current = Capture(source, SystemClock.elapsedRealtime(), target = target)
        if (vibrate.value) pulse()
        // The five-minute capture limit also bounds queued audio on slow phones.
        val queue = Channel<FloatArray>(Channel.UNLIMITED)
        samples = queue
        try {
            recorder.start({ queue.trySend(it).isSuccess }) {
                scope.launch { if (state.value === current) finish(source) }
            }
        } catch (e: RuntimeException) {
            queue.cancel()
            Journal.event("Microphone unavailable", e)
            return notify(R.string.mic_failed)
        }
        Journal.event("Recording started $source")
        state.value = current
        decoder = scope.async(Dispatchers.Default) {
            try {
                val preview: ((String) -> Unit)? = if (source == Source.Studio) {
                    { text ->
                        if (text.isNotBlank() && partial.value.isEmpty()) Journal.event("First partial $source")
                        partial.value = text
                    }
                } else null
                repository.transcribe(queue, preview)
            } finally {
                queue.cancel()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun pulse() {
        try {
            val motor = if (Build.VERSION.SDK_INT >= 31)
                context.getSystemService(VibratorManager::class.java)?.defaultVibrator
            else context.getSystemService(Vibrator::class.java)
            if (motor?.hasVibrator() != true) return
            val effect = VibrationEffect.createOneShot(55, 190)
            val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            motor.vibrate(effect, attributes)
        } catch (e: RuntimeException) {
            Journal.event("Start vibration unavailable", e)
        }
    }

    fun finish(source: Source, discard: Boolean = false) {
        val current = state.value ?: return
        if (current.source != source || current.processing) return
        val stopTime = SystemClock.elapsedRealtime()
        Journal.event(if (discard) "Recording cancelled" else "Recording finished")
        state.value = current.copy(processing = true)
        scope.launch {
            try {
                if (discard) decoder?.cancel()
                val duration = try {
                    recorder.stop()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Journal.event("Recording failed", e)
                    return@launch notify(R.string.mic_failed)
                }
                if (discard) return@launch
                samples.close()
                when (val result = checkNotNull(decoder).await()) {
                    is TranscribeResult.Success -> {
                        Journal.event("Recognition succeeded ${current.source} in ${SystemClock.elapsedRealtime() - stopTime} ms after stop")
                        recent.value = (listOf(Phrase(result.text, System.currentTimeMillis())) + recent.value).take(30)
                        current.target?.let { deliver(result.text, it) }
                        try {
                            stats.log(result.words, duration)
                        } catch (e: Exception) {
                            if (e is CancellationException) throw e
                            Journal.event("Statistics update failed", e)
                        }
                    }
                    TranscribeResult.NoSpeech -> notify(R.string.toast_no_speech)
                    TranscribeResult.NoModel -> notify(R.string.model_required)
                    TranscribeResult.RecognitionError -> notify(R.string.toast_recognition_error)
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Journal.event("Dictation failed", e)
                notify(R.string.session_failed)
            } finally {
                samples.cancel()
                decoder?.cancelAndJoin()
                decoder = null
                partial.value = ""
                state.value = null
            }
        }
    }

    private suspend fun deliver(text: String, target: InputTarget) {
        val result = withContext(Dispatchers.IO) { paste.paste(text + " ", target) }
        if (result != PasteResult.Success || settings.clipboardOnPaste.first()) {
            context.getSystemService(ClipboardManager::class.java)
                ?.setPrimaryClip(ClipData.newPlainText("Dictate", text))
        }
        if (result != PasteResult.Success) notify(R.string.toast_no_focus)
    }

    private fun notify(message: Int) = Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
}
