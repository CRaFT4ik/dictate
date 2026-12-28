package ru.er_log.dictate.core.models

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.vosk.Model
import java.io.File

internal data class Library(val installed: Set<SpeechModel>, val active: SpeechModel?)

/** The decoder must be closed before its files are removed or its language changes. */
internal class ModelStore(context: Context) {
    val root = context.noBackupFilesDir
    private val preferences = context.getSharedPreferences("speech", Context.MODE_PRIVATE)
    private val lock = Mutex()
    private var loaded: Model? = null
    private val state = MutableStateFlow(scan(preferences.getString("active", null)))
    val library = state.asStateFlow()

    private fun scan(selected: String?): Library {
        // Also recognize complete installations from the original bundled APK.
        val installed = SpeechModel.entries.filterTo(linkedSetOf()) { model ->
            isCompleteModel(File(root, model.id))
        }
        return Library(installed, installed.find { it.id == selected } ?: installed.firstOrNull())
    }

    private fun refresh(selected: SpeechModel?) {
        val updated = scan(selected?.id)
        if (state.value.active != updated.active) {
            loaded?.close()
            loaded = null
        }
        preferences.edit().putString("active", updated.active?.id).apply()
        state.value = updated
    }

    suspend fun activate(model: SpeechModel) = withContext(Dispatchers.IO) {
        lock.withLock { refresh(model) }
    }

    suspend fun install(model: SpeechModel, staged: File) = lock.withLock {
        val directory = File(root, model.id)
        if (!isCompleteModel(directory)) {
            if (directory.exists()) check(directory.deleteRecursively())
            check(staged.renameTo(directory))
        }
        refresh(state.value.active)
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

    suspend fun <T> recognize(block: suspend (Model) -> T): T? = lock.withLock {
        val active = state.value.active ?: return@withLock null
        val model = loaded ?: Model(File(root, active.id).absolutePath).also { loaded = it }
        block(model)
    }
}
