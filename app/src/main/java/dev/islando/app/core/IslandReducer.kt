package dev.islando.app.core

object IslandTimings {
    const val PEEK_MS = 5_000L

    /** Upper bound for a banner whose notification keeps being updated in place. */
    const val PEEK_MAX_MS = 10_000L

    /** During a burst, a banner stays at least this long before the newest one replaces it. */
    const val PEEK_MIN_DWELL_MS = 1_500L

    /** A waiting banner older than this is no longer news. */
    const val PENDING_TTL_MS = 8_000L
    const val PULSE_MS = 2_000L
    const val SHORT_PULSE_MS = 1_300L

    /** For pulses with a value to read: battery levels and devices. */
    const val LONG_PULSE_MS = 3_200L
    const val EXPANDED_PULSE_MS = 5_000L
    const val EXPANDED_IDLE_MS = 10_000L

    /** While writing. The island must not keep the keyboard for ever. */
    const val REPLY_IDLE_MS = 60_000L
    const val PAUSED_LINGER_MS = 8_000L
}

/**
 * State of the island. Times are `SystemClock.elapsedRealtime()` milliseconds.
 *
 * Invariants after every [reduce]: while expanded the activity [expandedId] exists and there is no
 * [transient]; while the environment hides the island there is no expansion, transient or pending banner.
 */
data class IslandModel(
    val environment: IslandEnvironment = IslandEnvironment(),
    val media: MediaSnapshot? = null,
    /** Compact media is shown until this time; null means not shown. [FOREVER] while playing. */
    val mediaVisibleUntilMs: Long? = null,
    /** From notifications: call, timers, recordings, routes. */
    val live: List<NotifiedActivity> = emptyList(),

    /** The user made the ringing call small. */
    val callMinimized: Boolean = false,

    /** The question whose card is closed. */
    val closedQuestion: ClosedQuestion? = null,
    /** Unread and announced by a banner, the oldest first. */
    val messages: List<NotificationSnapshot> = emptyList(),

    /** Ids of what the island may show, the one in the pill first. A swipe on the circle turns it. */
    val queue: List<String> = emptyList(),

    /** Ids of what was swiped away or has timed out but still exists, the latest last. */
    val removed: List<String> = emptyList(),
    val foregroundApp: String? = null,

    /** Non-null while expanded. */
    val expandedUntilMs: Long? = null,
    val expandedId: String? = null,

    /** Notification that is being answered. Stays the same when others arrive from that app. */
    val replyKey: String? = null,
    val replyFailures: Int = 0,
    val transient: Transient? = null,
    /** Single slot: in a burst only the newest notification waits. */
    val pending: PendingPeek? = null,
) {
    val call: CallSnapshot? get() = live.firstNotNullOfOrNull { it as? CallSnapshot }

    sealed interface Transient {
        val untilMs: Long

        data class Peek(
            val notification: NotificationSnapshot,
            val shownAtMs: Long,
            override val untilMs: Long,
        ) : Transient

        data class Pulse(
            val pulse: SystemPulse,
            override val untilMs: Long,
            val isExpanded: Boolean = false,
        ) : Transient
    }

    /** Answered: over. Otherwise the user only made it small. */
    data class ClosedQuestion(val id: Long, val isAnswered: Boolean)

    data class PendingPeek(val notification: NotificationSnapshot, val expiresAtMs: Long)

    companion object {
        const val FOREVER = Long.MAX_VALUE
    }
}

/** A call that shows its large card without being asked. */
private val IslandModel.isRinging: Boolean get() = call?.isIncoming == true && !callMinimized

/** Waits for an answer and is not made small. Writing a message is not interrupted. */
private val IslandModel.openQuestion: OngoingSnapshot?
    get() = live.firstNotNullOfOrNull { activity ->
        (activity as? OngoingSnapshot)?.takeIf { it.question != null && it.question.id != closedQuestion?.id }
    }?.takeIf { replyKey == null && it.id !in removed }

/** Outranks everything the user opened. */
private val IslandModel.isInterrupted: Boolean get() = isRinging || openQuestion != null

/** Everything there is, the most important first. That order counts only for what starts together. */
private fun IslandModel.existing(): List<LiveActivity> =
    (live.map(::withoutAnswered) + listOfNotNull(media) + messageActivities()).sortedBy {
        when (it) {
            is CallSnapshot -> 0
            is OngoingSnapshot -> if (it.isRecording || it.kind == OngoingKind.ASSISTANT) 1 else 4
            is MediaSnapshot -> 2
            is TimerSnapshot -> 3
            is MessageSnapshot -> 5
        }
    }

private fun IslandModel.withoutAnswered(activity: NotifiedActivity): NotifiedActivity {
    val question = (activity as? OngoingSnapshot)?.question ?: return activity
    val isOver = closedQuestion?.isAnswered == true && closedQuestion.id == question.id
    return if (isOver) activity.copy(question = null) else activity
}

private fun IslandModel.messageActivities() =
    messages.groupBy { it.packageName }.values.map { MessageSnapshot(it.last(), it.size) }

/** Its own app is open, so the island does not repeat it. */
private fun IslandModel.isInFront(activity: LiveActivity) =
    activity.packageName == foregroundApp && (activity as? OngoingSnapshot)?.opensApp != false

/** What the island shows, in the order of the queue. */
private fun IslandModel.activities(): List<LiveActivity> {
    val byId = existing().associateBy { it.id }
    return queue.mapNotNull(byId::get).filterNot(::isInFront)
}

/**
 * Whether the pill, the circle or the open card belongs to the notification [key]. Something short, such as
 * a banner, may cover it for a moment. A question has to be open to be read.
 */
fun IslandModel.holds(key: String): Boolean {
    if (!environment.allowsIsland) return false
    val held = activities().take(2) + listOfNotNull(existing().find { expandedUntilMs != null && it.id == expandedId })
    val activity = held.firstOrNull { it is OngoingSnapshot && it.key == key } as OngoingSnapshot? ?: return false
    return activity.question?.needsAnswer != true || (openQuestion?.key == key && !isRinging)
}

private fun IslandModel.restorable(): LiveActivity? {
    if (removed.isEmpty()) return null
    val byId = existing().associateBy { it.id }
    return removed.asReversed().firstNotNullOfOrNull { id -> byId[id]?.takeUnless(::isInFront) }
}

/**
 * Keeps the queue to what exists and is not removed. What starts goes to the front and pushes the
 * rest back; messages and downloads, which come by themselves, wait behind the first.
 */
private fun IslandModel.settled(nowMs: Long): IslandModel {
    val existing = existing()
    val ids = existing.mapTo(HashSet()) { it.id }
    val gone = removed.filter { it in ids }
    val replying = replyKey.takeIf { key ->
        expandedUntilMs != null &&
            messages.any { it.key == key && it.canReply && MessageSnapshot.idFor(it.packageName) == expandedId }
    }
    val shown = existing.filter {
        it.id !in gone && (it !is MediaSnapshot || mediaVisibleUntilMs != null)
    }
    val kept = queue.filter { id -> shown.any { it.id == id } }
    val (behind, started) = shown.filter { it.id !in queue }.partition {
        it is MessageSnapshot || (it as? OngoingSnapshot)?.kind == OngoingKind.TRANSFER
    }
    val front = started.map { it.id } + kept
    return copy(
        queue = front.take(1) + behind.map { it.id } + front.drop(1),
        removed = gone,
        expandedUntilMs = expandedUntilMs.takeIf { expandedId in ids }?.let {
            // The time for writing ends with it.
            if (replying != replyKey) minOf(it, nowMs + IslandTimings.EXPANDED_IDLE_MS) else it
        },
        replyKey = replying,
        replyFailures = if (replying != null) replyFailures else 0,
    ).withQuestionFirst()
}

/** However it came to be open: nothing lies over it, and its activity keeps the pill afterwards. */
private fun IslandModel.withQuestionFirst(): IslandModel {
    val id = openQuestion?.id ?: return this
    return copy(queue = listOf(id) + (queue - id), expandedUntilMs = null, transient = null)
}

/** Hidden > ringing call > question > expanded > NotificationPeek > EventPulse > compact > Idle. */
fun IslandModel.uiState(): IslandUiState {
    if (!environment.allowsIsland) return IslandUiState.Hidden
    call?.takeIf { isRinging }?.let { return IslandUiState.ExpandedLive(it) }
    openQuestion?.let { return IslandUiState.ExpandedLive(it) }
    if (expandedUntilMs != null) {
        existing().find { it.id == expandedId }?.let { open ->
            val others = activities().filter { it.id != open.id }.take(2)
            val answered = messages.find { it.key == replyKey }
            return when {
                open is MediaSnapshot -> IslandUiState.ExpandedMedia(open, others)
                open is MessageSnapshot && answered != null ->
                    IslandUiState.ExpandedLive(open.copy(latest = answered), others, ReplyForm(replyFailures))
                else -> IslandUiState.ExpandedLive(open, others)
            }
        }
    }
    when (val current = transient) {
        is IslandModel.Transient.Peek -> return IslandUiState.NotificationPeek(current.notification)
        is IslandModel.Transient.Pulse -> return IslandUiState.EventPulse(current.pulse, current.isExpanded)
        null -> Unit
    }
    val activities = activities()
    val first = activities.firstOrNull()
    return when {
        first != null -> compactState(first, activities.getOrNull(1))
        restorable() != null -> IslandUiState.Recallable
        else -> IslandUiState.Idle
    }
}

/**
 * Pure transition function. Expired timers are applied before [event], so a late timeout can never
 * change the outcome of the event that overtook it.
 */
fun reduce(model: IslandModel, event: IslandEvent, nowMs: Long): IslandModel =
    model.expire(nowMs).handle(event, nowMs).settled(nowMs).promotePending(nowMs)

/** When to send [IslandEvent.Timeout] next, or null if nothing is running. Always later than the last reduce. */
fun IslandModel.nextDeadlineMs(): Long? {
    val peek = transient as? IslandModel.Transient.Peek
    return listOfNotNull(
        mediaVisibleUntilMs.takeIf { it != IslandModel.FOREVER },
        expandedUntilMs,
        transient?.untilMs,
        pending?.expiresAtMs,
        if (pending != null && peek != null) peek.shownAtMs + IslandTimings.PEEK_MIN_DWELL_MS else null,
    ).minOrNull()
}

private fun IslandModel.expire(nowMs: Long) = copy(
    removed = if ((mediaVisibleUntilMs ?: nowMs + 1) <= nowMs) removed - MediaSnapshot.ID + MediaSnapshot.ID else removed,
    mediaVisibleUntilMs = mediaVisibleUntilMs?.takeIf { it > nowMs },
    expandedUntilMs = expandedUntilMs?.takeIf { it > nowMs },
    transient = transient?.takeIf { it.untilMs > nowMs },
    pending = pending?.takeIf { it.expiresAtMs > nowMs },
)

private fun IslandModel.handle(event: IslandEvent, nowMs: Long): IslandModel = when (event) {
    is IslandEvent.MediaChanged -> withMedia(event.media, nowMs)
    is IslandEvent.LiveChanged -> withLive(event)
    is IslandEvent.ForegroundChanged -> copy(
        foregroundApp = event.packageName,
        expandedUntilMs = expandedUntilMs.takeUnless {
            event.packageName != foregroundApp &&
                existing().find { it.id == expandedId }?.packageName == event.packageName
        },
    )
    is IslandEvent.NotificationPosted -> withNotification(event.notification, nowMs)
    is IslandEvent.NotificationRemoved -> copy(
        transient = transient.takeUnless {
            it is IslandModel.Transient.Peek && it.notification.key == event.key
        },
        pending = pending.takeUnless { it?.notification?.key == event.key },
        messages = messages.filter { it.key != event.key },
    ).let { if (event.isPlayer) it.withoutPlayer(event.key) else it }
    is IslandEvent.ReplyHandled -> withReplyHandled(event, nowMs)
    IslandEvent.NotificationsLost -> copy(live = emptyList(), messages = emptyList())
    is IslandEvent.PulseRaised -> withPulse(event.pulse, nowMs)
    is IslandEvent.PulseUpdated -> withUpdatedPulse(event.pulse)
    is IslandEvent.EnvironmentChanged ->
        if (event.environment.allowsIsland) {
            copy(environment = event.environment)
        } else {
            copy(
                environment = event.environment,
                expandedUntilMs = null,
                transient = null,
                pending = null,
            )
        }
    is IslandEvent.UserAction -> withAction(event.action, nowMs)
    IslandEvent.Timeout -> this
}

/** A player that was swiped off the island and then closed in the shade has nothing left to bring back. */
private fun IslandModel.withoutPlayer(key: String): IslandModel {
    val isGone = MediaSnapshot.ID in removed && media?.packageName == key.split('|').getOrNull(1)
    return if (isGone) copy(removed = removed - MediaSnapshot.ID, mediaVisibleUntilMs = null) else this
}

private fun IslandModel.withMedia(new: MediaSnapshot?, nowMs: Long): IslandModel {
    if (new == null) {
        return copy(
            media = null,
            mediaVisibleUntilMs = null,
        )
    }
    val old = media?.takeIf { it.sessionId == new.sessionId }
    val started = new.isPlaying && old?.isPlaying != true
    return copy(
        media = if (old != null && old.predicts(new)) old else new,
        mediaVisibleUntilMs = when {
            new.isPlaying -> IslandModel.FOREVER
            old == null -> null // A session first seen paused is not live activity.
            old.isPlaying -> nowMs + IslandTimings.PAUSED_LINGER_MS
            else -> mediaVisibleUntilMs
        },
        removed = if (old == null || started) removed - MediaSnapshot.ID else removed,
    )
}

private fun IslandModel.withLive(new: IslandEvent.LiveChanged): IslandModel {
    val newCall = new.activities.firstNotNullOfOrNull { it as? CallSnapshot }
    val sameRing = newCall?.isIncoming == true && call?.isIncoming == true &&
        newCall.key == call?.key
    val startsRinging = newCall?.isIncoming == true && !sameRing
    val questions = new.activities.mapNotNull { (it as? OngoingSnapshot)?.question?.id }
    return copy(
        live = new.activities,
        callMinimized = callMinimized && sameRing,
        closedQuestion = closedQuestion?.takeIf { it.id in questions },
        expandedUntilMs = expandedUntilMs.takeUnless { startsRinging },
        transient = transient.takeUnless { startsRinging },
    )
}

private fun IslandModel.withNotification(new: NotificationSnapshot, nowMs: Long): IslandModel {
    if (!environment.allowsIsland) return this
    return copy(
        messages = (messages.filter { it.key != new.key } + new).takeLast(MAX_MESSAGES),
        removed = removed - MessageSnapshot.idFor(new.packageName),
    ).withBanner(new, nowMs)
}

private fun IslandModel.withReplyHandled(event: IslandEvent.ReplyHandled, nowMs: Long): IslandModel {
    if (event.key != replyKey) return this
    if (!event.isTaken) return copy(replyFailures = replyFailures + 1)
    val icon = messages.find { it.key == event.key }?.icon
    return copy(
        messages = messages.filter { it.key != event.key },
        expandedUntilMs = null,
        transient = IslandModel.Transient.Pulse(SystemPulse.TransferDone(icon), nowMs + IslandTimings.PULSE_MS),
    )
}

private const val MAX_MESSAGES = 30

private fun IslandModel.withBanner(new: NotificationSnapshot, nowMs: Long): IslandModel {
    val current = transient
    if (current is IslandModel.Transient.Peek && current.notification.key == new.key) {
        val until = minOf(
            nowMs + IslandTimings.PEEK_MS,
            current.shownAtMs + IslandTimings.PEEK_MAX_MS,
        )
        return copy(transient = current.copy(notification = new, untilMs = until))
    }
    return copy(pending = IslandModel.PendingPeek(new, nowMs + IslandTimings.PENDING_TTL_MS))
}

private fun IslandModel.withPulse(pulse: SystemPulse, nowMs: Long): IslandModel {
    val busy = !environment.allowsIsland || expandedUntilMs != null || isInterrupted ||
        transient is IslandModel.Transient.Peek
    // Unlocking is the least of all news.
    val isMinor = pulse == SystemPulse.Unlocked && !uiState().isIdle
    if (busy || isMinor) return this
    return copy(transient = IslandModel.Transient.Pulse(pulse, nowMs + pulse.durationMs()))
}

private fun SystemPulse.durationMs() = when (this) {
    is SystemPulse.ChargingStarted,
    is SystemPulse.BatteryLow,
    is SystemPulse.BluetoothConnected -> IslandTimings.LONG_PULSE_MS
    is SystemPulse.RingerVolume,
    SystemPulse.Unlocked -> IslandTimings.SHORT_PULSE_MS
    else -> IslandTimings.PULSE_MS
}

private fun IslandModel.withUpdatedPulse(pulse: SystemPulse.BluetoothConnected): IslandModel {
    val current = transient as? IslandModel.Transient.Pulse ?: return this
    val shown = current.pulse as? SystemPulse.BluetoothConnected ?: return this
    if (shown.deviceName != pulse.deviceName) return this
    return copy(transient = current.copy(pulse = pulse))
}

private fun IslandModel.withAction(action: IslandAction, nowMs: Long): IslandModel = when (action) {
    IslandAction.Expand -> expanded(nowMs)
    IslandAction.ExpandSecond -> uiState().second?.let { expandedTo(it, nowMs) } ?: this
    is IslandAction.SwitchTo ->
        activities().find { expandedUntilMs != null && it.id == action.id }?.let { expandedTo(it, nowMs) } ?: this
    IslandAction.Cycle -> cycled(nowMs)
    IslandAction.Restore -> restored()
    IslandAction.OpenShade -> this
    IslandAction.Collapse -> collapsed(nowMs)
    IslandAction.OpenMediaApp,
    is IslandAction.OpenLive -> copy(expandedUntilMs = null)
    is IslandAction.DismissLive ->
        existing().find { (it as? NotifiedActivity)?.key == action.key }?.let { without(it.id) } ?: this
    IslandAction.DismissMedia -> if (media != null) without(MediaSnapshot.ID) else this
    IslandAction.StartReply -> {
        val message = (uiState() as? IslandUiState.ExpandedLive)?.activity as? MessageSnapshot
        if (message == null || !message.latest.canReply) {
            this
        } else {
            copy(replyKey = message.latest.key, expandedUntilMs = nowMs + IslandTimings.REPLY_IDLE_MS)
        }
    }
    IslandAction.StopReply -> if (replyKey == null) {
        this
    } else {
        copy(replyKey = null, expandedUntilMs = nowMs + IslandTimings.EXPANDED_IDLE_MS)
    }
    is IslandAction.AnswerQuestion ->
        if (openQuestion?.question?.id == action.questionId) {
            copy(closedQuestion = IslandModel.ClosedQuestion(action.questionId, isAnswered = true))
        } else {
            this
        }
    is IslandAction.SendReply,
    IslandAction.Interacted,
    IslandAction.TogglePlayPause,
    IslandAction.SkipPrevious,
    IslandAction.SkipNext,
    is IslandAction.Command,
    is IslandAction.PressButton,
    is IslandAction.SeekTo ->
        copy(
            expandedUntilMs = expandedUntilMs?.let {
                nowMs + if (replyKey != null) IslandTimings.REPLY_IDLE_MS else IslandTimings.EXPANDED_IDLE_MS
            },
        )
    IslandAction.OpenPeek -> copy(transient = transient.takeUnless { it is IslandModel.Transient.Peek })
    IslandAction.DismissPeek -> {
        val peek = transient as? IslandModel.Transient.Peek
        if (peek == null) this else copy(transient = null).without(MessageSnapshot.idFor(peek.notification.packageName))
    }
}

private fun IslandModel.without(id: String) = copy(
    removed = removed - id + id,
    expandedUntilMs = expandedUntilMs.takeUnless { expandedId == id },
)

/** An open card turns with the queue. */
private fun IslandModel.cycled(nowMs: Long): IslandModel {
    val shown = activities()
    if (shown.size < 2) return this
    val first = shown.first().id
    val turned = copy(queue = queue - first + first)
    return if (expandedUntilMs == null) turned else turned.expandedTo(shown[1], nowMs)
}

private fun IslandModel.restored(): IslandModel {
    val activity = restorable() ?: return this
    return copy(
        removed = removed - activity.id,
        queue = listOf(activity.id) + (queue - activity.id),
        // Asked for, so it stays although it is paused.
        mediaVisibleUntilMs = if (activity is MediaSnapshot) IslandModel.FOREVER else mediaVisibleUntilMs,
    )
}


private fun IslandModel.expanded(nowMs: Long): IslandModel {
    val pulse = transient as? IslandModel.Transient.Pulse
    return when (val state = uiState()) {
        is IslandUiState.CompactMedia -> expandedTo(state.media, nowMs)
        is IslandUiState.CompactLive -> expandedTo(state.activity, nowMs)
        is IslandUiState.EventPulse ->
            if (pulse == null || pulse.isExpanded || !pulse.pulse.canExpand) {
                this
            } else {
                copy(
                    transient = pulse.copy(
                        isExpanded = true,
                        untilMs = nowMs + IslandTimings.EXPANDED_PULSE_MS,
                    ),
                )
            }
        is IslandUiState.NotificationPeek ->
            messageActivities().find { it.packageName == state.notification.packageName }
                ?.let { copy(transient = null).expandedTo(it, nowMs) } ?: this
        else -> this
    }
}

private fun IslandModel.expandedTo(activity: LiveActivity, nowMs: Long): IslandModel {
    if (activity is CallSnapshot && activity.isIncoming) return copy(callMinimized = false)
    if (activity is OngoingSnapshot && activity.question != null) {
        return copy(closedQuestion = null, expandedUntilMs = null)
    }
    return copy(
        expandedId = activity.id,
        // What was open last takes the pill when the card closes.
        queue = if (activity.id in queue) listOf(activity.id) + (queue - activity.id) else queue,
        expandedUntilMs = nowMs + IslandTimings.EXPANDED_IDLE_MS,
    )
}

/** A device pulse shrinks to its small version first, media to the compact pill. */
private fun IslandModel.collapsed(nowMs: Long): IslandModel {
    if (isRinging) return copy(callMinimized = true)
    openQuestion?.question?.let {
        return copy(closedQuestion = IslandModel.ClosedQuestion(it.id, isAnswered = !it.needsAnswer))
    }
    val pulse = transient as? IslandModel.Transient.Pulse
    if (pulse == null || !pulse.isExpanded) return copy(expandedUntilMs = null)
    return copy(
        transient = pulse.copy(isExpanded = false, untilMs = nowMs + IslandTimings.PULSE_MS),
    )
}

/** Shows the waiting banner as soon as nothing outranks it. */
private fun IslandModel.promotePending(nowMs: Long): IslandModel {
    val next = pending ?: return this
    if (!environment.allowsIsland || expandedUntilMs != null || isInterrupted) return this
    val current = transient
    val dwelling = current is IslandModel.Transient.Peek &&
        nowMs < current.shownAtMs + IslandTimings.PEEK_MIN_DWELL_MS
    val isInUse = current is IslandModel.Transient.Pulse && current.isExpanded
    if (dwelling || isInUse) return this
    return copy(
        transient = IslandModel.Transient.Peek(next.notification, nowMs, nowMs + IslandTimings.PEEK_MS),
        pending = null,
    )
}
