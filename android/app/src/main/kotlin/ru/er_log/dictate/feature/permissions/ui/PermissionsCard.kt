package ru.er_log.dictate.feature.permissions.ui

import android.os.Build
import androidx.compose.animation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import ru.er_log.dictate.R
import ru.er_log.dictate.feature.permissions.domain.Permission
import ru.er_log.dictate.feature.permissions.domain.PermissionStatus

@Composable
fun PermissionsCard(uiState: PermissionsUiState, enabled: Boolean, tapToToggle: Boolean, onToggle: () -> Unit,
                    onGrantClick: (Permission) -> Unit) {
    var help by remember { mutableStateOf<Permission?>(null) }
    val colors = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.large, color = colors.surfaceContainer,
        border = BorderStroke(1.dp, colors.outlineVariant)) {
        Column {
            val overlayGranted = uiState.statuses[Permission.Overlay] == PermissionStatus.GRANTED
            val needsAccess = uiState.statuses[Permission.Accessibility] == PermissionStatus.DENIED
            Row(Modifier.fillMaxWidth().toggleable(enabled, role = Role.Switch) {
                if (!enabled && overlayGranted && needsAccess) help = Permission.Accessibility
                else onToggle()
            }.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.overlay_title), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(when {
                        !overlayGranted ->
                            if (Build.VERSION.SDK_INT >= 30) R.string.overlay_picker else R.string.overlay_access
                        needsAccess -> R.string.overlay_access_required
                        tapToToggle -> R.string.overlay_tap_hint
                        else -> R.string.overlay_hint
                    }), color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = enabled, onCheckedChange = null)
            }
            AnimatedVisibility(uiState.statuses[Permission.Overlay] == PermissionStatus.DENIED && Build.VERSION.SDK_INT >= 30,
                enter = expandVertically(), exit = shrinkVertically()) {
                TextButton(onClick = { help = Permission.Overlay }, modifier = Modifier.padding(horizontal = 8.dp)) {
                    Text(stringResource(R.string.overlay_blocked))
                }
            }
        }
    }
    AnimatedVisibility(uiState.statuses[Permission.Accessibility] == PermissionStatus.DENIED,
        enter = expandVertically() + slideInVertically { -it / 4 }, exit = shrinkVertically()) {
        val amber = if (colors.background.luminance() < .5f) Color(0xFFFFB870) else Color(0xFF984700)
        Surface(onClick = { help = Permission.Accessibility }, shape = MaterialTheme.shapes.large,
            color = colors.surfaceContainer, border = BorderStroke(1.dp, amber.copy(alpha = .46f))) {
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(34.dp).background(amber.copy(alpha = .12f), CircleShape),
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Warning, null, Modifier.size(19.dp), tint = amber)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.auto_paste), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.auto_paste_hint), color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.configure_access), color = amber,
                            style = MaterialTheme.typography.labelLarge)
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(18.dp), tint = amber)
                    }
                }
            }
        }
    }
    help?.let { permission ->
        PermissionHelpSheet(permission, onDismiss = { help = null },
            onOpenSettings = { onGrantClick(permission) })
    }
}
