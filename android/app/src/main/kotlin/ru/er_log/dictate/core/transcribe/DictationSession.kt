package ru.er_log.dictate.core.transcribe

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import ru.er_log.dictate.core.diagnostics.Journal
import android.widget.Toast
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import ru.er_log.dictate.R
import ru.er_log.dictate.core.accessibility.InputTarget
import ru.er_log.dictate.core.accessibility.PasteAccessibilityService
import ru.er_log.dictate.core.accessibility.PasteController
import ru.er_log.dictate.core.accessibility.PasteResult
import ru.er_log.dictate.core.audio.WavRecorder
import ru.er_log.dictate.core.models.ModelStore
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
    private val recorder: WavRecorder,
    private val models: ModelStore,
    private val repository: DictateRepository,
    private val paste: PasteController,
    private val settings: SettingsStore,
    private val stats: RecognitionLogger,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val state = MutableStateFlow<Capture?>(null)
    private val recent = MutableStateFlow<List<Phrase>>(emptyList())
    val history = recent.asStateFlow()
    val capture = state.asStateFlow()
    val level = recorder.level
    private val vibrate = settings.vibrateOnRecord.catch { emit(false) }
        .stateIn(scope, SharingStarted.Eagerly, true)

    fun clearHistory() { recent.value = emptyList() }

    fun start(source: Source) {
        if (state.value != null) return
        if (models.library.value.active == null) return notify(R.string.model_required)
        val target = if (source == Source.Overlay) PasteAccessibilityService.target.value ?: return else null
        val current = Capture(source, SystemClock.elapsedRealtime(), target = target)
        try {
            recorder.start {
                scope.launch { if (state.value === current) finish(source) }
            }
        } catch (e: RuntimeException) {
            Journal.event("Microphone unavailable", e)
            return notify(R.string.mic_failed)
        }
        Journal.event("Recording started $source")
        state.value = current
        if (vibrate.value) {
            @Suppress("DEPRECATION")
            context.getSystemService(Vibrator::class.java)?.vibrate(
                VibrationEffect.createOneShot(35, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    fun finish(source: Source, discard: Boolean = false) {
        val current = state.value ?: return
        if (current.source != source || current.processing) return
        Journal.event(if (discard) "Recording cancelled" else "Recording finished")
        state.value = current.copy(processing = true)
        scope.launch {
            try {
                val wav = try {
                    recorder.stop()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Journal.event("Recording failed", e)
                    return@launch notify(R.string.mic_failed)
                }
                if (discard) return@launch
                when (val result = repository.transcribe(wav)) {
                    is TranscribeResult.Success -> {
                        Journal.event("Recognition succeeded")
                        recent.value = (listOf(Phrase(result.text, System.currentTimeMillis())) + recent.value).take(30)
                        current.target?.let { deliver(result.text, it) }
                        try {
                            stats.log(result.words, result.durationSec)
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
