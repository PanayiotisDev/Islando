package dev.islando.app.core

/** What the phone is, as far as it matters for the place and the behaviour of the island. */
data class DeviceFacts(
    val appVersion: String,
    val phone: String,
    val androidVersion: String,
    val androidBuild: String,
)

/**
 * Everything a report contains besides what the user writes. It ends up in public, so it never holds the name of
 * an app, a message or anything else that the island shows.
 */
fun problemReport(
    device: DeviceFacts,
    settings: IslandSettings,
    status: PermissionStatus,
    geometry: IslandGeometry?,
): String = buildString {
    fun line(name: String, value: Any?) = appendLine("$name: $value")
    line("Islando", device.appVersion)
    line("Phone", device.phone)
    line("Android", "${device.androidVersion} (${device.androidBuild})")
    if (geometry != null) with(geometry) {
        line("Screen", "$screenWidthPx px wide, density $density, status bar $statusBarHeightPx px")
        line("Camera", cutout?.run { "$left, $top to $right, $bottom" } ?: "none reported")
    }
    line("Moved by", with(settings.calibration) { "$offsetXPx, $offsetYPx, size $widthDeltaPx, $heightDeltaPx" })
    line("On", settings.enabled.word)
    line("Animation", settings.motionStyle.name.lowercase())
    line("Matches the app", settings.usesAppLook.word)
    line("Display over other apps", status.overlay.word)
    line("Notification access", status.notificationListener.word)
    line("Full touch", status.accessibilityHost.word)
    line("Phone calls", status.endCalls.word)
    append("Unrestricted battery: ${status.batteryUnrestricted.word}")
}

private val Boolean.word get() = if (this) "yes" else "no"
