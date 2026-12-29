package ru.er_log.dictate.core.models

import android.content.Intent
import android.net.ConnectivityManager
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkInfo
import androidx.work.WorkManager
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import ru.er_log.dictate.MainActivity

/** Uses only public fixtures on the disposable emulator in check-android.yml.
 * The release UI check separately exercises AudioRecord and the virtual microphone. */
@RunWith(AndroidJUnit4::class)
class OfflineDecoderTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext

    @Test
    fun switchLanguagesOffline() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixtures") == "emulator")
        check(shell("getprop ro.kernel.qemu") == "1")
        val activity = instrumentation.startActivitySync(
            Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        val store = GlobalContext.get().get<ModelStore>()
        val pack = SpeechModel.TINY_EN_RU_UK
        check(store.library.value.installed.isEmpty())
        fun network(enabled: Boolean) {
            for (type in listOf("wifi", "data")) {
                val command = "svc $type " + if (enabled) "enable" else "disable"
                shell(command)
            }
        }
        try {
            runBlocking {
                val manager = WorkManager.getInstance(app)
                store.setLanguages(listOf("ru"))
                manager.download(pack, "ru")
                val job = withTimeout(240_000) {
                    store.downloads.first { it?.get(pack)?.state?.isFinished == true }!!.getValue(pack)
                }
                check(job.state == WorkInfo.State.SUCCEEDED) { "TinyASR install: ${job.outputData}" }
                check(store.library.value.active == pack && store.library.value.code == "ru")
                network(false)
                val connectivity = app.getSystemService(ConnectivityManager::class.java)
                withTimeout(15_000) { while (connectivity.activeNetwork != null) delay(100) }

                val russian = pcm("ru.pcm")
                val english = pcm("en.pcm")
                store.setLanguages(listOf("ru", "en"))
                recognize(store, english, "90210")
                recognize(store, russian + FloatArray(SAMPLE_RATE) + english, "похвал", "90210")
                store.setLanguages(listOf("ru"))
                recognize(store, russian, "похвал")
                store.setLanguages(listOf("en"))
                recognize(store, english, "90210")
                store.setLanguages(listOf("ru"))
                recognize(store, russian, "похвал")
                check(manager.getWorkInfosForUniqueWork(pack.workName).get().single().id == job.id)
                check(store.delete(pack))
                check(!store.root.resolve(pack.id).exists())

                val model = SpeechModel.RU
                val stage = app.cacheDir.resolve("fixture")
                val archive = app.cacheDir.resolve("giga.tar.bz2")
                extractModel(archive, stage, model)
                store.install(model, stage, "ru")
                recognize(store, russian, "похвал", "любви")
                check(store.delete(model))
            }
        } finally {
            network(true)
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    private fun shell(command: String) = android.os.ParcelFileDescriptor.AutoCloseInputStream(
        instrumentation.uiAutomation.executeShellCommand(command)
    ).bufferedReader().use { it.readText().trim() }

    private fun pcm(name: String): FloatArray {
        val raw = ByteBuffer.wrap(File(app.cacheDir, name).readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(raw.remaining() / 2) { raw.short / 32768f }
    }

    private suspend fun recognize(store: ModelStore, samples: FloatArray, vararg expected: String) {
        val packets = Channel<FloatArray>(Channel.UNLIMITED)
        for (i in samples.indices step 512) {
            packets.send(samples.copyOfRange(i, minOf(i + 512, samples.size)))
        }
        repeat(30) { packets.send(FloatArray(512)) }
        packets.close()
        var preview = ""
        val start = SystemClock.elapsedRealtime()
        val text = checkNotNull(store.recognize { it.recognize(packets) { value -> preview = value } })
        android.util.Log.i("DecoderCheck", "${store.library.value.active} ${store.library.value.code} " +
            "${SystemClock.elapsedRealtime() - start} ms: $text")
        for (word in expected) {
            check(text.contains(word, ignoreCase = true) && preview.contains(word, ignoreCase = true)) {
                "Expected $word in preview '$preview' and transcript '$text'"
            }
        }
    }
}
