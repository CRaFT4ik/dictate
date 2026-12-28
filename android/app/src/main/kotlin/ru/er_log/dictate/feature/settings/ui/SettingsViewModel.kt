package ru.er_log.dictate.feature.settings.ui

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import ru.er_log.dictate.core.prefs.OverlayPreferences
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import ru.er_log.dictate.feature.settings.domain.SettingsRepository

public class SettingsViewModel(
    private val repository: SettingsRepository,
) : ViewModel() {

    private val current = MutableStateFlow<OverlayPreferences?>(null)
    val overlay = current.asStateFlow()
    private val changes = Channel<OverlayPreferences>(Channel.CONFLATED)

    init {
        viewModelScope.launch {
            current.value = repository.overlay.first()
            // Keep at most one pending write while the finger moves.
            for (value in changes) repository.setOverlay(value)
        }
    }

    fun setOverlay(value: OverlayPreferences) {
        if (current.value == value) return
        current.value = value
        changes.trySend(value)
    }

    public val clipboardOnPaste: StateFlow<Boolean> = repository.clipboardOnPaste
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    public val vibrateOnRecord: StateFlow<Boolean> = repository.vibrateOnRecord
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    public fun setClipboardOnPaste(value: Boolean) {
        viewModelScope.launch { repository.setClipboardOnPaste(value) }
    }

    public fun setVibrateOnRecord(value: Boolean) {
        viewModelScope.launch { repository.setVibrateOnRecord(value) }
    }
}
