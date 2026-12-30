package dev.islando.app.data

import android.app.Notification
import android.media.AudioManager
import android.telephony.TelephonyManager

internal enum class PhoneState { RINGING, TALKING, IDLE }

/**
 * [callState] is null without the permission to read it. The audio mode alone cannot tell a silent
 * ring: Android sets MODE_RINGTONE only while it plays a ringtone.
 */
internal fun phoneState(callState: Int?, audioMode: Int): PhoneState = when (callState) {
    TelephonyManager.CALL_STATE_RINGING -> PhoneState.RINGING
    TelephonyManager.CALL_STATE_OFFHOOK -> PhoneState.TALKING
    TelephonyManager.CALL_STATE_IDLE -> PhoneState.IDLE
    else -> when {
        audioMode == AudioManager.MODE_RINGTONE -> PhoneState.RINGING
        isTalking(audioMode) -> PhoneState.TALKING
        else -> PhoneState.IDLE
    }
}

internal fun isTalking(audioMode: Int) =
    audioMode == AudioManager.MODE_IN_CALL || audioMode == AudioManager.MODE_IN_COMMUNICATION

/** A call that its app does not mark with Android's own style for calls. Only while someone is talking. */
internal fun isPlainCall(category: String?, channelId: String?, audioMode: Int): Boolean =
    isTalking(audioMode) &&
        (category == Notification.CATEGORY_CALL || channelId.orEmpty().contains("call", ignoreCase = true))

/** Only a button that says so may end a call: another one may be "Mute". */
internal fun isHangUpLabel(label: String): Boolean = label.trim().lowercase() in HANG_UP_LABELS

private val HANG_UP_LABELS = setOf("end", "end call", "hang up", "hangup", "leave", "leave call", "disconnect")
