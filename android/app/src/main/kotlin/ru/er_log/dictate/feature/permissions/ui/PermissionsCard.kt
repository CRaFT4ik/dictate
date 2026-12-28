package ru.er_log.dictate.feature.permissions.ui

import android.os.Build
import androidx.compose.animation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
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
fun PermissionsCard(uiState: PermissionsUiState, enabled: Boolean, onToggle: () -> Unit,
                    onGrantClick: (Permission) -> Unit) {
    var help by remember { mutableStateOf<Permission?>(null) }
    val colors = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.large, color = colors.surfaceContainer,
        border = BorderStroke(1.dp, colors.outlineVariant)) {
        Column {
            Row(Modifier.fillMaxWidth().toggleable(enabled, role = Role.Switch) { onToggle() }.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.overlay_title), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(if (uiState.statuses[Permission.Overlay] == PermissionStatus.GRANTED)
                        R.string.overlay_hint else if (Build.VERSION.SDK_INT >= 30) R.string.overlay_picker else R.string.overlay_access), color = colors.onSurfaceVariant,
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
            AnimatedVisibility(uiState.statuses[Permission.Accessibility] == PermissionStatus.DENIED,
                enter = expandVertically(), exit = shrinkVertically()) {
                Column {
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = colors.outlineVariant)
                    Surface(onClick = { help = Permission.Accessibility }, color = colors.surfaceContainer) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(R.string.auto_paste), style = MaterialTheme.typography.titleMedium)
                                Text(stringResource(R.string.auto_paste_hint), color = colors.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = colors.primary)
                        }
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
