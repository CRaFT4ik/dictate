package ru.er_log.dictate.feature.settings.domain

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import ru.er_log.dictate.core.prefs.OverlayPreferences

/**
 * Domain-layer contract for reading and persisting user-facing settings.
 *
 * Overlay settings are null only while the initial DataStore snapshot loads.
 */
public interface SettingsRepository {
    val overlay: StateFlow<OverlayPreferences?>
    fun setOverlay(value: OverlayPreferences)
    public val clipboardOnPaste: Flow<Boolean>
    public val vibrateOnRecord: Flow<Boolean>
    public suspend fun setClipboardOnPaste(value: Boolean)
    public suspend fun setVibrateOnRecord(value: Boolean)
}
