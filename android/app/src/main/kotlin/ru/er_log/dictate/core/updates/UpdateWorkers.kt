package ru.er_log.dictate.core.updates

import android.content.Context
import android.os.SystemClock
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.*
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import ru.er_log.dictate.core.diagnostics.Journal
import java.io.IOException
import java.io.InputStream
import java.net.URL
import javax.net.ssl.HttpsURLConnection

private suspend fun fetch(url: String, read: suspend (InputStream) -> Unit) {
    val connection = URL(url).openConnection() as HttpsURLConnection
    try {
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        connection.useCaches = false
        connection.setRequestProperty("Accept-Encoding", "identity")
        connection.setRequestProperty("User-Agent", "Dictate-Android")
        if (connection.responseCode != 200) throw IOException("Release HTTP ${connection.responseCode}")
        connection.inputStream.use { read(it) }
    } finally {
        connection.disconnect()
    }
}

internal class CheckReleaseWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params), KoinComponent {
    private val updates: Updates by inject()

    override suspend fun doWork() = withContext(Dispatchers.IO) {
        try {
            fetch("$RELEASES/latest/download/updates.json") { stream ->
                val buffer = ByteArray(16 * 1024)
                var n = 0
                while (n < buffer.size) {
                    val count = stream.read(buffer, n, buffer.size - n)
                    if (count < 0) break
                    n += count
                }
                require(n < buffer.size)
                updates.accept(String(buffer, 0, n, Charsets.UTF_8))
            }
            Result.success()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Journal.event("Release check failed", e)
            Result.failure()
        }
    }
}

internal class DownloadReleaseWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params), KoinComponent {
    private val updates: Updates by inject()

    override suspend fun doWork() = withContext(Dispatchers.IO) {
        val release = updates.release.value?.takeIf { it.build == inputData.getInt("build", -1) }
            ?: return@withContext Result.failure()
        val file = updates.apk(release)
        val part = file.resolveSibling("$id.part.apk")
        try {
            file.parentFile!!.mkdirs()
            var last = 0L
            fetch(release.url) { input ->
                part.outputStream().use { output ->
                    release.copyVerified(input, output) { percent ->
                        val now = SystemClock.elapsedRealtime()
                        if (now - last >= 300 || percent == 100) {
                            setProgress(workDataOf("percent" to percent))
                            last = now
                        }
                    }
                }
            }
            updates.installer.verify(part, release)
            ensureActive()
            check(part.renameTo(file))
            Result.success()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Journal.event("Release download or validation failed", e)
            if (e is IOException && runAttemptCount < 2) Result.retry() else Result.failure()
        } finally {
            part.delete()
        }
    }
}
