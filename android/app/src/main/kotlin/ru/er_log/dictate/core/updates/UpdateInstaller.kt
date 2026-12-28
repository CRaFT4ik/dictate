package ru.er_log.dictate.core.updates

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import ru.er_log.dictate.core.diagnostics.Journal
import java.io.File

internal sealed interface InstallState {
    data object Idle : InstallState
    data object Installing : InstallState
    data class Confirm(val intent: Intent) : InstallState
    data object Failed : InstallState
}

internal class UpdateInstaller(private val context: Context) {
    private val state = MutableStateFlow<InstallState>(InstallState.Idle)
    val status = state.asStateFlow()
    val busy get() = state.value == InstallState.Installing || state.value is InstallState.Confirm
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pm = context.packageManager
    private val sessions = pm.packageInstaller
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)

    @Suppress("DEPRECATION")
    fun verify(file: File, release: Release) {
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES
            else PackageManager.GET_SIGNATURES
        fun PackageInfo.signers() = if (Build.VERSION.SDK_INT >= 28) signingInfo?.apkContentsSigners?.toSet()
            else signatures?.toSet()
        val installed = pm.getPackageInfo(context.packageName, flags)
        val candidate = requireNotNull(pm.getPackageArchiveInfo(file.absolutePath, flags))
        require(candidate.packageName == installed.packageName)
        require(PackageInfoCompat.getLongVersionCode(candidate) == release.versionCode.toLong())
        require(release.versionCode > PackageInfoCompat.getLongVersionCode(installed))
        val trusted = installed.signers()
        require(!trusted.isNullOrEmpty() && trusted == candidate.signers())
    }

    fun install(file: File, release: Release, recording: () -> Boolean) {
        val before = state.value
        if (before == InstallState.Installing || before is InstallState.Confirm ||
            !state.compareAndSet(before, InstallState.Installing)) return
        scope.launch {
            var id = -1
            try {
                verify(file, release)
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                    setAppPackageName(context.packageName)
                    setSize(release.bytes)
                    if (Build.VERSION.SDK_INT >= 31) {
                        setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                    }
                    if (Build.VERSION.SDK_INT >= 33) setPackageSource(PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE)
                }
                id = sessions.createSession(params)
                sessions.openSession(id).use { session ->
                    session.openWrite("base.apk", 0, release.bytes).use { output ->
                        file.inputStream().use { release.copyVerified(it, output) {} }
                        session.fsync(output)
                    }
                    check(!recording())
                    // The system fills in the result. Restrict the mutable intent to our private receiver.
                    val callback = Intent(context, InstallResultReceiver::class.java)
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                        (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                    val result = PendingIntent.getBroadcast(context, id, callback, flags)
                    check(prefs.edit().putInt("session", id).commit())
                    session.commit(result.intentSender)
                }
            } catch (e: Exception) {
                if (id >= 0) runCatching { sessions.abandonSession(id) }
                if (e is IllegalArgumentException) file.delete()
                Journal.event("Update installation failed", e)
                state.value = InstallState.Failed
            }
        }
    }

    fun confirming() { state.value = InstallState.Installing }
    fun failed() { state.value = InstallState.Failed }

    @Suppress("DEPRECATION")
    fun result(intent: Intent) {
        val id = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        if (id < 0 || prefs.getInt("session", -1) != id) return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
            state.value = if (confirm == null) InstallState.Failed else InstallState.Confirm(confirm)
            return
        }
        prefs.edit().remove("session").apply()
        state.value = when (status) {
            PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> InstallState.Idle
            else -> {
                Journal.event("Update installer status $status")
                InstallState.Failed
            }
        }
    }
}

internal class InstallResultReceiver : BroadcastReceiver(), KoinComponent {
    private val installer: UpdateInstaller by inject()
    override fun onReceive(context: Context, intent: Intent) { installer.result(intent) }
}
