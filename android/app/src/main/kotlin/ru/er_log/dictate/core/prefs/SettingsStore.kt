package ru.er_log.dictate.core.prefs

import android.content.Context
import androidx.datastore.preferences.core.intPreferencesKey
import kotlinx.coroutines.flow.distinctUntilChanged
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

    val overlay = dataStore.data.map { prefs ->
        val defaults = OverlayPreferences()
        OverlayPreferences(
            prefs[TAP] ?: defaults.tapToToggle,
            (prefs[SIZE] ?: defaults.sizeDp).coerceIn(OverlayPreferences.MIN_SIZE, OverlayPreferences.MAX_SIZE),
            (prefs[TRANSPARENCY] ?: defaults.transparency).coerceIn(0, OverlayPreferences.MAX_TRANSPARENCY),
            prefs[KEYBOARD_ONLY] ?: defaults.keyboardOnly,
        )
    }.distinctUntilChanged()

    suspend fun setOverlay(value: OverlayPreferences) {
        dataStore.edit {
            it[TAP] = value.tapToToggle
            it[KEYBOARD_ONLY] = value.keyboardOnly
            it[SIZE] = value.sizeDp
            it[TRANSPARENCY] = value.transparency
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
