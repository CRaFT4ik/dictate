package ru.er_log.dictate.core.i18n

enum class InterfaceLanguage(val tag: String, private val nativeName: String? = null) {
    System(""), English("en", "English"), Russian("ru", "Русский"), Tatar("tt", "Татарча");

    fun label(system: String) = nativeName ?: system

    companion object {
        fun from(tag: String?) = entries.firstOrNull { it.tag == tag } ?: System
    }
}
