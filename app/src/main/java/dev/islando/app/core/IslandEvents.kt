package dev.islando.app.core

/** User intents, sent by the UI (or by the overlay window for outside taps). */
sealed interface IslandAction {
    /** Touch and hold. */
    data object Expand : IslandAction
    data object Collapse : IslandAction

    /** Hides compact media until playback is started again, another session takes over or [Restore]. */
    data object DismissMedia : IslandAction

    /** Keeps the expanded card open; send on scrub start and scrub end. */
    data object Interacted : IslandAction
    data object TogglePlayPause : IslandAction
    data object SkipPrevious : IslandAction
    data object SkipNext : IslandAction
    data class SeekTo(val positionMs: Long) : IslandAction
    data object OpenMediaApp : IslandAction

    /** Touch and hold on the small circle. */
    data object ExpandSecond : IslandAction

    /** Opens the card of the activity with this id in place of the open one. */
    data class SwitchTo(val id: String) : IslandAction

    /** The next in the queue comes to the front, the first goes to its end. */
    data object Cycle : IslandAction

    /** Brings back what was removed last, if it is still going on or still among the notifications. */
    data object Restore : IslandAction

    /** The island lies over the middle of the status bar, where the shade is pulled down as well. */
    data object OpenShade : IslandAction

    /** Opens the app of the activity with this notification key. */
    data class OpenLive(val key: String) : IslandAction
    data class Command(val key: String, val command: LiveCommand) : IslandAction
    data class AnswerQuestion(val key: String, val questionId: Long, val isYes: Boolean) : IslandAction
    data class PressButton(val key: String, val button: LiveButton) : IslandAction

    /** Hides this activity until its notification has gone or [Restore]. */
    data class DismissLive(val key: String) : IslandAction

    /** Turns the open message card into a small reply form, or back. */
    data object StartReply : IslandAction
    data object StopReply : IslandAction

    /** Answered by [IslandEvent.ReplyHandled]. */
    data class SendReply(val key: String, val text: String) : IslandAction
    data object OpenPeek : IslandAction

    /** Dismisses the banner only; the notification stays in the shade. */
    data object DismissPeek : IslandAction
}

/** Buttons of a call or timer; each is one of the actions of its notification. */
enum class LiveCommand { ANSWER, DECLINE, HANG_UP, TOGGLE_TIMER, CANCEL_TIMER }

/** All inputs of the state machine. */
sealed interface IslandEvent {
    /** The preferred media session changed; null when there is none. */
    data class MediaChanged(val media: MediaSnapshot?) : IslandEvent

    /** Everything that is going on according to the notifications. */
    data class LiveChanged(val activities: List<NotifiedActivity>) : IslandEvent

    /** Null if unknown. */
    data class ForegroundChanged(val packageName: String?) : IslandEvent

    /** Already filtered (allowlist, noise, privacy) and deduplicated by the platform side. */
    data class NotificationPosted(val notification: NotificationSnapshot) : IslandEvent
    data class NotificationRemoved(val key: String, val isPlayer: Boolean = false) : IslandEvent

    /** Whether the app of the notification took the reply. */
    data class ReplyHandled(val key: String, val isTaken: Boolean) : IslandEvent

    /** Nothing is known about the notifications any more. */
    data object NotificationsLost : IslandEvent
    data class PulseRaised(val pulse: SystemPulse) : IslandEvent

    /** More is known about a connected device. Ignored unless its pulse is still showing. */
    data class PulseUpdated(val pulse: SystemPulse.BluetoothConnected) : IslandEvent
    data class EnvironmentChanged(val environment: IslandEnvironment) : IslandEvent
    data class UserAction(val action: IslandAction) : IslandEvent

    /** The time returned by [nextDeadlineMs] has been reached. */
    data object Timeout : IslandEvent
}
