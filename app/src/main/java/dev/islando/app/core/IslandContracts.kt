package dev.islando.app.core

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** Owns the [IslandModel]. Main thread only. Implemented in `service/`. */
interface IslandController {
    val uiState: StateFlow<IslandUiState>

    /** Null until the display has been measured. Includes the current calibration and host. */
    val geometry: StateFlow<IslandGeometry?>

    val motionStyle: StateFlow<MotionStyle>

    /** The host currently carrying the window, or null while the island is not running. */
    val activeHost: StateFlow<OverlayHostKind?>

    /** Non-null while examples are on the island instead of what is really going on. */
    val practice: StateFlow<Practice?>

    /** Null ends it. It also ends by itself when a real call or question needs the island. */
    fun practise(from: PracticeStep?)

    /** Puts an example on the island while nothing is going on, so that its look can be seen. */
    fun showSample(isShown: Boolean)

    /** Performs the side effect of [action] (transport control, open intent), then reduces it. */
    fun onAction(action: IslandAction)
}

/** How the island moves. The size and everything it does are the same in every style. */
enum class MotionStyle { ORIGINAL, ELASTIC }

@Immutable
data class IslandSettings(
    val enabled: Boolean = false,
    val calibration: CutoutCalibration = CutoutCalibration(),
    /** Packages whose notifications may peek. Empty means none: the user opts apps in. */
    val peekAllowlist: Set<String> = emptySet(),
    /** Packages whose lasting notifications count as activities even if they are not marked as such. */
    val activityApps: Set<String> = emptySet(),
    val motionStyle: MotionStyle = MotionStyle.ORIGINAL,
    /** The island in the colours, font and icons of the app's own screens instead of the plain ones. */
    val usesAppLook: Boolean = false,
    /** Chosen by the user. Null: white while the phone is in light mode, black in dark mode. */
    val islandColor: Int? = null,
    /** The first screens were finished or skipped. */
    val hasSeenGuide: Boolean = false,
)

/** Implemented in `data/` on DataStore. */
interface SettingsRepository {
    val settings: Flow<IslandSettings>
    suspend fun setEnabled(enabled: Boolean)
    suspend fun setCalibration(calibration: CutoutCalibration)
    suspend fun setPeekAllowed(packageName: String, allowed: Boolean)
    suspend fun setActivityAllowed(packageName: String, allowed: Boolean)
    suspend fun setMotionStyle(style: MotionStyle)
    suspend fun setAppLook(isUsed: Boolean)

    /** Null goes back to white and black. */
    suspend fun setIslandColor(argb: Int?)

    /** Leaves the first screens for good. */
    suspend fun setGuideSeen()
}

@Immutable
data class PermissionStatus(
    /** Display over other apps. */
    val overlay: Boolean = false,
    /** Opt-in: enabling the service in system settings is the consent, there is no second switch. */
    val accessibilityHost: Boolean = false,
    val notificationListener: Boolean = false,
    val postNotifications: Boolean = false,
    /** Optional: without it there are no Bluetooth pulses. */
    val bluetoothConnect: Boolean = false,
    val endCalls: Boolean = false,
    val batteryUnrestricted: Boolean = false,
) {
    /** The host to use, or null if the island cannot be shown at all. */
    val host: OverlayHostKind?
        get() = when {
            accessibilityHost -> OverlayHostKind.ACCESSIBILITY_OVERLAY
            overlay -> OverlayHostKind.APPLICATION_OVERLAY
            else -> null
        }

    val canRun: Boolean get() = host != null
}

/** Implemented in `data/`. */
interface PermissionRepository {
    val status: StateFlow<PermissionStatus>

    /** Call from `onResume` and when a service connects or disconnects. */
    fun refresh()
}

@Immutable
data class AppEntry(val packageName: String, val label: String, val icon: IslandImage?)

/** Launchable apps for the allowlist screen, sorted by label. Implemented in `data/`. */
interface AppCatalog {
    suspend fun launchableApps(): List<AppEntry>
}

/** Manual wiring; the `Application` class implements [AppGraphOwner]. */
interface AppGraph {
    val settings: SettingsRepository
    val permissions: PermissionRepository
    val apps: AppCatalog
    val controller: IslandController
}

interface AppGraphOwner {
    val graph: AppGraph
}
