package ru.er_log.dictate.core.models

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.text.format.Formatter
import androidx.work.WorkInfo
import kotlinx.coroutines.flow.combine
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import ru.er_log.dictate.MainActivity
import ru.er_log.dictate.core.diagnostics.Journal
import ru.er_log.dictate.R
import java.io.File
import java.io.IOException
import java.net.URL
import javax.net.ssl.HttpsURLConnection

internal const val MODEL_SCREEN = "ru.er_log.dictate.MODELS"
private const val CHANNEL = "speech_models"

internal fun modelJobs(context: Context) = combine(SpeechModel.entries.map {
    WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(it.workName)
}) { groups ->
    SpeechModel.entries.mapIndexedNotNull { i, model ->
        val jobs = groups[i]
        val job = jobs.firstOrNull { !it.state.isFinished } ?: jobs.firstOrNull()
        job?.let { model to it }
    }.toMap()
}

internal fun SpeechModel.progressLabel(context: Context, job: WorkInfo): String =
    if (job.state != WorkInfo.State.RUNNING) context.getString(R.string.model_wait)
    else progressLabel(context, job.progress.getInt("percent", 0), job.progress.getLong("bytes", 0L))

private fun SpeechModel.progressLabel(context: Context, percent: Int, bytes: Long): String =
    if (percent == 100) context.getString(R.string.model_installing)
    else context.getString(R.string.model_progress, percent, Formatter.formatShortFileSize(context, bytes),
        Formatter.formatShortFileSize(context, archiveBytes))

internal fun WorkManager.download(model: SpeechModel) {
    val request = OneTimeWorkRequestBuilder<ModelWorker>()
        .setInputData(workDataOf("model" to model.id))
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .build()
    enqueueUniqueWork(model.workName, ExistingWorkPolicy.KEEP, request)
}

internal class ModelWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params), KoinComponent {
    private val store: ModelStore by inject()

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val model = SpeechModel.entries.find { it.id == inputData.getString("model") }
            ?: return@withContext Result.failure()
        if (model in store.library.value.installed) return@withContext Result.success()
        val dir = File(store.root, ".download-$id")
        val archive = File(dir, "model.tar.bz2")
        val staged = File(dir, "model")
        val context = applicationContext
        try {
            dir.deleteRecursively()
            if (store.root.usableSpace < model.archiveBytes + model.diskBytes + 8_000_000) {
                return@withContext failure("storage")
            }
            check(dir.mkdirs())
            val notifications = context.getSystemService(NotificationManager::class.java)
            notifications.createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.models_title), NotificationManager.IMPORTANCE_LOW)
            )
            val open = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java).apply {
                    action = MODEL_SCREEN
                    flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                }, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val builder = NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(context.getString(R.string.model_notification, model.language))
                .setContentIntent(open)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .addAction(0, context.getString(R.string.model_cancel),
                    WorkManager.getInstance(context).createCancelPendingIntent(id))

            suspend fun report(percent: Int, bytes: Long) {
                val unpack = percent == 100
                val caption = model.progressLabel(context, percent, bytes)
                val notification = builder.setContentText(caption).setProgress(100, percent, unpack).build()
                val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
                setForeground(ForegroundInfo(model.notificationId, notification, type))
                setProgress(workDataOf("percent" to percent, "bytes" to bytes))
            }

            Journal.event("Download started " + model.name)
            report(0, 0L)
            val conn = URL(model.url).openConnection() as HttpsURLConnection
            try {
                conn.connectTimeout = 20_000
                conn.readTimeout = 30_000
                conn.setRequestProperty("Accept-Encoding", "identity")
                val status = conn.responseCode
                if (status != 200) {
                    if (status == 429 || status >= 500) throw IOException("HTTP $status")
                    return@withContext failure("network")
                }
                var lastTime = 0L
                var lastPercent = 0
                conn.inputStream.buffered().use { input ->
                    downloadArchive(input, archive, model.archiveBytes, model.sha256) { bytes ->
                        val percent = (bytes * 100 / model.archiveBytes).toInt().coerceAtMost(99)
                        val now = SystemClock.elapsedRealtime()
                        if (percent > lastPercent && now - lastTime >= 400) {
                            report(percent, bytes)
                            lastTime = now
                            lastPercent = percent
                        }
                    }
                }
            } finally {
                conn.disconnect()
            }
            report(100, model.archiveBytes)
            extractModel(archive, staged, model)
            ensureActive()
            store.install(model, staged)
            Journal.event("Model installed " + model.name)
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: IOException) {
            Journal.event("Model download or installation failed", e)
            if (runAttemptCount < 2) Result.retry() else failure("network")
        } catch (e: IllegalArgumentException) {
            Journal.event("Model download or installation failed", e)
            failure("invalid")
        } catch (e: Exception) {
            Journal.event("Model download or installation failed", e)
            failure("install")
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun failure(reason: String) = Result.failure(workDataOf("error" to reason))
}
