package dev.islando.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantTest {
    private val island = IslandHarness()
    private val task = ongoing(OngoingKind.ASSISTANT, "0|com.pp.mimic|50|null|1")
    private fun isHeld() = island.model.holds(task.key)

    @Test fun `a task takes the pill, also while the assistant itself is open`() {
        island.media(song()).foreground("com.pp.mimic").live(ongoing = task)
        assertEquals(IslandUiState.CompactLive(task, song()), island.state)
        assertTrue(isHeld())
        assertFalse(task.opensApp)
    }

    @Test fun `a banner over the pill does not count as gone`() {
        island.live(ongoing = task).notify(note())
        assertTrue(island.state is IslandUiState.NotificationPeek)
        assertTrue(isHeld())
    }

    @Test fun `it is held in the circle and in the card, but not when swiped away`() {
        island.media(song()).live(ongoing = task).act(IslandAction.Cycle)
        assertEquals(IslandUiState.CompactMedia(song(), task), island.state)
        assertTrue(isHeld())
        island.act(IslandAction.ExpandSecond)
        assertTrue(isHeld())
        island.act(IslandAction.DismissLive(task.key))
        assertFalse(isHeld())
    }

    @Test fun `it is not held while the island is hidden or without a task`() {
        assertFalse(isHeld())
        island.live(ongoing = task).environment(IslandEnvironment(immersive = true))
        assertFalse(isHeld())
        island.environment(IslandEnvironment())
        assertTrue(isHeld())
        island.live()
        assertFalse(isHeld())
    }

    private val asking = task.copy(question = LiveQuestion(7, "Press “Send” in Chat?"))
    private fun answer(id: Long = 7, isYes: Boolean = true) = IslandAction.AnswerQuestion(task.key, id, isYes)

    @Test fun `a question opens by itself, stays, and leaves the pill once answered`() {
        island.media(song()).live(ongoing = task).act(IslandAction.ExpandSecond).live(ongoing = asking)
        assertEquals(IslandUiState.ExpandedLive(asking), island.state)
        assertFalse(island.state.closesOnOutsideTouch)
        island.advance(80_000)
        assertEquals(IslandUiState.ExpandedLive(asking), island.state)
        island.act(answer(id = 6))
        assertEquals(IslandUiState.ExpandedLive(asking), island.state)
        assertTrue(isHeld())
        island.act(answer())
        assertEquals(IslandUiState.CompactLive(task, song()), island.state)
        assertTrue(isHeld())
        // Mimic's next update may still carry it.
        island.live(ongoing = asking.copy(text = "x")).act(IslandAction.Expand)
        assertEquals(IslandUiState.ExpandedLive(task.copy(text = "x"), listOf(song())), island.state)
        val next = asking.copy(question = LiveQuestion(8, "Press “Pay” in Shop?"))
        island.live(ongoing = next)
        assertEquals(IslandUiState.ExpandedLive(next), island.state)
    }

    @Test fun `a question made small is not answered, and holding opens it again`() {
        island.live(ongoing = asking).act(IslandAction.Collapse)
        assertEquals(IslandUiState.CompactLive(asking), island.state)
        assertFalse(isHeld())
        island.act(answer())
        assertFalse(isHeld())
        island.act(IslandAction.Expand)
        assertEquals(IslandUiState.ExpandedLive(asking), island.state)
        assertTrue(isHeld())
    }

    @Test fun `a ringing call goes before a question`() {
        island.live(ongoing = asking).live(call(incoming = true), asking)
        assertEquals(IslandUiState.ExpandedLive(call(incoming = true)), island.state)
        assertFalse(isHeld())
        island.live(ongoing = asking)
        assertEquals(IslandUiState.ExpandedLive(asking), island.state)
    }

    @Test fun `a question neither interrupts writing nor undoes a swipe`() {
        val message = note().copy(canReply = true)
        island.live(ongoing = task).notify(message).act(IslandAction.Expand).act(IslandAction.StartReply)
        assertTrue(island.state.isReplying)
        island.live(ongoing = asking)
        assertTrue(island.state.isReplying)
        assertFalse(isHeld())
        island.act(IslandAction.StopReply)
        assertEquals(IslandUiState.ExpandedLive(asking), island.state)
        island.act(IslandAction.DismissLive(task.key))
        assertFalse(isHeld())
        assertFalse((island.state as? IslandUiState.ExpandedLive)?.activity == asking)
    }

    @Test fun `something to read opens by itself and closes for good, the task stays held`() {
        val telling = task.copy(question = LiveQuestion(9, "It is 16 degrees.", needsAnswer = false))
        island.live(ongoing = task).live(ongoing = telling)
        assertEquals(IslandUiState.ExpandedLive(telling), island.state)
        assertTrue(island.state.closesOnOutsideTouch)
        island.act(IslandAction.Collapse)
        assertEquals(IslandUiState.CompactLive(task), island.state)
        assertTrue(isHeld())
        island.act(IslandAction.Expand)
        assertEquals(IslandUiState.ExpandedLive(task), island.state)
    }
}
