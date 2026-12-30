package dev.islando.app.core

import androidx.compose.runtime.Immutable

/** Everything the island renderer needs. Exactly one state is shown at a time. */
@Immutable
sealed interface IslandUiState {
    /** Nothing is drawn: locked, screen off, landscape or fullscreen. */
    data object Hidden : IslandUiState

    /** Black pill resting on the camera cutout. */
    data object Idle : IslandUiState

    /** Looks like [Idle], but a swipe to the right brings something back. */
    data object Recallable : IslandUiState

    /** [second] sits in its own small circle beside the pill. */
    data class CompactMedia(val media: MediaSnapshot, val second: LiveActivity? = null) : IslandUiState

    /** While [others] go on, they keep the pill and the card hangs below it. */
    data class ExpandedMedia(
        val media: MediaSnapshot,
        val others: List<LiveActivity> = emptyList(),
    ) : IslandUiState

    /** Anything but media. */
    data class CompactLive(val activity: LiveActivity, val second: LiveActivity? = null) : IslandUiState
    data class ExpandedLive(
        val activity: LiveActivity,
        val others: List<LiveActivity> = emptyList(),
        /** Only on a message, while the user writes. */
        val reply: ReplyForm? = null,
    ) : IslandUiState
    data class NotificationPeek(val notification: NotificationSnapshot) : IslandUiState

    /** Beside the camera at pill height; [isExpanded] is the larger version, opened by holding. */
    data class EventPulse(
        val pulse: SystemPulse,
        val isExpanded: Boolean = false,
    ) : IslandUiState

    /** A circle and a tick, as after Face ID. Only while practising: the gesture worked. */
    data object Succeeded : IslandUiState
}

@Immutable
data class ReplyForm(
    /** Attempts that the app did not take. */
    val failures: Int = 0,
)

/** The island has the keyboard. */
val IslandUiState.isReplying: Boolean
    get() = (this as? IslandUiState.ExpandedLive)?.reply != null

/** Whether the island reacts to touches in this state. */
val IslandUiState.isTouchable: Boolean
    get() = when (this) {
        is IslandUiState.CompactMedia,
        is IslandUiState.ExpandedMedia,
        is IslandUiState.CompactLive,
        is IslandUiState.ExpandedLive,
        IslandUiState.Recallable,
        is IslandUiState.NotificationPeek -> true
        is IslandUiState.EventPulse -> pulse.canExpand
        IslandUiState.Succeeded,
        IslandUiState.Hidden,
        IslandUiState.Idle -> false
    }

/** Large, and closed again by an upward swipe. */
val IslandUiState.isOpened: Boolean
    get() = this is IslandUiState.ExpandedMedia ||
        this is IslandUiState.ExpandedLive ||
        (this is IslandUiState.EventPulse && isExpanded)

/**
 * A ringing call or a question opened by itself, so a touch elsewhere is not about it. While replying, every key of
 * the keyboard is such a touch.
 */
val IslandUiState.closesOnOutsideTouch: Boolean
    get() = isOpened && !isReplying && !(this is IslandUiState.ExpandedLive && activity.waitsForAnswer)

private val LiveActivity.waitsForAnswer: Boolean
    get() = opensItself && (this as? OngoingSnapshot)?.question?.needsAnswer != false

/** A ringing call or an open question, which nothing may keep from the user. */
val IslandUiState.needsUser: Boolean
    get() = this is IslandUiState.ExpandedLive && activity.opensItself

/** Shows its card without being asked. */
val LiveActivity.opensItself: Boolean
    get() = (this as? CallSnapshot)?.isIncoming == true || (this as? OngoingSnapshot)?.question != null

val IslandUiState.second: LiveActivity?
    get() = when (this) {
        is IslandUiState.CompactMedia -> second
        is IslandUiState.CompactLive -> second
        else -> others.getOrNull(1)
    }

val IslandUiState.isIdle: Boolean
    get() = this == IslandUiState.Idle || this == IslandUiState.Recallable

/** What goes on besides the open card. */
val IslandUiState.others: List<LiveActivity>
    get() = when (this) {
        is IslandUiState.ExpandedMedia -> others
        is IslandUiState.ExpandedLive -> others
        else -> emptyList()
    }

/** What the island at the camera shows: this state, or the pill above a lowered card. */
val IslandUiState.atCamera: IslandUiState
    get() = others.firstOrNull()?.let { compactState(it, others.getOrNull(1)) } ?: this

fun compactState(first: LiveActivity, second: LiveActivity?): IslandUiState =
    if (first is MediaSnapshot) IslandUiState.CompactMedia(first, second) else IslandUiState.CompactLive(first, second)
