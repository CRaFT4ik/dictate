package ru.er_log.dictate.core.models

enum class SpeechModel(
    val id: String,
    val language: String,
    val title: String,
    val archiveBytes: Long,
    val diskBytes: Long,
    val sha256: String,
    val notificationId: Int,
    val codes: List<String>,
    val tinyPack: String? = null,
) {
    RU("sherpa-onnx-nemo-transducer-punct-giga-am-v3-russian-2025-12-16", "Русский", "GigaAM v3 · INT8",
        170197019, 231898272, "f9620a0099019c6afcee26525ef9ed3297fa50dd5691c1902af0c948fc1a470b", 2101, listOf("ru")),
    EN("sherpa-onnx-nemo-streaming-fast-conformer-transducer-en-480ms-int8", "English (US)", "FastConformer · INT8",
        105913204, 136883545, "da93061cbf7b708b6b65976f70b29f519be29df750d8cdcabf98c65645930f13", 2102, listOf("en")),
    // Generated packs
    TINY_EN_RU_UK("en-ru-uk", 33400935, 38257705, "5215d4e6c90b9c119f1267862d83833ba5b6ea9c28c5df4ebefe4265e26f2f53", 2200, listOf("en", "ru", "uk")),
    TINY_TT_BA("tt-ba", 37754690, 42248672, "ef115fb5378a2dfed47504c39383fb64a57561fdc417044e1732a2959b7feb7c", 2201, listOf("tt", "ba")),
    TINY_AM("am", 36730123, 41182851, "51a75b6df8bdc1b1d220015c5a9849499dfe63b8e1c59b7e9d4fa5777f6bb827", 2202, listOf("am")),
    TINY_AR("ar", 31288207, 47732701, "5fe1ead077de58c3ad899b9ca8f25bf64797872ca8f8a380d41a8ed927e8cbb4", 2203, listOf("ar", "ar-EG", "ar-Levantine", "ar-Gulf", "ar-IQ", "ar-MA", "ar-DZ", "ar-TN", "ar-LY", "ar-SD", "ar-YE", "ar-MR")),
    TINY_BE("be", 36771925, 41182431, "550c75a2e67f7d9a8f9a294a30d174ea3d4e6823035ce7905581f034c406f744", 2204, listOf("be")),
    TINY_BG_SR_HR_BS_SL_MK("bg-sr-hr-bs-sl-mk", 36792926, 41178617, "633afa5ce0d5f8395bf340c40d74135e8c688e9039d7a29b2f3793ceb1fe55a9", 2205, listOf("bg", "sr", "sr_latn", "hr", "bs", "sl", "mk")),
    TINY_BN("bn", 35834382, 40115488, "acf676cdf33b97072f83224a5af7af105f1a4d86d7e448b6a4afc5d387cba791", 2206, listOf("bn")),
    TINY_EL("el", 35845004, 40113843, "d3f8672c1908d2bcc34c92ee33b32ea89deea0c0e94559b923d5b4a7f3cc2361", 2207, listOf("el")),
    TINY_EN_ES_IT_PT("en-es-it-pt", 32201841, 36923569, "7f2dcfcf16abd076769291aff538afa48ae08697c1ec69b90c7b9896f28b2e20", 2208, listOf("en", "es", "it", "pt")),
    TINY_EN_FA("en-fa", 30111631, 34619127, "026ec5da9f9eede7619f2c18e1fe2766a389dd6368f998572d2edc7cb9e36411", 2209, listOf("en", "fa")),
    TINY_EN_KM("en-km", 30127841, 34618350, "3c967ecf85208ef859f8610084df306b844f01a82f072aeda1413f960774d590", 2210, listOf("en", "km")),
    TINY_FA("fa", 35815700, 40114515, "aaec798b1752cac92070a21f76ade1eb5773d118990345006f92891978a81514", 2211, listOf("fa")),
    TINY_FR_DE("fr-de", 32274593, 37013290, "bad824503ae2250abab9004e36e863746e540209e01200a2294314e185a6b226", 2212, listOf("fr", "de")),
    TINY_GU_BN_PA_SI_OR_AS("gu-bn-pa-si-or-as", 38290793, 42788832, "5199fb8981ed019731d7baa1b078043607814b9c10ee76f0ef741a4583d9c83d", 2213, listOf("gu", "bn", "pa", "si", "or", "as")),
    TINY_HE("he", 37799563, 42249722, "dcda824d137c690816796803af6dfccaab82beb3a1d9387e446803b12aa2d365", 2214, listOf("he")),
    TINY_HI_MR_UR("hi-mr-ur", 31845599, 42916681, "5f537351717b1770462a9d5b5c073e02a8f861b7610afcf517f7b7127cff3840", 2215, listOf("hi", "hi-Deva", "mr", "mr-Deva", "ur")),
    TINY_HU_FI_ET("hu-fi-et", 37774766, 42240304, "1a9748a89206e1dd0d34111d36e9c26e6ce81118da9258287601adcaaebca353", 2216, listOf("hu", "fi", "et")),
    TINY_ID_MS("id-ms", 31307751, 37020915, "6182c427226c7ac59e92690fb86cde8414eba8ecb41af1d048bfb19d0e552756", 2217, listOf("id", "ms")),
    TINY_JA("ja", 38764152, 43302166, "a45ae9ceefd835f445129186d305162ee40a2c7603b2c8bd762e4a51cbb303d7", 2218, listOf("ja", "ja-Hira", "ja-Kana")),
    TINY_KA_HY("ka-hy", 36813389, 41183471, "28977ea8f4dae34968e1bc8f717dc8c34773fdbad97e5991c4fa369e22e5d73b", 2219, listOf("ka", "hy")),
    TINY_KK_KY("kk-ky", 37766871, 42249763, "8cebf29c2f128fbbeed46a93681f47303dc80d0418a723671ba56fe2c2da1f06", 2220, listOf("kk", "ky")),
    TINY_KO("ko", 37771646, 42241406, "90628502ceb88b0d06f7d47a0d01f2a2c5be7ff5df940050c8a58837396a24f0", 2221, listOf("ko")),
    TINY_KU("ku", 36787172, 41178347, "9036cad19914bbdef6e57e75632c397bfea8a38fa2c247ac07098deb73e4b04a", 2222, listOf("ku-Kurmanji", "ku-Sorani")),
    TINY_LT_LV("lt-lv", 36807639, 41175992, "908d833e27a77289c20ff114b9567e45836d33eb7b79af037df649906b7d6991", 2223, listOf("lt", "lv")),
    TINY_MN("mn", 36715471, 41184009, "4ad0c074a4996f2e7de27a96504b5967fb53dc218b1c701c7c7b34d87f50f295", 2224, listOf("mn")),
    TINY_MY("my", 35838550, 40117529, "d0deec7b8c745e5f66424c3b98e745d300b0c5f881372a040216dfcbdffda7ce", 2225, listOf("my")),
    TINY_NL_SV_NO_DA_IS_AF("nl-sv-no-da-is-af", 38278216, 42774575, "f3953e13b986071c11fc333ae6d9ca973fc0a67e9364fb5203e4ac7082e8d234", 2226, listOf("nl", "sv", "no-Bokmål", "no-Nynorsk", "da", "is", "af")),
    TINY_PL_CS_SK("pl-cs-sk", 31813790, 39697123, "571550b959e5214de3d8426db75cf108eda63bb532795200c32f0838fbb91849", 2227, listOf("pl", "cs", "sk")),
    TINY_RO_SQ("ro-sq", 36809390, 41175750, "3ded1e7a2330cf38ebabbf1521d90f91ab6f3c32fbf01be009910fc190546d91", 2228, listOf("ro", "sq")),
    TINY_TA_TE_KN_ML("ta-te-kn-ml", 38749394, 43324246, "650a602c38c3472f0edc7aed79419fa059dc1b8887dc2e49e2333503add04853", 2229, listOf("ta", "te", "kn", "ml")),
    TINY_TG("tg", 36742404, 41182427, "33eaf337b15c98673606e8865be06aa5847c329aed16fd623ac80cdf46592785", 2230, listOf("tg")),
    TINY_TH_LO("th-lo", 36804890, 41183271, "eb8454822468b5d6b84846cd51ad92b1714278d435cefb818f8b43de68916e5c", 2231, listOf("th", "lo")),
    TINY_TK("tk", 36778359, 41178490, "17c8a03f92f6a80f3d20536fea81b685b8fe801f7b2226c767cf0f27fb27c967", 2232, listOf("tk")),
    TINY_TR_AZ("tr-az", 31313514, 37020527, "84120b4649fa4d0d44888ef149d03cac9e4cdfd895d3dd17739f07cc63c85f67", 2233, listOf("tr", "az")),
    TINY_UZ("uz", 34192850, 39151265, "525696fb30a35ca5adb5615faec55553f451b9c2aa5401b33fa15bec2ae833b6", 2234, listOf("en", "uz-Latn", "uz-Latin-Russian", "uz-Cyrl")),
    TINY_VI("vi", 36794081, 41179177, "3181dd5e2382c447fb09e204b90dd43f5cf93d44dab32ee20bb2b162cee139bb", 2235, listOf("vi")),
    TINY_YUE("yue", 39728127, 44359429, "8e7cce5aed5c546930259bb7f0eb5073b72194c2a403775b5b30e00c32fec29e", 2236, listOf("yue")),
    TINY_ZH("zh", 37248441, 49852403, "5c381dab6ed388ac485c957835e3fe0d67edaebf00c98163b0666dabab478eea", 2237, listOf("zh-Hans", "zh-Hant"));
    // End packs

    constructor(pack: String, size: Long, disk: Long, hash: String, notification: Int, codes: List<String>) :
        this("tinyasr-$pack", codes.joinToString(" · ") { speechNames.getValue(it) }, "TinyASR · INT4",
            size + VAD_SIZE + LID_SIZE, disk + VAD_DISK + LID_DISK, hash, notification, codes, pack)

    val parts get() = if (tinyPack == null) listOf(ModelPart(url, archiveBytes, diskBytes, sha256)) else listOf(
        ModelPart(url, archiveBytes - VAD_SIZE - LID_SIZE, diskBytes - VAD_DISK - LID_DISK, sha256, "model.tzf"),
        ModelPart("$TINY_URL/silero_vad.onnx.gz", VAD_SIZE, VAD_DISK, VAD_HASH, "silero_vad.onnx"),
        ModelPart("$TINY_URL/tinylid.bin.gz", LID_SIZE, LID_DISK, LID_HASH, "tinylid.bin")
    )

    val url get() = if (tinyPack != null) "$TINY_URL/$tinyPack.tzf.gz" else "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/$id.tar.bz2"
    val files get() = if (tinyPack != null) setOf("model.tzf", "silero_vad.onnx", "tinylid.bin") else if (this == RU)
        setOf("encoder.int8.onnx", "decoder.onnx", "joiner.onnx", "tokens.txt", "LICENSE")
    else setOf("encoder.int8.onnx", "decoder.int8.onnx", "joiner.int8.onnx", "tokens.txt")
    val workName get() = "download-$id"
}

class ModelPart(val url: String, val bytes: Long, val disk: Long, val sha256: String, val output: String? = null)
