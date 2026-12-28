package ru.er_log.dictate.feature.permissions.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ru.er_log.dictate.R
import ru.er_log.dictate.feature.permissions.domain.Permission

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PermissionHelpSheet(permission: Permission, onDismiss: () -> Unit, onOpenSettings: () -> Unit) {
    val context = LocalContext.current
    val overlay = permission == Permission.Overlay
    ModalBottomSheet(onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(if (overlay) R.string.overlay_access else R.string.accessibility_help_title),
                style = MaterialTheme.typography.titleLarge)
            Text(stringResource(if (overlay) R.string.overlay_instructions else R.string.access_instructions))
            Button(onClick = { onDismiss(); onOpenSettings() }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.accessibility_help_open_settings))
            }
            if (Build.VERSION.SDK_INT >= 33) {
                HorizontalDivider()
                Text(stringResource(R.string.restricted_title), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.restricted_info), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = {
                    try {
                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null)))
                    } catch (_: RuntimeException) {
                        Toast.makeText(context, R.string.open_manually, Toast.LENGTH_LONG).show()
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.app_info)) }
            }
        }
    }
}
