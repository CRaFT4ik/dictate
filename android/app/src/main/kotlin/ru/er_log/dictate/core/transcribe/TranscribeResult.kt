package ru.er_log.dictate.core.transcribe

public sealed class TranscribeResult {
    public data class Success(val text: String, val words: Int, val durationSec: Double) : TranscribeResult()
    public data object NoModel : TranscribeResult()
    public data object NoSpeech : TranscribeResult()
    public data object RecognitionError : TranscribeResult()
}
