package dev.islando.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

/**
 * Drives the pure state machine the way the service does: one timer at [nextDeadlineMs], which
 * sends [IslandEvent.Timeout]. Checks the documented invariants after every single step.
 */
class IslandHarness(var now: Long = 100_000L) {
    var model = IslandModel()
        private set
    val state: IslandUiState get() = model.uiState()

    fun send(event: IslandEvent): IslandHarness {
        model = reduce(model, event, now)
        checkInvariants(model, now)
        return this
    }

    fun act(action: IslandAction) = send(IslandEvent.UserAction(action))
    fun media(value: MediaSnapshot?) = send(IslandEvent.MediaChanged(value))
    fun notify(value: NotificationSnapshot) = send(IslandEvent.NotificationPosted(value))
    fun remove(key: String) = send(IslandEvent.NotificationRemoved(key))
    fun pulse(value: SystemPulse) = send(IslandEvent.PulseRaised(value))
    fun update(value: SystemPulse.BluetoothConnected) = send(IslandEvent.PulseUpdated(value))
    fun live(call: CallSnapshot? = null, timer: TimerSnapshot? = null, ongoing: OngoingSnapshot? = null) =
        send(IslandEvent.LiveChanged(listOfNotNull(call, timer, ongoing)))
    fun foreground(app: String?) = send(IslandEvent.ForegroundChanged(app))
    fun environment(value: IslandEnvironment) = send(IslandEvent.EnvironmentChanged(value))

    /** Lets time pass and fires every timer that falls due. */
    fun advance(ms: Long): IslandHarness {
        val end = now + ms
        while (true) {
            val deadline = model.nextDeadlineMs() ?: break
            if (deadline > end) break
            now = maxOf(now, deadline)
            send(IslandEvent.Timeout)
        }
        now = end
        return this
    }

    /** Lets time pass without firing timers, as when the main thread is busy. */
    fun stall(ms: Long): IslandHarness {
        now += ms
        return this
    }
}

fun checkInvariants(model: IslandModel, now: Long) {
    val context = "at $now: $model"
    if (model.expandedUntilMs != null) {
        val ids = model.live.map { it.id } + model.messages.map { MessageSnapshot.idFor(it.packageName) } +
            listOfNotNull(model.media?.id)
        assertTrue("expanded needs its activity $context", model.expandedId in ids)
        assertNull("expanded excludes transient $context", model.transient)
    }
    if (model.replyKey != null) {
        assertTrue("reply needs its open card $context", model.expandedUntilMs != null)
        assertTrue("reply needs its message $context", model.messages.any { it.key == model.replyKey && it.canReply })
    }
    assertEquals("queue without repeats $context", model.queue.distinct(), model.queue)
    assertTrue("removed is not in the queue $context", model.queue.none { it in model.removed })
    val pulse = model.transient as? IslandModel.Transient.Pulse
    if (pulse?.isExpanded == true) assertTrue("cannot expand $context", pulse.pulse.canExpand)
    if (model.pending != null) {
        val hasReasonToWait = model.expandedUntilMs != null || pulse?.isExpanded == true ||
            model.call?.isIncoming == true || model.uiState().let { it is IslandUiState.ExpandedLive && it.activity.opensItself } ||
            model.transient is IslandModel.Transient.Peek
        assertTrue("nothing to wait for $context", hasReasonToWait)
    }
    if (!model.environment.allowsIsland) {
        assertNull("hidden excludes expansion $context", model.expandedUntilMs)
        assertNull("hidden excludes transient $context", model.transient)
        assertNull("hidden excludes pending $context", model.pending)
        assertEquals("hidden wins $context", IslandUiState.Hidden, model.uiState())
    } else {
        assertTrue("shown when allowed $context", model.uiState() != IslandUiState.Hidden)
    }
    model.nextDeadlineMs()?.let { assertTrue("deadline $it not later $context", it > now) }
}

fun song(
    session: String = "s1",
    playing: Boolean = true,
    title: String = "Song",
    at: Long = 0,
    position: Long = 0,
    speed: Float = if (playing) 1f else 0f,
) = MediaSnapshot(
    sessionId = session,
    packageName = "player.$session",
    title = title,
    isPlaying = playing,
    durationMs = 200_000,
    playback = PlaybackPosition(position, at, speed),
)

fun note(key: String = "n1", title: String = "Alex", body: String = "Hello") =
    NotificationSnapshot(key = key, packageName = "chat.app", title = title, body = body)

fun call(incoming: Boolean = false, key: String = "0|phone.app|1|null|1") =
    CallSnapshot(key = key, name = "Alex", isIncoming = incoming, connectedAtMs = if (incoming) null else 0L)

fun timer(key: String = "0|clock.app|1|null|1", endsAt: Long = 900_000) =
    TimerSnapshot(key = key, endsAtMs = endsAt, totalMs = 60_000)

fun ongoing(kind: OngoingKind = OngoingKind.GENERAL, key: String = "0|maps.app|1|null|1") =
    OngoingSnapshot(key = key, kind = kind, title = "Route")

fun IslandHarness.live(vararg activities: NotifiedActivity) = send(IslandEvent.LiveChanged(activities.toList()))

/** The state without messages and things to bring back, for tests about anything else. */
val IslandHarness.bareState: IslandUiState
    get() {
        fun LiveActivity?.orNone() = this?.takeUnless { it is MessageSnapshot }
        return when (val state = state) {
            IslandUiState.Recallable -> IslandUiState.Idle
            is IslandUiState.CompactLive ->
                if (state.activity is MessageSnapshot) IslandUiState.Idle else state.copy(second = state.second.orNone())
            is IslandUiState.CompactMedia -> state.copy(second = state.second.orNone())
            is IslandUiState.ExpandedMedia -> state.copy(others = state.others.mapNotNull { it.orNone() })
            else -> state
        }
    }
