package dev.islando.app.service

import android.app.KeyguardManager
import android.app.NotificationManager
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.camera2.CameraManager
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.view.Display
import dev.islando.app.core.DeviceKind
import dev.islando.app.core.IslandEvent
import dev.islando.app.core.RingerMode
import dev.islando.app.core.SystemPulse
import dev.islando.app.data.RingerSlide
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Screen, lock, battery, sound mode, flashlight and Bluetooth events. */
internal class SystemEventReceiver(
    private val context: Context,
    private val controller: IslandControllerImpl,
    private val scope: CoroutineScope,
) : BroadcastReceiver() {

    private val keyguard = context.getSystemService(KeyguardManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private val battery = context.getSystemService(BatteryManager::class.java)
    private val displays = context.getSystemService(DisplayManager::class.java)
    private val audio = context.getSystemService(AudioManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val cameras = context.getSystemService(CameraManager::class.java)
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY) sync()
        }
    }
    private val torchCallback = object : CameraManager.TorchCallback() {
        /** By camera, because several cameras may report the same light. */
        private val torches = HashMap<String, Boolean>()

        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            val wasOn = true in torches.values
            val isInitial = torches.put(cameraId, enabled) == null
            val isOn = true in torches.values
            if (!isInitial && isOn != wasOn) pulse(SystemPulse.FlashlightChanged(isOn))
        }

        /** A camera app took the light over, which is not worth a message. */
        override fun onTorchModeUnavailable(cameraId: String) {
            torches[cameraId] = false
        }
    }
    private val lastBluetoothEvents = HashMap<String, Long>()
    private var unlockCheck: Job? = null
    private val slide = RingerSlide()
    private var soundCheck: Job? = null
    private var ringerMode = readRingerMode()
    private var isDndOn = readDnd() ?: false

    fun register() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_BATTERY_LOW)
            addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
            addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(ACTION_BLUETOOTH_BATTERY)
            addAction(ACTION_VOLUME)
            addAction(ACTION_HOTSPOT)
        }
        // Exported because the Bluetooth stack does not run as the system user. All of these are
        // protected broadcasts, so other apps cannot send them.
        context.registerReceiver(this, filter, Context.RECEIVER_EXPORTED)
        cameras.registerTorchCallback(context.mainExecutor, torchCallback)
        // SCREEN_OFF came up to two seconds late on the S24, long enough to see the island above the
        // always-on display. Older versions cannot filter, and would report every refresh rate change.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            displays.registerDisplayListener(
                context.mainExecutor,
                DisplayManager.EVENT_TYPE_DISPLAY_STATE,
                displayListener,
            )
        }
    }

    /** Reads the actual state every time, because the broadcasts may be out of date on arrival. */
    fun sync() {
        unlockCheck?.cancel()
        val isOn = displays.getDisplay(Display.DEFAULT_DISPLAY)?.state == Display.STATE_ON
        val interactive = isOn && power.isInteractive
        val locked = keyguard.isKeyguardLocked
        controller.updateEnvironment { copy(interactive = interactive, locked = locked) }
    }

    fun unregister() {
        context.unregisterReceiver(this)
        displays.unregisterDisplayListener(displayListener)
        cameras.unregisterTorchCallback(torchCallback)
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_SCREEN_OFF, Intent.ACTION_SCREEN_ON -> sync()
            Intent.ACTION_USER_PRESENT -> onUserPresent()
            Intent.ACTION_POWER_CONNECTED -> pulse(SystemPulse.ChargingStarted(batteryLevel()))
            Intent.ACTION_BATTERY_LOW -> pulse(SystemPulse.BatteryLow(batteryLevel()))
            AudioManager.RINGER_MODE_CHANGED_ACTION,
            NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED -> onSoundModeChanged()
            BluetoothDevice.ACTION_ACL_CONNECTED,
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> onBluetoothLink(intent)
            ACTION_BLUETOOTH_BATTERY -> onBluetoothBattery(intent)
            ACTION_VOLUME -> onVolume(intent)
            ACTION_HOTSPOT -> if (!isInitialStickyBroadcast) onHotspot(intent)
        }
    }

    private fun batteryLevel() = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)

    /** The keyguard may still report itself while it animates away, and no later broadcast follows. */
    private fun onUserPresent() {
        unlockCheck?.cancel()
        unlockCheck = scope.launch {
            repeat(UNLOCK_CHECKS) {
                val locked = keyguard.isKeyguardLocked
                controller.updateEnvironment { copy(locked = locked) }
                if (!locked) {
                    pulse(SystemPulse.Unlocked)
                    return@launch
                }
                delay(UNLOCK_CHECK_INTERVAL_MS)
            }
        }
    }

    /**
     * Do not disturb may change the ringer mode as well, and the two broadcasts come in any order. So
     * wait for both, then compare the actual state. That also ignores the initial sticky broadcast.
     */
    private fun onSoundModeChanged() {
        soundCheck?.cancel()
        soundCheck = scope.launch {
            delay(SOUND_SETTLE_MS)
            val newMode = readRingerMode()
            val newDnd = readDnd() ?: isDndOn
            val change = when {
                newDnd != isDndOn -> SystemPulse.DoNotDisturbChanged(newDnd)
                newMode != ringerMode -> slide.onMode(newMode, SystemClock.elapsedRealtime())
                else -> null
            }
            ringerMode = newMode
            isDndOn = newDnd
            change?.let(::pulse)
        }
    }

    private fun onVolume(intent: Intent) {
        if (intent.getIntExtra(EXTRA_STREAM, -1) != AudioManager.STREAM_RING) return
        val new = intent.getIntExtra(EXTRA_VOLUME, 0)
        val old = intent.getIntExtra(EXTRA_OLD_VOLUME, 0)
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_RING)
        slide.onVolume(old, new, max, readRingerMode(), SystemClock.elapsedRealtime())?.let(::pulse)
    }

    private fun onHotspot(intent: Intent) {
        when (intent.getIntExtra(EXTRA_HOTSPOT_STATE, -1)) {
            HOTSPOT_ON -> pulse(SystemPulse.HotspotChanged(true))
            HOTSPOT_OFF -> pulse(SystemPulse.HotspotChanged(false))
        }
    }

    private fun readRingerMode() = when (audio.ringerMode) {
        AudioManager.RINGER_MODE_SILENT -> RingerMode.SILENT
        AudioManager.RINGER_MODE_VIBRATE -> RingerMode.VIBRATE
        else -> RingerMode.RING
    }

    /** Null if the system does not know. */
    private fun readDnd(): Boolean? = when (notifications.currentInterruptionFilter) {
        NotificationManager.INTERRUPTION_FILTER_UNKNOWN -> null
        NotificationManager.INTERRUPTION_FILTER_ALL -> false
        else -> true
    }

    private fun onBluetoothLink(intent: Intent) {
        val device = intent.bluetoothDevice() ?: return
        val connected = device.toPulse() ?: return

        // Dual-mode devices report each of their links separately.
        val event = "${intent.action}/${device.address}"
        val now = SystemClock.elapsedRealtime()
        val previous = lastBluetoothEvents.put(event, now)
        if (previous != null && now - previous < BLUETOOTH_REPEAT_MS) return
        pulse(
            if (intent.action == BluetoothDevice.ACTION_ACL_CONNECTED) {
                connected.copy(batteryPercent = device.knownBatteryLevel())
            } else {
                SystemPulse.BluetoothDisconnected(connected.deviceName, connected.kind)
            },
        )
    }

    /** Usually arrives a moment after the connection. */
    private fun onBluetoothBattery(intent: Intent) {
        val level = intent.getIntExtra(EXTRA_BLUETOOTH_BATTERY, -1).takeIf { it in 0..100 } ?: return
        val pulse = intent.bluetoothDevice()?.toPulse() ?: return
        controller.dispatch(IslandEvent.PulseUpdated(pulse.copy(batteryPercent = level)))
    }

    private fun Intent.bluetoothDevice(): BluetoothDevice? =
        getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)

    /** Null unless this is a paired audio device or wearable. */
    private fun BluetoothDevice.toPulse(): SystemPulse.BluetoothConnected? = try {
        val name = alias
        val kind = bluetoothClass?.toDeviceKind()
        if (kind == null || name.isNullOrBlank() || bondState != BluetoothDevice.BOND_BONDED) {
            null
        } else {
            SystemPulse.BluetoothConnected(deviceName = name, kind = kind)
        }
    } catch (_: SecurityException) {
        null // BLUETOOTH_CONNECT was revoked.
    }

    private fun BluetoothClass.toDeviceKind(): DeviceKind? = when (majorDeviceClass) {
        BluetoothClass.Device.Major.WEARABLE -> DeviceKind.WATCH
        BluetoothClass.Device.Major.AUDIO_VIDEO -> when (deviceClass) {
            BluetoothClass.Device.AUDIO_VIDEO_LOUDSPEAKER,
            BluetoothClass.Device.AUDIO_VIDEO_PORTABLE_AUDIO,
            BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO,
            BluetoothClass.Device.AUDIO_VIDEO_HIFI_AUDIO,
            BluetoothClass.Device.AUDIO_VIDEO_VIDEO_DISPLAY_AND_LOUDSPEAKER -> DeviceKind.SPEAKER
            else -> DeviceKind.HEADPHONES
        }
        else -> null
    }

    /**
     * For a device that already had a link, whose level is therefore not broadcast again. The method
     * is no public API, but tagged `sdk` (unrestricted) in the hidden API list of Android 16.
     */
    private fun BluetoothDevice.knownBatteryLevel(): Int? = try {
        val level = BluetoothDevice::class.java.getMethod("getBatteryLevel").invoke(this) as? Int
        level?.takeIf { it in 0..100 }
    } catch (_: Exception) {
        null // Not every manufacturer has to keep it.
    }

    private fun pulse(pulse: SystemPulse) = controller.dispatch(IslandEvent.PulseRaised(pulse))

    private companion object {
        const val UNLOCK_CHECKS = 5
        const val UNLOCK_CHECK_INTERVAL_MS = 200L
        const val BLUETOOTH_REPEAT_MS = 3_000L
        const val SOUND_SETTLE_MS = 250L

        /** `BluetoothDevice.ACTION_BATTERY_LEVEL_CHANGED` and its extra, which are system API. */
        const val ACTION_BLUETOOTH_BATTERY = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"
        const val EXTRA_BLUETOOTH_BATTERY = "android.bluetooth.device.extra.BATTERY_LEVEL"

        /** `AudioManager.VOLUME_CHANGED_ACTION` and `WifiManager.WIFI_AP_STATE_CHANGED_ACTION`, hidden too. */
        const val ACTION_VOLUME = "android.media.VOLUME_CHANGED_ACTION"
        const val EXTRA_STREAM = "android.media.EXTRA_VOLUME_STREAM_TYPE"
        const val EXTRA_VOLUME = "android.media.EXTRA_VOLUME_STREAM_VALUE"
        const val EXTRA_OLD_VOLUME = "android.media.EXTRA_PREV_VOLUME_STREAM_VALUE"
        const val ACTION_HOTSPOT = "android.net.wifi.WIFI_AP_STATE_CHANGED"
        const val EXTRA_HOTSPOT_STATE = "wifi_state"
        const val HOTSPOT_OFF = 11
        const val HOTSPOT_ON = 13
    }
}
