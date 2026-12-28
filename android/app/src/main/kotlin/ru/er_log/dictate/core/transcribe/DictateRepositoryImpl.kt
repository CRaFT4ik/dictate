package ru.er_log.dictate.core.transcribe

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.ReceiveChannel
import ru.er_log.dictate.core.diagnostics.Journal
import ru.er_log.dictate.core.models.ModelStore

internal class DictateRepositoryImpl(private val models: ModelStore) : DictateRepository {
    override suspend fun transcribe(audio: ReceiveChannel<FloatArray>, preview: ((String) -> Unit)?): TranscribeResult {
        return try {
            val text = models.recognize { it.recognize(audio, preview) } ?: return TranscribeResult.NoModel
            if (text.isBlank()) TranscribeResult.NoSpeech
            else TranscribeResult.Success(text, text.split(Regex("\\s+")).size)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Journal.event("Offline recognition failed", error)
            TranscribeResult.RecognitionError
        } catch (error: LinkageError) {
            Journal.event("Native decoder unavailable", error)
            TranscribeResult.RecognitionError
        }
    }
}
