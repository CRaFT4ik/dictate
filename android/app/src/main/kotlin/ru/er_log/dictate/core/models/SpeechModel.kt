package ru.er_log.dictate.core.models

internal enum class SpeechModel(
    val id: String,
    val language: String,
    val title: String,
    val archiveBytes: Long,
    val diskBytes: Long,
    val sha256: String,
    val notificationId: Int,
) {
    RU("sherpa-onnx-nemo-transducer-punct-giga-am-v3-russian-2025-12-16", "Русский", "GigaAM v3 · INT8",
        170197019, 231898272, "f9620a0099019c6afcee26525ef9ed3297fa50dd5691c1902af0c948fc1a470b", 2101),
    EN("sherpa-onnx-nemo-streaming-fast-conformer-transducer-en-480ms-int8", "English (US)", "FastConformer · INT8",
        105913204, 136883545, "da93061cbf7b708b6b65976f70b29f519be29df750d8cdcabf98c65645930f13", 2102);

    val url get() = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/$id.tar.bz2"
    val files get() = if (this == RU)
        setOf("encoder.int8.onnx", "decoder.onnx", "joiner.onnx", "tokens.txt", "LICENSE")
    else setOf("encoder.int8.onnx", "decoder.int8.onnx", "joiner.int8.onnx", "tokens.txt")
    val workName get() = "download-$id"
}
