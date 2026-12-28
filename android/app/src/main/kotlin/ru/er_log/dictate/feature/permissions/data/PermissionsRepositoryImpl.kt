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
import android.content.ComponentName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import ru.er_log.dictate.core.accessibility.PasteAccessibilityService
import ru.er_log.dictate.feature.permissions.domain.Permission
import ru.er_log.dictate.feature.permissions.domain.PermissionStatus
import ru.er_log.dictate.feature.permissions.domain.PermissionsRepository

public class PermissionsRepositoryImpl(private val context: Context) : PermissionsRepository {

    private val refreshes = MutableStateFlow(0L)

    override fun observe(): Flow<Map<Permission, PermissionStatus>> =
        combine(refreshes, PasteAccessibilityService.connected) { _, _ -> computeStatuses() }
            .distinctUntilChanged()
            .flowOn(Dispatchers.IO)

    override fun refresh() {
        refreshes.update { it + 1 }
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

    private fun accessibilityStatus() =
        if (accessibilityEnabled(context)) PermissionStatus.GRANTED else PermissionStatus.DENIED
}

// A configured service can still be waiting for Android to bind it after an update.
// Only the live service is allowed to insert text or start the overlay.
internal fun accessibilityEnabled(context: Context): Boolean {
    if (PasteAccessibilityService.connected.value) return true
    val service = ComponentName(context, PasteAccessibilityService::class.java)
    val configured = try {
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
    } catch (_: SecurityException) {
        null
    }
    if (configured != null) {
        return configured.splitToSequence(':').any { ComponentName.unflattenFromString(it) == service }
    }
    val manager = context.getSystemService(AccessibilityManager::class.java)
    return manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        .any { ComponentName.unflattenFromString(it.id) == service }
}
