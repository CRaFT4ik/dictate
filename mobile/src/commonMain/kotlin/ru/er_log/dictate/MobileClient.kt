package ru.er_log.dictate

import androidx.compose.runtime.*
import ru.er_log.dictate.core.transcribe.Phrase
import ru.er_log.dictate.core.i18n.InterfaceLanguage
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import ru.er_log.dictate.core.models.*
import kotlin.math.sqrt

interface MobilePlatform {
    fun localized(key: String, language: String): String
    fun preference(key: String): String?
    fun save(key: String, value: String)
    fun measureSpace() {}
    fun requestMicrophone()
    fun beginAudio(): Boolean
    fun endAudio()
    fun complete(text: String)
    fun timeLabel(epochMillis: Long): String
    fun writeClipboard(text: String)
    fun download(asset: ModelAsset)
    fun cancelDownload(id: String)
    fun removeModel(id: String): Boolean
    fun openSettings()
    fun shareLog()
    fun visit(url: String)
    fun checkUpdates()
    fun recordStats(words: Int, seconds: Double)
    fun report(message: String)
}

class ModelAsset internal constructor(model: SpeechModel) {
    val id = model.id
    val url = model.url
    val parts = model.parts
    val files = model.files.toList()
    val sha256 = model.sha256
    val bytes = model.archiveBytes
    val disk = model.diskBytes
    val language = model.language
}

internal data class Installation(
    val path: String? = null,
    val progress: Int? = null,
    val failure: String? = null,
)

class Day(val label: String, val words: Int, val phrases: Int, val seconds: Double)
internal enum class Stage { Idle, Recording, Decoding }

class MobileClient internal constructor(
    internal val platform: MobilePlatform,
    private val load: (SpeechModel, String, String) -> SpeechEngine,
    private val scope: CoroutineScope = MainScope(),
    private val worker: CoroutineDispatcher = Dispatchers.Default,
) {
    internal var space by mutableStateOf(DeviceSpace())
    fun measured(memory: Long, disk: Long) { space = DeviceSpace(memory, disk) }
    val assets = SpeechModel.entries.map(::ModelAsset)
    internal val installations = mutableStateMapOf<SpeechModel, Installation>()
    private var preferred by mutableStateOf(platform.preference("model"))
    internal val active get() = SpeechModel.entries.filter { installations[it]?.path != null }
        .let { ready -> ready.find { it.id == preferred } ?: ready.firstOrNull() }
    internal val pending get() = installations.any { it.value.progress != null }
    internal var microphone by mutableStateOf(false)
    internal var keyboard by mutableStateOf(false)
    internal var reduceMotion by mutableStateOf(false)
    internal var days by mutableStateOf(emptyList<Day>())
    internal var update by mutableStateOf("")
    internal var updateLink by mutableStateOf("")
    internal var notice by mutableStateOf("")
    internal val history = mutableStateListOf<Phrase>()
    internal var preview by mutableStateOf("")
    internal var stage by mutableStateOf(Stage.Idle)
        private set
    internal val level = MutableStateFlow(0f)
    internal var elapsed by mutableStateOf(0)
    private var input: Channel<FloatArray>? = null
    private var recognition: Job? = null
    private val engineLock = Mutex()
    private data class DecoderKey(val model: SpeechModel, val code: String, val extra: Map<String, String>)
    private var cached: Pair<DecoderKey, SpeechEngine>? = null
    internal var automatic by mutableStateOf(platform.preference("detectSpeech") != "false")
        private set
    internal fun changeAutomatic(value: Boolean) {
        platform.save("detectSpeech", value.toString())
        automatic = value
    }
    internal var preferences by mutableStateOf(speechPreferences(platform.preference("speechLanguages"),
        platform.preference("speechDefault") ?: "en"))
        private set
    private var selectedCode by mutableStateOf(platform.preference("speechCode"))
    internal fun activeCode(model: SpeechModel) =
        selectedCode?.takeIf { model.id == preferred && it in model.codes } ?: model.preferredCode(preferences)

    internal fun activeLabel(model: SpeechModel) =
        model.activeLabel(activeCode(model), preferences, installations.filterValues { it.path != null }.keys, automatic)

    internal fun changePreferences(codes: List<String>) {
        preferences = speechPreferences(codes.joinToString(","), preferences.first())
        platform.save("speechLanguages", preferences.joinToString(","))
    }

    // A standby session can contain several recordings. Keep at most one
    // decoder resident and never destroy it during an in-flight native call.
    private fun releaseEngine() {
        cached?.second?.close()
        cached = null
    }

    fun trimMemory() {
        scope.launch(worker) { engineLock.withLock { releaseEngine() } }
    }

    private fun engine(key: DecoderKey, path: String): SpeechEngine {
        cached?.let { if (it.first == key) return it.second }
        releaseEngine()
        return load(key.model, path, key.code).withLanguages(key.extra).also { cached = key to it }
    }

    private var sampleCount = 0L
    val recording get() = stage == Stage.Recording
    internal var language by mutableStateOf(InterfaceLanguage.from(platform.preference("interfaceLanguage")))
        private set

    internal fun chooseLanguage(value: InterfaceLanguage) {
        language = value
        platform.save("interfaceLanguage", value.tag)
    }

    internal fun t(key: String) = platform.localized(key, language.tag)

    fun refresh(granted: Boolean, keyboardReady: Boolean, reduced: Boolean, stats: List<Day>) {
        microphone = granted
        keyboard = keyboardReady
        reduceMotion = reduced
        days = stats
    }

    fun versionStatus(message: String, link: String) {
        update = message
        updateLink = link
    }

    fun installation(id: String, path: String?, percent: Int, failure: String?) {
        val model = SpeechModel.entries.find { it.id == id } ?: return
        installations[model] = Installation(path, percent.takeIf { it >= 0 }, failure)
    }

    internal fun select(model: SpeechModel, code: String = model.preferredCode(preferences)) {
        require(code in model.codes)
        selectedCode = code
        platform.save("speechCode", code)
        preferred = model.id
        platform.save("model", model.id)
    }

    internal fun fetch(model: SpeechModel, code: String = model.preferredCode(preferences)) {
        select(model, code)
        installations[model] = Installation(progress = 0)
        platform.download(assets[model.ordinal])
    }

    internal fun remove(model: SpeechModel) {
        if (stage != Stage.Idle) return
        if (platform.removeModel(model.id)) {
            installations.remove(model)
            trimMemory()
        }
        else notice = t("model_delete_error")
    }

    fun start() {
        if (stage != Stage.Idle) return
        val model = active ?: run {
            notice = t(if (pending) "model_loading" else "model_required")
            return
        }
        if (!microphone) return platform.requestMicrophone()
        val path = installations[model]?.path ?: return
        if (!platform.beginAudio()) {
            notice = t("mic_failed")
            return
        }
        val code = activeCode(model)
        val ready = installations.filterValues { it.path != null }
        val extra = model.additionalLanguages(code, preferences, ready.keys, automatic)
            .mapValues { checkNotNull(ready.getValue(it.value).path) }
        val key = DecoderKey(model, code, extra)
        val channel = Channel<FloatArray>(384)
        input = channel
        sampleCount = 0
        elapsed = 0
        stage = Stage.Recording
        recognition = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            var finalText = ""
            try {
                val text = withContext(worker) {
                    engineLock.withLock {
                        try {
                            engine(key, path).recognize(channel) { partial ->
                                scope.launch {
                                    if (input === channel) preview = partial
                                }
                            }
                        } catch (error: Exception) {
                            releaseEngine()
                            throw error
                        }
                    }
                }
                if (text.isBlank()) notice = t("toast_no_speech") else {
                    history.add(0, Phrase(text, kotlin.time.Clock.System.now().toEpochMilliseconds()))
                    if (history.size > 30) history.removeAt(30)
                    platform.recordStats(text.trim().split(Regex("\\s+")).size, sampleCount.toDouble() / SAMPLE_RATE)
                    finalText = text
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                platform.report("Recognition: " + failure.stackTraceToString())
                notice = t("toast_recognition_error")
            } finally {
                if (input === channel) {
                    if (recording) platform.endAudio()
                    input = null
                    channel.cancel()
                    stage = Stage.Idle
                    level.value = 0f
                    elapsed = 0
                    preview = ""
                    platform.complete(finalText)
                }
            }
        }
    }

    // Audio arrives in order on the main queue. A slow decoder must never
    // cause unbounded PCM retention or silently omit part of a phrase.
    internal fun audio(samples: FloatArray) {
        if (!recording || samples.isEmpty()) return
        if (input?.trySend(samples)?.isSuccess != true) return interrupted()
        sampleCount += samples.size
        elapsed = (sampleCount * 10 / SAMPLE_RATE).toInt()
        level.value = (sqrt(samples.sumOf { (it * it).toDouble() } / samples.size) * 12).toFloat().coerceIn(0f, 1f)
    }

    fun stop() {
        if (!recording) return
        stage = Stage.Decoding
        platform.endAudio()
        input?.close()
    }

    fun cancel() {
        // Closing the channel first would flush a final transcript before cancellation.
        recognition?.cancel()
        if (recording) stop()
    }

    fun interrupted() {
        cancel()
        notice = t("mic_failed")
    }
}
