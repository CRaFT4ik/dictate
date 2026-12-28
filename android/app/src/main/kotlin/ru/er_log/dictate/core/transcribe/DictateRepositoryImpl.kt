package ru.er_log.dictate.core.transcribe

import ru.er_log.dictate.core.diagnostics.Journal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import ru.er_log.dictate.core.models.ModelStore

internal class DictateRepositoryImpl(private val models: ModelStore) : DictateRepository {
    override suspend fun transcribe(wav: ByteArray): TranscribeResult = withContext(Dispatchers.IO) {
        try {
            models.recognize { decode(wav, it) } ?: TranscribeResult.NoModel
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

    // WavRecorder produces a fixed 44-byte header and mono PCM16 at 16 kHz.
    private suspend fun decode(wav: ByteArray, model: Model): TranscribeResult {
        val payload = wav.size - 44
        if (payload <= 0) return TranscribeResult.NoSpeech
        val phrases = mutableListOf<String>()
        fun collect(json: String) {
            val phrase = JSONObject(json).optString("text").trim()
            if (phrase.isNotEmpty()) phrases.add(phrase)
        }
        Recognizer(model, 16000f).use { decoder ->
            val chunk = ByteArray(8192)
            var offset = 44
            while (offset < wav.size) {
                currentCoroutineContext().ensureActive()
                val count = minOf(chunk.size, wav.size - offset)
                wav.copyInto(chunk, 0, offset, offset + count)
                if (decoder.acceptWaveForm(chunk, count)) collect(decoder.result)
                offset += count
            }
            collect(decoder.finalResult)
        }
        if (phrases.isEmpty()) return TranscribeResult.NoSpeech
        val text = phrases.joinToString(" ")
        return TranscribeResult.Success(text, text.split(' ').size, payload / 32000.0)
    }
}
