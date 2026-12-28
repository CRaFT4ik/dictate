package ru.er_log.dictate.core.accessibility

internal interface PasteController {
    suspend fun paste(text: String, target: InputTarget): PasteResult
}
