package ru.er_log.dictate.core.diagnostics

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import android.widget.Toast
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import ru.er_log.dictate.R
import java.io.File
import java.time.Instant
import java.util.concurrent.Executors
import kotlin.system.exitProcess

/** Local only. Callers pass fixed event names, never text, audio, URLs or intent extras. */
internal object Journal {
    private const val LIMIT = 256 * 1024
    private val writer = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + writer)
    private lateinit var directory: File
    private lateinit var device: String
    private val crashLock = Any()

    fun install(app: Context) {
        directory = File(app.noBackupFilesDir, "diagnostics")
        val version = app.packageManager.getPackageInfo(app.packageName, 0)
        device = "Dictate " + version.versionName + " (" + androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(version) + ")" +
            " | Android " + Build.VERSION.RELEASE + " API " + Build.VERSION.SDK_INT +
            " | " + Build.MANUFACTURER + " " + Build.MODEL + " | " + Build.SUPPORTED_ABIS.joinToString() +
            " | build " + Build.DISPLAY + " | patch " + Build.VERSION.SECURITY_PATCH +
            " | heap limit " + Runtime.getRuntime().maxMemory() / 1048576 + " MiB"
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                // Don't depend on the main looper or the logging executor during a crash.
                synchronized(crashLock) {
                    append("crash", entry("FATAL", thread, error))
                }
            } catch (_: Throwable) {
                // Storage may be full. Always delegate to Android's original crash handler.
            } finally {
                if (previous != null) previous.uncaughtException(thread, error)
                else {
                    Process.killProcess(Process.myPid())
                    exitProcess(10)
                }
            }
        }
        event("App started")
    }

    fun event(name: String, error: Throwable? = null) {
        if (!::directory.isInitialized) return
        val thread = Thread.currentThread()
        val timestamp = Instant.now()
        scope.launch { runCatching { append("events", entry(name, thread, error, timestamp)) } }
    }

    private fun entry(name: String, thread: Thread, error: Throwable?, time: Instant = Instant.now()) = buildString {
        appendLine("$time  [$name]  " + thread.name + " #" + thread.id)
        if (error != null || name == "App started") appendLine(device)
        // Exception messages can contain dictated text or a field value. Preserve frames and causes.
        fun trace(t: Throwable, prefix: String, depth: Int) {
            if (depth > 16 || length > LIMIT / 2) return
            appendLine(prefix + t.javaClass.name)
            t.stackTrace.forEach { appendLine("    at $it") }
            t.suppressed.forEach { trace(it, "Suppressed: ", depth + 1) }
            t.cause?.let { trace(it, "Caused by: ", depth + 1) }
        }
        if (error != null) trace(error, "", 0)
    }

    private fun append(name: String, text: String) {
        directory.mkdirs()
        val file = File(directory, "$name.log")
        val bytes = text.toByteArray()
        if (file.length() + bytes.size > LIMIT) {
            val previous = File(directory, "$name.old")
            previous.delete()
            if (!file.renameTo(previous)) file.delete()
        }
        file.appendBytes(if (bytes.size > LIMIT) bytes.copyOf(LIMIT) else bytes)
    }

    suspend fun share(context: Context) {
        try {
            val uri = withContext(writer) {
                val dir = File(context.cacheDir, "export").apply { mkdirs() }
                val report = File(dir, "Dictate-log.txt")
                report.bufferedWriter().use { out ->
                    out.appendLine(device)
                    for (name in listOf("events.old", "events.log", "crash.old", "crash.log")) {
                        val file = File(directory, name)
                        if (file.isFile) file.bufferedReader().use { it.copyTo(out) }
                    }
                }
                FileProvider.getUriForFile(context, context.packageName + ".logs", report)
            }
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = android.content.ClipData.newRawUri("Dictate", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(send, context.getString(R.string.share_log)))
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            event("Export failed", e)
            Toast.makeText(context, R.string.share_failed, Toast.LENGTH_SHORT).show()
        }
    }
}
