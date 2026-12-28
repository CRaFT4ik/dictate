package ru.er_log.dictate.feature.settings.domain

import kotlinx.coroutines.flow.Flow
import ru.er_log.dictate.core.prefs.OverlayPreferences

/**
 * Domain-layer contract for reading and persisting user-facing settings.
 *
 * All flows are cold and emit the current value immediately upon collection,
 * then emit on every subsequent change.
 */
public interface SettingsRepository {
    val overlay: Flow<OverlayPreferences>
    suspend fun setOverlay(value: OverlayPreferences)
    public val clipboardOnPaste: Flow<Boolean>
    public val vibrateOnRecord: Flow<Boolean>
    public suspend fun setClipboardOnPaste(value: Boolean)
    public suspend fun setVibrateOnRecord(value: Boolean)
}
