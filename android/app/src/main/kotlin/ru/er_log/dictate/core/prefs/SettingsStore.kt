package ru.er_log.dictate.core.prefs

import android.content.Context
import androidx.datastore.preferences.core.intPreferencesKey
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import ru.er_log.dictate.core.diagnostics.Journal
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "settings"
)

/**
 * Persistent store for user-facing settings backed by DataStore Preferences.
 * File on disk: `settings.preferences_pb`.
 */
public class SettingsStore(private val context: Context) {

    private val dataStore: DataStore<Preferences> get() = context.settingsDataStore

    /** Emits whether dictated text should also be placed on the clipboard after paste. Default: false. */
    public val clipboardOnPaste: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_CLIPBOARD_ON_PASTE] ?: false
    }

    /** Emits whether the device should vibrate when a recording starts or stops. Default: true. */
    public val vibrateOnRecord: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_VIBRATE_ON_RECORD] ?: true
    }

    /** Persists the clipboard-on-paste preference. */
    public suspend fun setClipboardOnPaste(value: Boolean) {
        dataStore.edit { prefs -> prefs[KEY_CLIPBOARD_ON_PASTE] = value }
    }

    /** Persists the vibrate-on-record preference. */
    public suspend fun setVibrateOnRecord(value: Boolean) {
        dataStore.edit { prefs -> prefs[KEY_VIBRATE_ON_RECORD] = value }
    }

    private val savedOverlay = dataStore.data.map { prefs ->
        val defaults = OverlayPreferences()
        OverlayPreferences(
            prefs[TAP] ?: defaults.tapToToggle,
            (prefs[SIZE] ?: defaults.sizeDp).coerceIn(OverlayPreferences.MIN_SIZE, OverlayPreferences.MAX_SIZE),
            (prefs[TRANSPARENCY] ?: defaults.transparency).coerceIn(0, OverlayPreferences.MAX_TRANSPARENCY),
            prefs[KEYBOARD_ONLY] ?: defaults.keyboardOnly,
        )
    }

    // Settings and the overlay service must see the same choice immediately.
    // The writer belongs to the application singleton so navigating away or
    // changing the app language cannot cancel the final DataStore edit.
    private val current = MutableStateFlow<OverlayPreferences?>(null)
    val overlayState = current.asStateFlow()
    val overlay = overlayState.filterNotNull()

    fun setOverlay(value: OverlayPreferences) { current.value = value }

    init {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            var saved = try { savedOverlay.first() } catch (e: IOException) {
                Journal.event("Overlay preferences read failed", e)
                OverlayPreferences()
            }
            current.compareAndSet(null, saved)
            // StateFlow conflates slider updates while a write is in flight.
            overlay.collect { value ->
                if (value == saved) return@collect
                try {
                    dataStore.edit {
                        it[TAP] = value.tapToToggle
                        it[KEYBOARD_ONLY] = value.keyboardOnly
                        it[SIZE] = value.sizeDp
                        it[TRANSPARENCY] = value.transparency
                    }
                    saved = value
                } catch (e: IOException) {
                    Journal.event("Overlay preferences write failed", e)
                    current.compareAndSet(value, saved)
                }
            }
        }
    }

    private companion object {
        val KEYBOARD_ONLY = booleanPreferencesKey("overlay_keyboard_only")
        val TAP = booleanPreferencesKey("overlay_tap_to_toggle")
        val SIZE = intPreferencesKey("overlay_size_dp")
        val TRANSPARENCY = intPreferencesKey("overlay_transparency")
        val KEY_CLIPBOARD_ON_PASTE = booleanPreferencesKey("clipboard_on_paste")
        val KEY_VIBRATE_ON_RECORD = booleanPreferencesKey("vibrate_on_record")
    }
}
