package ru.er_log.dictate.core.updates

import android.content.Context
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import androidx.work.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

internal const val DOWNLOAD = "app-update-download"
private const val CHECK = "app-update-check"
private const val PERIODIC = "app-update-periodic"
private val network = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

internal class Updates(private val context: Context, val installer: UpdateInstaller) {
    private val work = WorkManager.getInstance(context)
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    val version = PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(context.packageName, 0))
    val build = (version - VERSION_OFFSET).coerceAtLeast(0)
    private val filename = if (Build.SUPPORTED_ABIS.firstOrNull() == "arm64-v8a")
        "Dictate-android-arm64-v8a.apk" else "Dictate-android.apk"
    private val latest = MutableStateFlow(runCatching { parse(prefs.getString("feed", null).orEmpty()) }.getOrNull())
    val release = latest.asStateFlow()
    val dismissed = MutableStateFlow(prefs.getInt("dismissed", 0))
    private fun job(name: String) = work.getWorkInfosForUniqueWorkFlow(name)
        .map { jobs -> jobs.firstOrNull { !it.state.isFinished } ?: jobs.firstOrNull() }
    val check = job(CHECK)
    val download = job(DOWNLOAD)

    fun parse(text: String): Release? {
        val data = JSONObject(text)
        val file = data.getJSONObject("files").getJSONObject(filename)
        val candidate = Release(data.getInt("build"), data.getString("tag"), filename,
            file.getLong("size"), file.getString("sha256"))
        return candidate.takeIf { it.versionCode > version }
    }

    fun schedule() {
        // Only GitHub builds use the release signing key and monotonically increasing codes.
        if (build == 0L) return
        work.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<CheckReleaseWorker>(12, TimeUnit.HOURS)
                .setConstraints(network).build())
        context.cacheDir.resolve("updates").listFiles()?.filter { file ->
            val expired = file.name.endsWith(".part.apk") && System.currentTimeMillis() - file.lastModified() > 86_400_000
            expired || (file.extension == "apk" && file.nameWithoutExtension.toLongOrNull()?.let {
                it <= build || it < (latest.value?.build ?: 0)
            } == true)
        }?.forEach { it.delete() }
    }

    @Synchronized
    fun accept(text: String) {
        val candidate = parse(text) ?: return
        if (candidate.build <= (latest.value?.build ?: 0)) return
        prefs.edit().putString("feed", text).apply()
        latest.value = candidate
    }

    fun dismiss(build: Int) {
        prefs.edit().putInt("dismissed", build).apply()
        dismissed.value = build
    }

    fun checkNow() {
        work.enqueueUniqueWork(CHECK, ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<CheckReleaseWorker>().build())
    }

    fun apk(release: Release) = File(context.cacheDir, "updates/${release.build}.apk")

    fun download(release: Release) {
        work.enqueueUniqueWork(DOWNLOAD, ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<DownloadReleaseWorker>().setConstraints(network)
                .addTag("build-${release.build}").setInputData(workDataOf("build" to release.build)).build())
    }

    fun cancel() { work.cancelUniqueWork(DOWNLOAD) }
}
