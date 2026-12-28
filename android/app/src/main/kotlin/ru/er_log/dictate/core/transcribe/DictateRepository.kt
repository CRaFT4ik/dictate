package ru.er_log.dictate.core.transcribe

import kotlinx.coroutines.channels.ReceiveChannel

internal interface DictateRepository {
    suspend fun transcribe(audio: ReceiveChannel<FloatArray>, preview: ((String) -> Unit)?): TranscribeResult
}
