package ru.er_log.dictate

import kotlinx.coroutines.*
import ru.er_log.dictate.core.models.*
import kotlin.test.*
import ru.er_log.dictate.core.i18n.InterfaceLanguage

class SessionTest {
    private val host = TestPlatform()
    private val calls = mutableListOf<Int>()
    private val client = MobileClient(host, { _, _, _ ->
        object : PhraseSpeech() {
            override fun infer(samples: FloatArray): Hypothesis {
                calls += samples.size
                return if (calls.size == 1) Hypothesis("мир", arrayOf(" мир"), floatArrayOf(.1f))
                else Hypothesis("привет мир", arrayOf(" привет", " мир"), floatArrayOf(.1f, 1.15f))
            }
            override fun close() {}
        }
    }, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined)

    private fun install(model: SpeechModel = SpeechModel.RU) {
        client.installation(model.id, "/model", -1, null)
        client.refresh(true, false, false, emptyList())
    }

    @Test fun interfaceLanguagePersistsIndependentlyOfSpeechAndResetsToSystem() {
        install()
        assertEquals(InterfaceLanguage.System, client.language)
        client.chooseLanguage(InterfaceLanguage.Tatar)
        val restored = MobileClient(host, { _, _, _ -> error("Must not load a model") },
            CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined)
        assertEquals(InterfaceLanguage.Tatar, restored.language)
        assertEquals("tt", restored.t("interface_language"))
        assertEquals(SpeechModel.RU, client.active)
        restored.chooseLanguage(InterfaceLanguage.System)
        assertEquals("", host.preference("interfaceLanguage"))
        assertEquals("", restored.t("interface_language"))
    }

    @Test fun revisesPreviewAfterPauseAndCommitsOnlyOnce() {
        install()
        client.start()
        repeat(10) { client.audio(FloatArray(512) { .1f }) }
        repeat(25) { client.audio(FloatArray(512)) }
        assertEquals("Мир.", client.preview)
        assertTrue(client.history.isEmpty())
        repeat(10) { client.audio(FloatArray(512) { .1f }) }
        client.stop()
        client.stop()
        assertEquals(listOf(35 * 512, 45 * 512), calls)
        assertEquals(listOf("Привет. Мир"), host.results)
        assertEquals(host.results, client.history.map { it.text })
        assertEquals(2, host.words)
        assertEquals(Stage.Idle, client.stage)
    }

    @Test fun cancellationDiscardsQueuedSpeechAndStopsCapture() {
        install()
        client.start()
        repeat(10) { client.audio(FloatArray(512) { .1f }) }
        client.cancel()
        assertEquals(Stage.Idle, client.stage)
        assertEquals(1, host.stops)
        assertEquals(listOf(""), host.results)
        assertEquals(0, host.words)
        assertTrue(client.history.isEmpty())
    }

    @Test fun unfinishedDownloadDoesNotReplaceInstalledModel() {
        install()
        client.fetch(SpeechModel.EN)
        assertTrue(client.pending)
        assertEquals(SpeechModel.RU, client.active)
        client.installation(SpeechModel.EN.id, null, -1, "model_invalid")
        assertFalse(client.pending)
        assertEquals(SpeechModel.RU, client.active)
    }
}

private class TestPlatform : MobilePlatform {
    var words = 0
    var stops = 0
    val results = mutableListOf<String>()
    private val preferences = mutableMapOf<String, String>()
    override fun localized(key: String, language: String) = if (key == "interface_language") language else key
    override fun preference(key: String) = preferences[key]
    override fun save(key: String, value: String) { preferences[key] = value }
    override fun requestMicrophone() = error("Unexpected permission request")
    override fun beginAudio() = true
    override fun endAudio() { stops++ }
    override fun complete(text: String) { results += text }
    override fun timeLabel(epochMillis: Long) = ""
    override fun writeClipboard(text: String) = error("Unexpected clipboard write")
    override fun download(asset: ModelAsset) {}
    override fun cancelDownload(id: String) {}
    override fun removeModel(id: String) = true
    override fun openSettings() {}
    override fun shareLog() {}
    override fun visit(url: String) {}
    override fun checkUpdates() {}
    override fun recordStats(words: Int, seconds: Double) { this.words += words }
    override fun report(message: String) = error(message)
}
