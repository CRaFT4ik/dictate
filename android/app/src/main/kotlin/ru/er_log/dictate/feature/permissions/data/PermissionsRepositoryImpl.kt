package ru.er_log.dictate.feature.permissions.data

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.os.Build
import android.widget.Toast
import ru.er_log.dictate.R
import ru.er_log.dictate.core.diagnostics.Journal
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import ru.er_log.dictate.feature.permissions.domain.Permission
import ru.er_log.dictate.feature.permissions.domain.PermissionStatus
import ru.er_log.dictate.feature.permissions.domain.PermissionsRepository

public class PermissionsRepositoryImpl(private val context: Context) : PermissionsRepository {

    private val _state = MutableStateFlow(computeStatuses())

    override fun observe(): Flow<Map<Permission, PermissionStatus>> = _state.asStateFlow()

    override fun refresh() {
        _state.value = computeStatuses()
    }

    override fun openSettings(permission: Permission) {
        val intent = when (permission) {
            Permission.Microphone -> Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}")
            )
            Permission.Overlay -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply {
                // Android 11+ opens a picker for all apps, even when a package URI is supplied.
                if (Build.VERSION.SDK_INT < 30) data = Uri.fromParts("package", context.packageName, null)
            }
            Permission.Accessibility -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (e: RuntimeException) {
            Journal.event("Settings unavailable $permission", e)
            Toast.makeText(context, R.string.open_manually, Toast.LENGTH_LONG).show()
        }
    }

    private fun computeStatuses(): Map<Permission, PermissionStatus> = mapOf(
        Permission.Microphone to microphoneStatus(),
        Permission.Overlay to overlayStatus(),
        Permission.Accessibility to accessibilityStatus(),
    )

    private fun microphoneStatus(): PermissionStatus =
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
            PermissionStatus.GRANTED
        else
            PermissionStatus.DENIED

    private fun overlayStatus(): PermissionStatus =
        if (Settings.canDrawOverlays(context)) PermissionStatus.GRANTED else PermissionStatus.DENIED

    private fun accessibilityStatus(): PermissionStatus {
        val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        val service = android.content.ComponentName(context, ru.er_log.dictate.core.accessibility.PasteAccessibilityService::class.java)
        val enabled = am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .any { android.content.ComponentName.unflattenFromString(it.id) == service }
        return if (enabled) PermissionStatus.GRANTED else PermissionStatus.DENIED
    }
}
