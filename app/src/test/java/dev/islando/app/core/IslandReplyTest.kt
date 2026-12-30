package dev.islando.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IslandReplyTest {
    private val island = IslandHarness()
    private val message = note().copy(canReply = true)
    private val form = IslandUiState.ExpandedLive(MessageSnapshot(message), reply = ReplyForm())

    /** The message card is open, its banner long gone. */
    private fun opened(of: NotificationSnapshot = message) = island.notify(of).advance(6_000).act(IslandAction.Expand)
    private fun replying() = opened().act(IslandAction.StartReply)
    private fun handled(isTaken: Boolean) = island.send(IslandEvent.ReplyHandled(message.key, isTaken))

    @Test fun `the button turns the card into a form and back`() {
        assertEquals(form, replying().state)
        assertTrue(island.state.isReplying)
        assertEquals(form.copy(reply = null), island.act(IslandAction.StopReply).state)
    }

    @Test fun `without a reply action there is no form`() {
        opened(note()).act(IslandAction.StartReply)
        assertFalse(island.state.isReplying)
        assertTrue(island.state.isOpened)
    }

    @Test fun `only an open message starts one`() {
        island.media(song()).notify(message).advance(6_000).act(IslandAction.StartReply)
        assertFalse(island.state.isReplying)
        island.act(IslandAction.Expand).act(IslandAction.StartReply)
        assertFalse(island.state.isReplying)
    }

    @Test fun `stays open while typing and closes a minute after the last letter`() {
        replying().advance(50_000).act(IslandAction.Interacted).advance(59_000)
        assertEquals(form, island.state)
        assertFalse(island.advance(1_000).state.isOpened)
    }

    @Test fun `a sent reply shows a tick and takes the message away`() {
        replying()
        handled(isTaken = true)
        assertEquals(IslandUiState.EventPulse(SystemPulse.TransferDone(null)), island.state)
        assertEquals(IslandUiState.Idle, island.advance(3_000).state)
    }

    @Test fun `a refused reply keeps the form and says so`() {
        replying()
        handled(isTaken = false)
        assertEquals(form.copy(reply = ReplyForm(failures = 1)), island.state)
        handled(isTaken = false)
        assertEquals(form.copy(reply = ReplyForm(failures = 2)), island.state)
        assertEquals(form, island.act(IslandAction.StopReply).act(IslandAction.StartReply).state)
    }

    @Test fun `a newer message does not change who gets the reply`() {
        replying().notify(note("n2", title = "Kim").copy(canReply = true))
        val shown = (island.state as IslandUiState.ExpandedLive)
        assertEquals(message, (shown.activity as MessageSnapshot).latest)
        assertTrue(island.state.isReplying)
    }

    @Test fun `a message read elsewhere ends the reply`() {
        replying().remove(message.key)
        assertFalse(island.state.isReplying)
        assertFalse(island.state.isOpened)
    }

    @Test fun `without its message the card shows the one before for a short time`() {
        island.notify(note("n0"))
        replying().remove(message.key)
        assertEquals(IslandUiState.ExpandedLive(MessageSnapshot(note("n0"))), island.state)
        assertFalse(island.advance(10_000).state.isOpened)
    }

    @Test fun `locking the phone ends the reply`() {
        replying().environment(IslandEnvironment(locked = true))
        assertEquals(IslandUiState.Hidden, island.state)
        assertFalse(island.environment(IslandEnvironment()).state.isReplying)
    }

    @Test fun `holding the banner opens its card`() {
        island.media(song()).notify(message).advance(500).act(IslandAction.Expand)
        val state = island.state as IslandUiState.ExpandedLive
        assertEquals(MessageSnapshot(message), state.activity)
        assertEquals(listOf(song()), state.others)
    }
}
