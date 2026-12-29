package ru.er_log.dictate.core.models

import android.content.Context
import android.os.SystemClock
import ru.er_log.dictate.core.diagnostics.Journal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

internal data class Library(val installed: Set<SpeechModel>, val active: SpeechModel?, val code: String?)

/** The decoder must be closed before its files are removed or its language changes. */
internal class ModelStore(context: Context) {
    // One observer for all screens. A background tap can request a fresh snapshot too.
    val downloads = modelJobs(context).stateIn(
        CoroutineScope(SupervisorJob() + Dispatchers.IO),
        SharingStarted.WhileSubscribed(stopTimeoutMillis = 5000, replayExpirationMillis = 0), null
    )
    val root = context.noBackupFilesDir
    private val preferences = context.getSharedPreferences("speech", Context.MODE_PRIVATE)
    private val speech = MutableStateFlow(speechPreferences(preferences.getString("languages", null),
        java.util.Locale.getDefault().language))
    val languages = speech.asStateFlow()
    private val detect = MutableStateFlow(preferences.getBoolean("detectSpeech", true))
    val automatic = detect.asStateFlow()

    fun setAutomatic(value: Boolean) {
        preferences.edit().putBoolean("detectSpeech", value).apply()
        detect.value = value
    }

    fun setLanguages(value: List<String>) {
        val codes = speechPreferences(value.joinToString(","), speech.value.first())
        preferences.edit().putString("languages", codes.joinToString(",")).apply()
        speech.value = codes
    }

    private val lock = Mutex()
    private var loaded: SpeechEngine? = null
    private var routes = emptyMap<String, String>()
    private val state = MutableStateFlow(scan(preferences.getString("active", null)))
    val library = state.asStateFlow()

    private fun scan(selected: String?): Library {
        val installed = SpeechModel.entries.filterTo(linkedSetOf()) { model ->
            model.isComplete(File(root, model.id))
        }
        val active = installed.find { it.id == selected } ?: installed.firstOrNull()
        val code = active?.let { model ->
            preferences.getString("code."+model.id, null)?.takeIf { it in model.codes }
                ?: model.preferredCode(speech.value)
        }
        return Library(installed, active, code)
    }

    private fun refresh(selected: SpeechModel?) {
        val updated = scan(selected?.id)
        if (state.value.active != updated.active || state.value.code != updated.code) {
            loaded?.close()
            loaded = null
        }
        preferences.edit().putString("active", updated.active?.id).apply()
        state.value = updated
    }

    suspend fun activate(model: SpeechModel, code: String) = withContext(Dispatchers.IO) {
        lock.withLock {
            require(code in model.codes)
            preferences.edit().putString("code."+model.id, code).apply()
            refresh(model)
        }
    }

    suspend fun install(model: SpeechModel, staged: File, code: String?) = lock.withLock {
        val directory = File(root, model.id)
        if (!model.isComplete(directory)) {
            if (directory.exists()) check(directory.deleteRecursively())
            check(staged.renameTo(directory))
        }
        if (code != null && code in model.codes) preferences.edit().putString("code."+model.id, code).apply()
        refresh(state.value.active ?: model)
        // These downloaded caches are incompatible with the new decoder.
        if (model.tinyPack == null) File(root, if (model == SpeechModel.RU) "vosk-model-small-ru-0.22" else "vosk-model-small-en-us-0.15").deleteRecursively()
    }

    suspend fun delete(model: SpeechModel) = withContext(Dispatchers.IO) {
        lock.withLock {
            val directory = File(root, model.id)
            val trash = File(root, model.id + ".removed")
            trash.deleteRecursively()
            if (directory.exists() && !directory.renameTo(trash)) return@withLock false
            refresh(state.value.active)
            trash.deleteRecursively()
        }
    }

    suspend fun <T> recognize(block: suspend (SpeechEngine) -> T): T? = lock.withLock {
        val active = state.value.active ?: return@withLock null
        val code = checkNotNull(state.value.code)
        val extra = active.additionalLanguages(code, speech.value, state.value.installed, detect.value)
            .mapValues { File(root, it.value.id).path }
        if (extra != routes) {
            loaded?.close()
            loaded = null
            routes = extra
        }
        val model = loaded ?: run {
            val start = SystemClock.elapsedRealtime()
            loadSpeechEngine(active, File(root, active.id), code).withLanguages(extra).also {
                loaded = it
                Journal.event("Decoder ready ${active.name} in ${SystemClock.elapsedRealtime() - start} ms")
            }
        }
        block(model)
    }
}
