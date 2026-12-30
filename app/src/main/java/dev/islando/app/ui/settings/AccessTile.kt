package dev.islando.app.ui.settings

import android.Manifest
import android.content.Context
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.islando.app.R
import dev.islando.app.core.PermissionStatus
import dev.islando.app.ui.family.Family
import dev.islando.app.ui.family.FamilyFoldTile
import dev.islando.app.ui.family.FamilySpace
import dev.islando.app.ui.family.FamilyType
import dev.islando.app.ui.family.QuietAction

/** What the island cannot do without, in the order to ask for it. */
internal enum class Missing(val title: Int, val text: Int, val button: Int, val open: (Context) -> Unit) {
    Overlay(R.string.ui_overlay_title, R.string.ui_overlay_text, R.string.ui_allow_overlay, Context::openOverlayPage),
    Listener(R.string.ui_listener_title, R.string.ui_listener_text, R.string.ui_allow_listener, Context::openListenerPage),
}

internal fun PermissionStatus.missing(): List<Missing> = listOfNotNull(
    Missing.Overlay.takeIf { !canRun },
    Missing.Listener.takeIf { !notificationListener },
)

internal fun PermissionStatus.firstMissing(): Missing? = missing().firstOrNull()

@Composable
internal fun AccessTile(status: PermissionStatus, isOpen: Boolean, onOpen: (Boolean) -> Unit) {
    val missing = status.firstMissing()
    // Without the one that Android does not let us read.
    val known = with(status) {
        listOf(
            overlay, notificationListener, accessibilityHost, bluetoothConnect,
            endCalls, postNotifications, batteryUnrestricted,
        )
    }
    FamilyFoldTile(
        icon = R.drawable.ic_line_shield,
        title = stringResource(R.string.ui_section_access),
        detail = if (missing == null) {
            stringResource(R.string.ui_access_count, known.count { it }, known.size)
        } else {
            stringResource(R.string.ui_access_missing, stringResource(missing.title))
        },
        detailColor = if (missing == null) Family.colors.textMuted else Family.colors.warning,
        isOpen = isOpen,
        onOpen = onOpen,
    ) { AccessRows(status) }
}

@Composable
private fun AccessRows(status: PermissionStatus) {
    val context = LocalContext.current
    val requestNotifications =
        rememberPermissionRequest(Manifest.permission.POST_NOTIFICATIONS, context::openOwnNotificationPage)
    val requestBluetooth =
        rememberPermissionRequest(Manifest.permission.BLUETOOTH_CONNECT, context::openAppInfo)
    val requestEndCalls =
        rememberPermissionRequest(
            Manifest.permission.ANSWER_PHONE_CALLS, context::openAppInfo,
            // Of the same group: whoever allowed the first gets no new question.
            also = Manifest.permission.READ_PHONE_STATE,
        )

    AccessRow(
        R.string.ui_overlay_title, R.string.ui_overlay_text,
        // The accessibility host replaces this permission.
        if (status.overlay || status.accessibilityHost) Access.of(status.overlay) else Access.Needed,
        context::openOverlayPage,
    )
    AccessRow(
        R.string.ui_listener_title, R.string.ui_listener_text,
        if (status.notificationListener) Access.On else Access.Needed,
        context::openListenerPage,
    )
    AccessRow(
        R.string.ui_touch_title, R.string.ui_touch_text,
        Access.of(status.accessibilityHost),
        context::openAccessibilityPage,
    )
    if (!status.notificationListener || !status.accessibilityHost) {
        Hint(R.string.ui_restricted_text, R.string.ui_restricted_button, context::openAppInfo)
    }
    AccessRow(
        R.string.ui_bluetooth_title, R.string.ui_bluetooth_text,
        Access.of(status.bluetoothConnect),
        if (status.bluetoothConnect) context::openAppInfo else requestBluetooth,
    )
    AccessRow(
        R.string.ui_end_calls_title, R.string.ui_end_calls_text,
        Access.of(status.endCalls),
        if (status.endCalls) context::openAppInfo else requestEndCalls,
    )
    AccessRow(
        R.string.ui_post_title, R.string.ui_post_text,
        Access.of(status.postNotifications),
        if (status.postNotifications) context::openOwnNotificationPage else requestNotifications,
    )
    AccessRow(
        R.string.ui_battery_title, R.string.ui_battery_text,
        if (status.batteryUnrestricted) Access.On else Access.Off,
        context::openAppInfo,
    )
    AccessRow(
        R.string.ui_sleeping_title, R.string.ui_sleeping_text,
        Access.Unknown,
        context::openNeverSleepingPage,
    )
}

private enum class Access(val label: Int?) {
    On(R.string.ui_status_on),
    Needed(R.string.ui_status_needed),
    Optional(R.string.ui_status_optional),
    Off(R.string.ui_status_off),

    /** Android offers no way to read it. */
    Unknown(null);

    companion object {
        fun of(granted: Boolean) = if (granted) On else Optional
    }
}

@Composable
private fun AccessRow(title: Int, text: Int, access: Access, onClick: () -> Unit) {
    val c = Family.colors
    val name = stringResource(title)
    val isRequest = access == Access.Needed || access == Access.Optional
    val action = stringResource(if (isRequest) R.string.ui_button_allow else R.string.ui_button_open)
    HorizontalDivider(color = c.line)
    Column(Modifier.padding(top = 6.dp, bottom = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(name, style = FamilyType.label, color = c.text)
                access.label?.let {
                    val color = when (access) {
                        Access.On -> c.text
                        Access.Needed -> c.warning
                        else -> c.textMuted
                    }
                    Text(stringResource(it), style = FamilyType.small, color = color)
                }
            }
            QuietAction(action, "$action: $name", onClick)
        }
        Text(stringResource(text), style = FamilyType.small, color = c.textMuted)
    }
}

@Composable
private fun Hint(text: Int, button: Int, onClick: () -> Unit) {
    HorizontalDivider(color = Family.colors.line)
    Row(
        Modifier.fillMaxWidth().padding(vertical = FamilySpace.control),
        horizontalArrangement = Arrangement.spacedBy(FamilySpace.control),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(text),
            Modifier.weight(1f),
            style = FamilyType.small,
            color = Family.colors.textMuted,
        )
        QuietAction(stringResource(button), onClick = onClick)
    }
}

/**
 * Asks for a runtime permission. Android answers without a dialog once the user has refused for
 * good; it offers no explanation before or after in that case, and [onBlocked] opens the settings.
 */
@Composable
private fun rememberPermissionRequest(
    permission: String,
    onBlocked: () -> Unit,
    also: String? = null,
): () -> Unit {
    val activity = LocalActivity.current
    var couldExplain by remember { mutableStateOf(false) }
    fun canExplain() = activity?.shouldShowRequestPermissionRationale(permission) == true
    val launcher = rememberLauncherForActivityResult(RequestMultiplePermissions()) { granted ->
        if (false in granted.values && !couldExplain && !canExplain()) onBlocked()
    }
    return {
        couldExplain = canExplain()
        launcher.launch(listOfNotNull(permission, also).toTypedArray())
    }
}
