package es.pile.core.ui.util

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat

data class NotificationPermissionState(
    val isGranted: Boolean,
    val shouldShowRationale: Boolean
)

/**
 * Checks if the notification permission is granted and whether the rationale should be shown.
 */
fun Context.checkNotificationPermissionState(): NotificationPermissionState {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        return NotificationPermissionState(isGranted = true, shouldShowRationale = false)
    }

    val isGranted = ContextCompat.checkSelfPermission(
        this,
        Manifest.permission.POST_NOTIFICATIONS
    ) == PackageManager.PERMISSION_GRANTED

    val shouldShowRationale = if (isGranted) {
        false
    } else {
        findActivity()?.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) == true
    }

    return NotificationPermissionState(isGranted, shouldShowRationale)
}

/**
 * Opens the system settings for this application's notifications.
 */
fun Context.openAppNotificationSettings() {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
    }
    startActivity(intent)
}
