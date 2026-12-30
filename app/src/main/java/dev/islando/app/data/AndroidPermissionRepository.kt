package dev.islando.app.data

import android.Manifest
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.PowerManager
import android.provider.Settings
import dev.islando.app.core.PermissionRepository
import dev.islando.app.core.PermissionStatus
import dev.islando.app.service.IslandAccessibilityHost
import dev.islando.app.service.IslandNotificationListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AndroidPermissionRepository(context: Context) : PermissionRepository {

    private val context = context.applicationContext
    private val listener = ComponentName(this.context, IslandNotificationListener::class.java)
    private val notifications = this.context.getSystemService(NotificationManager::class.java)
    private val power = this.context.getSystemService(PowerManager::class.java)

    private val _status = MutableStateFlow(read())
    override val status: StateFlow<PermissionStatus> = _status.asStateFlow()

    override fun refresh() {
        _status.value = read()
    }

    private fun read() = PermissionStatus(
        overlay = Settings.canDrawOverlays(context),
        // Connected, not merely enabled: only a live service instance can carry the window.
        accessibilityHost = IslandAccessibilityHost.connected.value != null,
        notificationListener = notifications.isNotificationListenerAccessGranted(listener),
        postNotifications = isGranted(Manifest.permission.POST_NOTIFICATIONS),
        bluetoothConnect = isGranted(Manifest.permission.BLUETOOTH_CONNECT),
        endCalls = isGranted(Manifest.permission.ANSWER_PHONE_CALLS) &&
            isGranted(Manifest.permission.READ_PHONE_STATE),
        batteryUnrestricted = power.isIgnoringBatteryOptimizations(context.packageName),
    )

    private fun isGranted(permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
}
