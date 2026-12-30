package dev.islando.app.ui.settings

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import dev.islando.app.service.IslandNotificationListener

internal fun Context.openOverlayPage() =
    openFirst(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, packageUri()), appInfo())

internal fun Context.openListenerPage() = openFirst(
    Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
        Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
        ComponentName(this, IslandNotificationListener::class.java).flattenToString(),
    ),
    Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
    appInfo(),
)

internal fun Context.openOwnNotificationPage() = openFirst(
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
    appInfo(),
)

/** The page of one service is reserved for system apps, so this opens the list. */
internal fun Context.openAccessibilityPage() =
    openFirst(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS), appInfo())

/** Documented by Samsung for "Never sleeping apps"; other phones fall back to App info. */
internal fun Context.openNeverSleepingPage() = openFirst(
    Intent("com.samsung.android.sm.ACTION_OPEN_CHECKABLE_LISTACTIVITY").putExtra("activity_type", 2),
    appInfo(),
)

internal fun Context.openAppInfo() = openFirst(appInfo(), Intent(Settings.ACTION_SETTINGS))

private fun Context.appInfo() =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri())

private fun Context.packageUri() = Uri.fromParts("package", packageName, null)

private fun Context.openFirst(vararg pages: Intent) {
    for (page in pages) {
        try {
            startActivity(page)
            return
        } catch (_: ActivityNotFoundException) {
            // Try the next, more general page.
        } catch (_: SecurityException) {
            // The page exists but is not open to other apps.
        }
    }
}
