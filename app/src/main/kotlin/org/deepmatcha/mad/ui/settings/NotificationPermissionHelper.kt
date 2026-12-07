package org.deepmatcha.mad.ui.settings

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import org.deepmatcha.mad.backend.CanvasSchoolBackend
import org.deepmatcha.mad.backend.SchoolBackend
import org.deepmatcha.mad.contract.MadDependencies

private const val NotificationPrefsName = "moa_notification_prefs"
private const val KeyPostNotificationsRequested = "post_notifications_requested"

internal fun isNotificationPermissionRequired(): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

internal fun hasNotificationPermission(context: Context): Boolean {
    if (!isNotificationPermissionRequired()) return true
    return context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED
}

internal fun hasRequestedNotificationPermission(context: Context): Boolean =
    context.getSharedPreferences(NotificationPrefsName, Context.MODE_PRIVATE)
        .getBoolean(KeyPostNotificationsRequested, false)

internal fun markNotificationPermissionRequested(context: Context) {
    context.getSharedPreferences(NotificationPrefsName, Context.MODE_PRIVATE)
        .edit()
        .putBoolean(KeyPostNotificationsRequested, true)
        .apply()
}

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

internal fun shouldOpenNotificationSystemSettings(context: Context): Boolean {
    if (!isNotificationPermissionRequired()) return false
    if (hasNotificationPermission(context)) return false
    if (!hasRequestedNotificationPermission(context)) return false
    val activity = context.findActivity() ?: return true
    return !activity.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
}

internal fun openAppNotificationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }.onFailure {
        val fallback = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        ).apply {
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(fallback) }
    }
}

/**
 * Triggers backend notification rescheduling after permission status changes.
 * Only real backend implementations expose [refreshNotificationDelivery]; demo fixtures skip it.
 */
internal suspend fun refreshBackendNotificationDelivery(dependencies: MadDependencies) {
    when (dependencies) {
        is SchoolBackend -> dependencies.refreshNotificationDelivery()
        is CanvasSchoolBackend -> dependencies.refreshNotificationDelivery()
        else -> Unit
    }
}
