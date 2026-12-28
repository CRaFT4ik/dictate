package ru.er_log.dictate.core.models

internal enum class SpeechModel(
    val id: String,
    val language: String,
    val archiveBytes: Long,
    val diskBytes: Long,
    val sha256: String,
    val notificationId: Int,
) {
    RU("vosk-model-small-ru-0.22", "Русский", 46236750, 91289240,
        "961d5ff98a17f4aa6de69864d0aa71fa5bac682301d2b5d17a3f24c5c99a46d4", 2101),
    EN("vosk-model-small-en-us-0.15", "English (US)", 41205931, 70898967,
        "30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498", 2102);

    val url get() = "https://alphacephei.com/vosk/models/$id.zip"
    val version get() = id.substringAfterLast('-')
    val workName get() = "download-$id"
}
