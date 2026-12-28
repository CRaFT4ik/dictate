package ru.er_log.dictate.core.prefs

data class OverlayPreferences(
    val tapToToggle: Boolean = true,
    val sizeDp: Int = 60,
    val transparency: Int = 0,
    val keyboardOnly: Boolean = true,
) {
    val opacity get() = 1f - transparency / 100f

    companion object {
        const val MIN_SIZE = 48
        const val MAX_SIZE = 96
        const val MAX_TRANSPARENCY = 75
    }
}
