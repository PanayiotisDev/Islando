package dev.islando.app.core

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import kotlin.math.abs

/**
 * A decoded, already downscaled image. Equality is by [key] only, so comparing two UI states never
 * touches pixels. The producer must change [key] whenever the pixels change. [bitmap] is nullable
 * only so that JVM tests need no graphics stack.
 */
@Immutable
class IslandImage(
    val key: String,
    val bitmap: ImageBitmap?,
    /** Only a shape, to be drawn in one colour. */
    val isGlyph: Boolean = false,
) {
    override fun equals(other: Any?) = other is IslandImage && other.key == key
    override fun hashCode() = key.hashCode()
    override fun toString() = "IslandImage($key)"
}

/** Playback position as an anchor point; the UI derives the current value instead of being ticked. */
@Immutable
data class PlaybackPosition(
    val positionMs: Long = 0,
    /** `SystemClock.elapsedRealtime()` at which [positionMs] was valid. */
    val updatedAtMs: Long = 0,
    /** 0 whenever the position is not advancing (paused, buffering). */
    val speed: Float = 0f,
) {
    /** [durationMs] <= 0 means unknown, in which case there is no upper clamp. */
    fun at(nowMs: Long, durationMs: Long = 0): Long {
        val elapsed = (nowMs - updatedAtMs).coerceAtLeast(0)
        val raw = positionMs + (elapsed * speed).toLong()
        return raw.coerceIn(0, if (durationMs > 0) durationMs else Long.MAX_VALUE)
    }
}

/** Something that goes on for a while. It stays beside the camera, and opens when held. */
@Immutable
sealed interface LiveActivity {
    /** App it belongs to. While that app is open the island does not repeat it. */
    val packageName: String

    /** Its place in the queue belongs to this. */
    val id: String
}

/** Activities that come from a notification. */
@Immutable
sealed interface NotifiedActivity : LiveActivity {
    /** `StatusBarNotification.getKey()`: user|package|id|tag|uid. */
    val key: String
    override val packageName: String get() = key.split('|').getOrElse(1) { "" }
    override val id: String get() = key
}

@Immutable
data class MediaSnapshot(
    /** Stable for the lifetime of one media session. */
    val sessionId: String,
    override val packageName: String,
    val title: String,
    val artist: String = "",
    val art: IslandImage? = null,
    /** True also while buffering or skipping, so that track changes do not look like a pause. */
    val isPlaying: Boolean = false,
    val durationMs: Long = 0,
    val playback: PlaybackPosition = PlaybackPosition(),
    val canPlayPause: Boolean = true,
    val canSkipPrevious: Boolean = false,
    val canSkipNext: Boolean = false,
    val canSeek: Boolean = false,
    /** Lively colour taken from [art], readable on black; null without art. */
    val accentArgb: Int? = null,
) : LiveActivity {
    /** There is one player at a time. */
    override val id: String get() = ID

    /**
     * True if [newer] differs from this only by a position that this snapshot already predicts.
     * Filters players that re-publish their playback state every second.
     */
    fun predicts(newer: MediaSnapshot): Boolean {
        if (playback.speed != newer.playback.speed) return false
        if (copy(playback = newer.playback) != newer) return false
        val drift = abs(playback.at(newer.playback.updatedAtMs) - newer.playback.positionMs)
        return if (playback.speed == 0f) drift == 0L else drift < MAX_DRIFT_MS
    }

    companion object {
        const val ID = "media"
        private const val MAX_DRIFT_MS = 1_000L
    }
}

@Immutable
data class CallSnapshot(
    override val key: String,
    val name: String,
    val photo: IslandImage? = null,
    /** Ringing, and the notification offers to answer. */
    val isIncoming: Boolean = false,
    /** `SystemClock.elapsedRealtime()`; null if unknown. */
    val connectedAtMs: Long? = null,
    val canHangUp: Boolean = false,
) : NotifiedActivity

@Immutable
data class TimerSnapshot(
    override val key: String,
    val label: String = "",
    /** `SystemClock.elapsedRealtime()` at which it rings; while paused only [pausedRemainingMs] counts. */
    val endsAtMs: Long = 0,
    val pausedRemainingMs: Long? = null,
    val totalMs: Long = 0,
    val canToggle: Boolean = false,
    val canCancel: Boolean = false,
) : NotifiedActivity {
    val isRunning: Boolean get() = pausedRemainingMs == null

    fun remainingAt(nowMs: Long): Long = pausedRemainingMs ?: (endsAtMs - nowMs).coerceAtLeast(0)
}

/** [ASSISTANT]: Mimic, another app of the author, works in the app that is open. */
enum class OngoingKind {
    VOICE_RECORDING, SCREEN_RECORDING, STOPWATCH, TORCH, TRANSFER, GENERAL, ASSISTANT,

    /** Any lasting notification of an app that the user chose. */
    PLAIN,
}

/** A button of the notification; [index] and [label] identify it when it is pressed. */
@Immutable
data class LiveButton(val index: Int, val label: String, val icon: IslandImage? = null) {
    companion object {
        /** Stands for touching the notification itself. */
        const val STOP = -1

        /** The island turns the light off itself. */
        const val TORCH_OFF = -2
    }
}

/** What the assistant does: a task, hearing the user, or watching what it is taught. */
enum class AssistantPhase { WORKING, LISTENING, TEACHING }

/** What the assistant wants to know before it goes on, such as "Press “Send” in WhatsApp?". */
@Immutable
data class LiveQuestion(
    val id: Long,
    val text: String,
    /** False: only something to read, which the assistant also says aloud. */
    val needsAnswer: Boolean = true,
) {
    /** Estimate: more than two lines beside the stop button. */
    val isLong: Boolean get() = text.length > 50
}

/** Anything else that an app reports as going on: a recording, a route, a delivery, a download. */
@Immutable
data class OngoingSnapshot(
    override val key: String,
    val kind: OngoingKind,
    val title: String = "",
    val text: String = "",
    /** A few characters for the pill, such as "200 m". */
    val shortText: String = "",
    val icon: IslandImage? = null,
    /** `SystemClock.elapsedRealtime()` from which the time counts up. */
    val startedAtMs: Long? = null,
    val pausedElapsedMs: Long? = null,
    /** 0 to 1. */
    val progress: Float? = null,
    val buttons: List<LiveButton> = emptyList(),
    val question: LiveQuestion? = null,
    val phase: AssistantPhase = AssistantPhase.WORKING,
) : NotifiedActivity {
    val isRecording: Boolean
        get() = kind == OngoingKind.VOICE_RECORDING || kind == OngoingKind.SCREEN_RECORDING

    /**
     * A screen recorder has no window to go to; touching its notification ends the recording. The
     * assistant would be torn out of its work by a window of its own.
     */
    val opensApp: Boolean get() = kind != OngoingKind.SCREEN_RECORDING && kind != OngoingKind.ASSISTANT
    /** Several buttons with words, in a row of their own. */
    val hasControls: Boolean get() = kind == OngoingKind.ASSISTANT && buttons.size > 1
    val hasTime: Boolean get() = startedAtMs != null || pausedElapsedMs != null

    fun elapsedAt(nowMs: Long): Long =
        pausedElapsedMs ?: (nowMs - (startedAtMs ?: nowMs)).coerceAtLeast(0)
}

@Immutable
data class NotificationSnapshot(
    /** `StatusBarNotification.getKey()`. The platform side resolves the content intent from it. */
    val key: String,
    val packageName: String,
    val title: String,
    val body: String = "",
    val icon: IslandImage? = null,
    /** The app takes an answer from the notification itself. */
    val canReply: Boolean = false,
) {
    /** Estimate: such a text needs a second line on the banner. */
    val hasLongBody: Boolean get() = body.length > LONG_BODY_CHARS

    private companion object {
        const val LONG_BODY_CHARS = 36
    }
}

/** The unread messages of one app, once their banner has gone. */
@Immutable
data class MessageSnapshot(val latest: NotificationSnapshot, val count: Int = 1) : NotifiedActivity {
    override val key: String get() = latest.key
    override val packageName: String get() = latest.packageName
    override val id: String get() = idFor(packageName)

    /** The same estimate for its card, where the reply button takes some of the width. */
    val hasLongBody: Boolean
        get() = if (latest.canReply) latest.body.length > LONG_BODY_CHARS else latest.hasLongBody

    companion object {
        private const val LONG_BODY_CHARS = 25
        fun idFor(packageName: String) = "message:$packageName"
    }
}

@Immutable
sealed interface SystemPulse {
    data class ChargingStarted(val levelPercent: Int) : SystemPulse
    data class BatteryLow(val levelPercent: Int) : SystemPulse
    data class BluetoothConnected(
        val deviceName: String,
        /** Usually unknown at first; follows as [IslandEvent.PulseUpdated]. */
        val batteryPercent: Int? = null,
        val kind: DeviceKind = DeviceKind.HEADPHONES,
    ) : SystemPulse
    data class BluetoothDisconnected(
        val deviceName: String,
        val kind: DeviceKind = DeviceKind.HEADPHONES,
    ) : SystemPulse
    data class RingerChanged(val mode: RingerMode) : SystemPulse
    data class DoNotDisturbChanged(val isOn: Boolean) : SystemPulse
    data class FlashlightChanged(val isOn: Boolean) : SystemPulse
    data class HotspotChanged(val isOn: Boolean) : SystemPulse

    /** 0 to 1. */
    data class RingerVolume(val level: Float) : SystemPulse
    data object Unlocked : SystemPulse
    /** [icon] is null for a recording. */
    data class TransferDone(val icon: IslandImage?) : SystemPulse
}

enum class DeviceKind { HEADPHONES, SPEAKER, WATCH }

enum class RingerMode { RING, VIBRATE, SILENT }

/** Only these have more to show when held. */
val SystemPulse.canExpand: Boolean get() = this is SystemPulse.BluetoothConnected

/** What the platform knows about the screen. The default is the only combination that shows the island. */
data class IslandEnvironment(
    val interactive: Boolean = true,
    val locked: Boolean = false,
    val landscape: Boolean = false,
    /** Status bar hidden by the foreground app. */
    val immersive: Boolean = false,
) {
    val allowsIsland: Boolean get() = interactive && !locked && !landscape && !immersive
}
