package dev.islando.app.core

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PracticeTest {
    private val samples = PracticeSamples(
        song = MediaSnapshot("practice", "practice", "Song", durationMs = 192_000),
        timer = TimerSnapshot("0|practice|timer", totalMs = 1_500_000, canToggle = true),
        call = CallSnapshot("0|practice|call", "Example", isIncoming = true),
    )
    private var now = 100_000L
    private var practice = start(PracticeStep.WELCOME)
    private val state get() = practice.island.uiState()

    private fun start(step: PracticeStep) = Practice.start(samples, step, IslandEnvironment(), now)

    private fun act(action: IslandAction) {
        practice = practice.on(IslandEvent.UserAction(action), now)
    }

    private fun showResult() {
        assertTrue(practice.isDone)
        now += Practice.RESULT_MS
        practice = practice.on(IslandEvent.Timeout, now)
    }

    @Test
    fun `the whole lesson, from holding to the call`() {
        assertTrue(state is IslandUiState.CompactMedia)

        practice = start(PracticeStep.HOLD)
        act(IslandAction.Expand)
        assertTrue(state is IslandUiState.ExpandedMedia)
        showResult()

        assertEquals(PracticeStep.NEXT, practice.step)
        assertTrue((state as IslandUiState.CompactLive).activity is TimerSnapshot)
        act(IslandAction.Cycle)
        assertTrue(state is IslandUiState.CompactMedia)
        showResult()

        assertEquals(PracticeStep.REMOVE, practice.step)
        act(IslandAction.DismissMedia)
        assertNull(state.second)
        showResult()

        assertEquals(PracticeStep.RESTORE, practice.step)
        act(IslandAction.Restore)
        assertTrue(state is IslandUiState.CompactMedia && state.second != null)
        showResult()

        assertEquals(PracticeStep.CALL, practice.step)
        assertTrue((state as IslandUiState.ExpandedLive).activity is CallSnapshot)
        act(IslandAction.Command(samples.call.key, LiveCommand.ANSWER))
        assertFalse(((state as IslandUiState.CompactLive).activity as CallSnapshot).isIncoming)
        showResult()

        assertEquals(PracticeStep.END, practice.step)
        assertEquals(IslandUiState.Idle, state)
        assertNull(practice.nextDeadlineMs())
    }

    @Test
    fun `the result is seen first, then the tick, then the next lesson`() {
        practice = start(PracticeStep.HOLD)
        act(IslandAction.Expand)
        val doneAt = now
        assertTrue(practice.uiState() is IslandUiState.ExpandedMedia)

        now = practice.nextDeadlineMs()!!
        assertEquals(doneAt + Practice.LOOK_MS, now)
        practice = practice.on(IslandEvent.Timeout, now)
        assertEquals(IslandUiState.Succeeded, practice.uiState())
        assertFalse(practice.uiState().isTouchable)

        now = practice.nextDeadlineMs()!!
        assertEquals(doneAt + Practice.RESULT_MS, now)
        practice = practice.on(IslandEvent.Timeout, now)
        assertEquals(PracticeStep.NEXT, practice.step)
        assertTrue(practice.uiState() is IslandUiState.CompactLive)
    }

    @Test
    fun `no tick while the screen is off`() {
        practice = start(PracticeStep.HOLD)
        act(IslandAction.Expand)
        now += Practice.LOOK_MS
        practice = practice.on(IslandEvent.Timeout, now)
        practice = practice.on(IslandEvent.EnvironmentChanged(IslandEnvironment(interactive = false)), now)
        assertEquals(IslandUiState.Hidden, practice.uiState())
    }

    @Test
    fun `declining ends the call`() {
        practice = start(PracticeStep.CALL)
        act(IslandAction.Command(samples.call.key, LiveCommand.DECLINE))
        assertTrue(practice.isDone)
        assertEquals(IslandUiState.Idle, state)
    }

    @Test
    fun `every lesson can be started on its own`() {
        val gestures = mapOf(
            PracticeStep.HOLD to IslandAction.Expand,
            PracticeStep.NEXT to IslandAction.Cycle,
            PracticeStep.REMOVE to IslandAction.DismissLive(samples.timer.key),
            PracticeStep.RESTORE to IslandAction.Restore,
            PracticeStep.CALL to IslandAction.Command(samples.call.key, LiveCommand.ANSWER),
        )
        for (step in PracticeStep.lessons) {
            practice = start(step)
            assertFalse("$step", practice.isDone)
            val before = state
            act(gestures.getValue(step))
            assertTrue("$step", practice.isDone)
            assertTrue("$step shows something", state != before)
        }
    }

    @Test
    fun `a tap opens nothing and is remembered`() {
        practice = start(PracticeStep.HOLD)
        act(IslandAction.OpenMediaApp)
        assertTrue(practice.hasTapped)
        assertFalse(practice.isDone)
        assertTrue(state is IslandUiState.CompactMedia)
    }

    @Test
    fun `a card that closed by itself leaves the lesson usable`() {
        practice = start(PracticeStep.NEXT)
        act(IslandAction.Expand)
        now += IslandTimings.EXPANDED_IDLE_MS
        practice = practice.on(IslandEvent.Timeout, now)
        assertFalse(practice.isDone)
        act(IslandAction.Cycle)
        assertTrue(practice.isDone)
    }

    @Test
    fun `news from apps does not enter`() {
        practice = start(PracticeStep.NEXT)
        val before = practice
        for (event in listOf(
            IslandEvent.MediaChanged(null),
            IslandEvent.LiveChanged(emptyList()),
            IslandEvent.NotificationPosted(NotificationSnapshot("k", "a", "t")),
            IslandEvent.PulseRaised(SystemPulse.Unlocked),
        )) practice = practice.on(event, now)
        assertEquals(before, practice)
    }

    @Test
    fun `is hidden with the screen and comes back`() {
        practice = start(PracticeStep.HOLD)
        practice = practice.on(IslandEvent.EnvironmentChanged(IslandEnvironment(interactive = false)), now)
        assertEquals(IslandUiState.Hidden, state)
        practice = practice.on(IslandEvent.EnvironmentChanged(IslandEnvironment()), now)
        assertTrue(state is IslandUiState.CompactMedia)
    }

    /** Whatever is done in between, the gesture that is asked for must still work. */
    @Test
    fun `no order of touches leads into a dead end`() {
        val random = Random(7)
        val playful = listOf(
            IslandAction.Expand, IslandAction.ExpandSecond, IslandAction.Collapse, IslandAction.Interacted,
            IslandAction.TogglePlayPause, IslandAction.SkipNext, IslandAction.Cycle, IslandAction.DismissMedia,
            IslandAction.DismissLive(samples.timer.key), IslandAction.Restore, IslandAction.OpenMediaApp,
            IslandAction.SwitchTo(MediaSnapshot.ID), IslandAction.SeekTo(5), IslandAction.StartReply,
        )
        repeat(300) {
            practice = start(PracticeStep.HOLD)
            for (step in PracticeStep.lessons) {
                repeat(random.nextInt(8)) {
                    if (practice.step != step) return@repeat
                    act(playful[random.nextInt(playful.size)])
                    now += random.nextLong(4_000)
                    val due = practice.nextDeadlineMs()
                    if (due != null && due <= now) practice = practice.on(IslandEvent.Timeout, now)
                    checkInvariants(practice.island, now)
                }
                if (practice.step == step && !practice.isDone) {
                    act(IslandAction.Collapse)
                    when (step) {
                        PracticeStep.HOLD -> act(IslandAction.Expand)
                        PracticeStep.NEXT -> assertTrue("a circle", state.second != null).also { act(IslandAction.Cycle) }
                        PracticeStep.REMOVE -> assertTrue("a circle", state.second != null)
                            .also { act(IslandAction.DismissMedia) }
                        PracticeStep.RESTORE -> act(IslandAction.Restore)
                        else -> act(IslandAction.Command(samples.call.key, LiveCommand.ANSWER))
                    }
                    assertTrue("$step", practice.isDone)
                }
                while (practice.step == step) {
                    now = practice.nextDeadlineMs()!!
                    practice = practice.on(IslandEvent.Timeout, now)
                }
            }
            assertEquals(PracticeStep.END, practice.step)
        }
    }
}
