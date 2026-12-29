package ru.er_log.dictate.feature.updates

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.work.WorkInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import ru.er_log.dictate.R
import ru.er_log.dictate.core.transcribe.DictationSession
import ru.er_log.dictate.core.updates.*

@Composable
internal fun UpdateCard(settings: Boolean = false) {
    val updates = koinInject<Updates>()
    if (updates.build == 0L) return
    val current by updates.release.collectAsStateWithLifecycle()
    val dismissed by updates.dismissed.collectAsStateWithLifecycle()
    val release = current
    if (release == null) {
        if (settings) CheckRow(updates)
        return
    }
    val session = koinInject<DictationSession>()
    val capture by session.capture.collectAsStateWithLifecycle()
    AnimatedVisibility(settings || (release.build != dismissed && capture == null),
        enter = expandVertically() + slideInVertically { -it / 3 }, exit = shrinkVertically()) {
        val context = LocalContext.current
        val colors = MaterialTheme.colorScheme
        val task by updates.download.collectAsStateWithLifecycle(null)
        val job = task?.takeIf { "build-${release.build}" in it.tags }
        val state by updates.installer.status.collectAsStateWithLifecycle()
        val active = job != null && !job.state.isFinished
        var allowed by remember { mutableStateOf(false) }
        var ready by remember(release) { mutableStateOf(false) }
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(lifecycle, release, job?.state, state) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                val (downloaded, permitted) = withContext(Dispatchers.IO) {
                    val exists = updates.apk(release).isFile
                    exists to (exists && context.packageManager.canRequestPackageInstalls())
                }
                ready = downloaded
                allowed = permitted
            }
        }
        val installing = state == InstallState.Installing || state is InstallState.Confirm
        Surface(shape = MaterialTheme.shapes.large, color = colors.surfaceContainerHigh) {
            Column(Modifier.fillMaxWidth().animateContentSize().padding(horizontal = 16.dp, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.new_build, release.build), Modifier.weight(1f),
                        style = MaterialTheme.typography.titleSmall)
                    if (!settings && !installing) IconButton(onClick = { updates.dismiss(release.build) }) {
                        Icon(Icons.Default.Close, stringResource(R.string.update_later), Modifier.size(19.dp))
                    }
                }
                val percent = job?.progress?.getInt("percent", 0) ?: 0
                val label = when {
                    installing -> stringResource(R.string.model_installing)
                    active && job?.state != WorkInfo.State.RUNNING -> stringResource(R.string.model_wait)
                    active -> "$percent%"
                    state == InstallState.Failed -> stringResource(R.string.install_failed)
                    ready && !allowed -> stringResource(R.string.install_permission)
                    ready -> stringResource(R.string.install_hint)
                    job?.state == WorkInfo.State.FAILED -> stringResource(R.string.update_failed)
                    else -> stringResource(R.string.update_size, Formatter.formatShortFileSize(context, release.bytes))
                }
                if (active) {
                    val progress by animateFloatAsState(percent / 100f, label = "APK progress")
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    if (!installing) TextButton(enabled = capture == null, onClick = {
                        when {
                            active -> updates.cancel()
                            !ready -> updates.download(release)
                            !allowed -> try {
                                context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.fromParts("package", context.packageName, null)))
                            } catch (_: RuntimeException) {
                                Toast.makeText(context, R.string.open_manually, Toast.LENGTH_LONG).show()
                            }
                            else -> updates.installer.install(updates.apk(release), release) { session.capture.value != null }
                        }
                    }) {
                        Text(stringResource(when {
                            active -> R.string.model_cancel
                            ready && !allowed -> R.string.configure_access
                            ready -> R.string.install_update
                            else -> R.string.download_update
                        }))
                    }
                }
            }
        }
    }
}

@Composable
private fun CheckRow(updates: Updates) {
    val check by updates.check.collectAsStateWithLifecycle(null)
    val checking = check?.state?.isFinished == false
    Row(Modifier.fillMaxWidth().animateContentSize(tween(280)), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Dictate · Build ${updates.build}", style = MaterialTheme.typography.titleSmall)
            val label = when (check?.state) {
                WorkInfo.State.SUCCEEDED -> R.string.up_to_date
                WorkInfo.State.FAILED -> R.string.update_failed
                else -> null
            }
            if (label != null) Text(stringResource(label), style = MaterialTheme.typography.bodySmall)
        }
        TextButton(onClick = updates::checkNow, enabled = !checking) {
            Text(stringResource(if (checking) R.string.checking_update else R.string.check_updates))
        }
    }
}
