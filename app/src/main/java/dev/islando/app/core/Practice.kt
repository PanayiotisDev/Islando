package dev.islando.app.core

/** What the user tries next, on examples. */
enum class PracticeStep {
    /** Only to look at. */
    WELCOME,
    HOLD, NEXT, REMOVE, RESTORE, CALL,

    /** Nothing left to do. */
    END;

    val next: PracticeStep get() = entries.getOrElse(ordinal + 1) { END }

    companion object {
        val lessons = listOf(HOLD, NEXT, REMOVE, RESTORE, CALL)
    }
}

/** Shown on the island while practising. None of it belongs to a real notification or player. */
data class PracticeSamples(val song: MediaSnapshot, val timer: TimerSnapshot, val call: CallSnapshot)

/**
 * An island of its own with [samples] on it, shown in place of the real one. It goes through the same [reduce], so
 * it behaves the same, but nothing that is done here reaches an app.
 */
data class Practice(
    val samples: PracticeSamples,
    val step: PracticeStep,
    val island: IslandModel,
    /** The gesture of this step worked; its result stays to be seen for a while. */
    val doneAtMs: Long? = null,
    /** The result was seen; now the island says that it was right. */
    val showsTick: Boolean = false,
    /** The user tapped, which would open the app. */
    val hasTapped: Boolean = false,
) {
    val isDone: Boolean get() = doneAtMs != null

    companion object {
        /** Until the tick covers what the gesture did. */
        const val LOOK_MS = 800L
        const val RESULT_MS = 2_900L

        fun start(
            samples: PracticeSamples,
            step: PracticeStep,
            environment: IslandEnvironment,
            nowMs: Long,
        ): Practice {
            val empty = Practice(samples, step, IslandModel(environment))
            // A lesson needs what the one before it left behind.
            val before = PracticeStep.entries.filter { it < step }
            val ready = before.fold(empty) { it, passed -> it.entered(passed, nowMs) }.entered(step, nowMs)
            return if (step == PracticeStep.RESTORE) {
                ready.reduced(IslandAction.DismissLive(samples.timer.key), nowMs)
            } else {
                ready
            }
        }
    }
}

/** Only what the user does, the screen and the time count here; news from apps goes to the real island. */
fun Practice.on(event: IslandEvent, nowMs: Long): Practice = when (event) {
    is IslandEvent.UserAction -> withAction(event.action, nowMs)
    is IslandEvent.EnvironmentChanged -> reduced(event, nowMs)
    IslandEvent.Timeout -> when {
        doneAtMs == null -> reduced(event, nowMs)
        nowMs >= doneAtMs + Practice.RESULT_MS -> entered(step.next, nowMs)
        nowMs >= doneAtMs + Practice.LOOK_MS -> reduced(event, nowMs).copy(showsTick = true)
        else -> reduced(event, nowMs)
    }
    else -> this
}

fun Practice.nextDeadlineMs(): Long? {
    val wait = if (showsTick) Practice.RESULT_MS else Practice.LOOK_MS
    return listOfNotNull(island.nextDeadlineMs(), doneAtMs?.plus(wait)).minOrNull()
}

fun Practice.uiState(): IslandUiState {
    val state = island.uiState()
    return if (showsTick && state != IslandUiState.Hidden) IslandUiState.Succeeded else state
}

private fun Practice.withAction(action: IslandAction, nowMs: Long): Practice = when (action) {
    IslandAction.OpenMediaApp,
    is IslandAction.OpenLive -> copy(hasTapped = true)
    IslandAction.TogglePlayPause -> {
        val song = island.media
        copy(island = island.copy(media = song?.copy(isPlaying = !song.isPlaying, playback = song.playback.toggled(nowMs))))
            .reduced(action, nowMs)
    }
    IslandAction.Expand,
    IslandAction.ExpandSecond,
    is IslandAction.SwitchTo,
    IslandAction.Collapse,
    IslandAction.Interacted -> reduced(action, nowMs).doneIf(nowMs) { step == PracticeStep.HOLD && it.expandedUntilMs != null }
    IslandAction.Cycle -> only(PracticeStep.NEXT, action, nowMs)
    IslandAction.DismissMedia,
    is IslandAction.DismissLive -> only(PracticeStep.REMOVE, action, nowMs)
    IslandAction.Restore -> only(PracticeStep.RESTORE, action, nowMs)
    is IslandAction.Command -> withCommand(action.command, nowMs)
    else -> this
}

/** Other gestures wait for their turn: without the timer there would be no next one to show. */
private fun Practice.only(wanted: PracticeStep, action: IslandAction, nowMs: Long) =
    if (step == wanted && !isDone) reduced(action, nowMs).doneIf(nowMs) { true } else this

private fun Practice.withCommand(command: LiveCommand, nowMs: Long): Practice {
    if (step != PracticeStep.CALL) return this
    val answered = samples.call.copy(isIncoming = false, connectedAtMs = nowMs, canHangUp = true)
    val activities = if (command == LiveCommand.ANSWER) listOf(answered) else emptyList()
    return reduced(IslandEvent.LiveChanged(activities), nowMs).doneIf(nowMs) { true }
}

private fun Practice.entered(step: PracticeStep, nowMs: Long): Practice {
    val song = samples.song.copy(isPlaying = true, playback = PlaybackPosition(SONG_POSITION_MS, nowMs, 1f))
    val timer = samples.timer.copy(endsAtMs = nowMs + samples.timer.totalMs)
    val here = copy(step = step, doneAtMs = null, showsTick = false, hasTapped = false).reduced(IslandAction.Collapse, nowMs)
    return when (step) {
        PracticeStep.WELCOME,
        PracticeStep.HOLD -> here.reduced(IslandEvent.MediaChanged(song), nowMs)
        PracticeStep.NEXT ->
            here.reduced(IslandEvent.MediaChanged(song), nowMs).reduced(IslandEvent.LiveChanged(listOf(timer)), nowMs)
        PracticeStep.REMOVE,
        PracticeStep.RESTORE -> here
        PracticeStep.CALL ->
            here.reduced(IslandEvent.MediaChanged(null), nowMs)
                .reduced(IslandEvent.LiveChanged(listOf(samples.call)), nowMs)
        PracticeStep.END ->
            here.reduced(IslandEvent.MediaChanged(null), nowMs).reduced(IslandEvent.LiveChanged(emptyList()), nowMs)
    }
}

private const val SONG_POSITION_MS = 48_000L

private fun PlaybackPosition.toggled(nowMs: Long) = PlaybackPosition(at(nowMs), nowMs, if (speed == 0f) 1f else 0f)

private fun Practice.doneIf(nowMs: Long, isDone: (IslandModel) -> Boolean) =
    if (doneAtMs == null && isDone(island)) copy(doneAtMs = nowMs) else this

private fun Practice.reduced(action: IslandAction, nowMs: Long) = reduced(IslandEvent.UserAction(action), nowMs)

private fun Practice.reduced(event: IslandEvent, nowMs: Long) = copy(island = reduce(island, event, nowMs))
