package dev.islando.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The queue: [music, message, timer] shows music, and the message as a dot. */
class IslandQueueTest {
    private val island = IslandHarness()
    private val message = MessageSnapshot(note())
    private val route = ongoing()

    private fun pill(first: LiveActivity, second: LiveActivity? = null) = compactState(first, second)

    /** Music, message, timer. */
    private fun three() = island.live(timer()).media(song()).notify(note()).advance(5_000)

    private fun swipePill() = when (val shown = island.state) {
        is IslandUiState.CompactMedia -> island.act(IslandAction.DismissMedia)
        is IslandUiState.CompactLive -> island.act(IslandAction.DismissLive((shown.activity as NotifiedActivity).key))
        else -> error("no pill: $shown")
    }

    @Test fun `the dot turns the queue round and round`() {
        three()
        repeat(3) {
            assertEquals(pill(song(), message), island.state)
            assertEquals(pill(message, timer()), island.act(IslandAction.Cycle).state)
            assertEquals(pill(timer(), song()), island.act(IslandAction.Cycle).state)
            island.act(IslandAction.Cycle)
        }
    }

    @Test fun `two change places and one alone stays`() {
        island.live(timer())
        assertEquals(pill(timer()), island.act(IslandAction.Cycle).state)
        island.media(song())
        assertEquals(pill(timer(), song()), island.act(IslandAction.Cycle).state)
        assertEquals(pill(song(), timer()), island.act(IslandAction.Cycle).state)
    }

    @Test fun `updates do not change the order`() {
        three().act(IslandAction.Cycle)
        island.media(song(title = "Next")).live(timer(endsAt = 950_000))
        assertEquals(pill(message, timer(endsAt = 950_000)), island.state)
    }

    @Test fun `a swipe on the pill removes what it shows, one after the other`() {
        three()
        assertEquals(pill(message, timer()), swipePill().state)
        assertEquals(pill(timer()), swipePill().state)
        assertEquals(IslandUiState.Recallable, swipePill().state)
    }

    @Test fun `a swipe to the right brings back the last one removed, then the one before`() {
        three()
        swipePill()
        swipePill()
        assertEquals(pill(message, timer()), island.act(IslandAction.Restore).state)
        assertEquals(pill(song(), message), island.act(IslandAction.Restore).state)
        assertEquals("nothing left", pill(song(), message), island.act(IslandAction.Restore).state)
    }

    @Test fun `only what still exists comes back`() {
        three()
        repeat(3) { swipePill() }
        island.live().remove("n1")
        assertEquals(pill(song()), island.act(IslandAction.Restore).state)
        swipePill()
        assertEquals(IslandUiState.Idle, island.media(null).act(IslandAction.Restore).state)
    }

    @Test fun `a player closed in the shade does not come back`() {
        island.media(song())
        swipePill()
        island.send(IslandEvent.NotificationRemoved("0|player.s1|1|null|1", isPlayer = true))
        assertEquals(IslandUiState.Idle, island.act(IslandAction.Restore).state)
    }

    @Test fun `paused music that has left comes back and stays`() {
        val paused = song(playing = false)
        island.media(song()).media(paused).advance(8_000)
        assertEquals(IslandUiState.Recallable, island.state)
        assertEquals(pill(paused), island.act(IslandAction.Restore).advance(60_000).state)
    }

    @Test fun `what was never on the island is not brought back`() {
        island.media(song(playing = false))
        assertEquals(IslandUiState.Idle, island.act(IslandAction.Restore).state)
    }

    @Test fun `nothing comes back while its own app is open`() {
        island.media(song())
        swipePill()
        assertEquals(IslandUiState.Idle, island.foreground("player.s1").act(IslandAction.Restore).state)
        assertEquals(IslandUiState.Recallable, island.foreground("other.app").state)
    }

    // Messages

    @Test fun `a message stays as one entry per app until it is read`() {
        island.notify(note("n1")).advance(2_000).notify(note("n2")).advance(5_000)
        assertEquals(pill(MessageSnapshot(note("n2"), count = 2)), island.state)
        assertEquals(pill(MessageSnapshot(note("n1"))), island.remove("n2").state)
        assertEquals(IslandUiState.Idle, island.remove("n1").state)
    }

    @Test fun `a banner swiped away takes its message along, a new one returns`() {
        island.notify(note("n1")).act(IslandAction.DismissPeek)
        assertEquals(IslandUiState.Recallable, island.state)
        island.notify(note("n2")).advance(5_000)
        assertEquals(pill(MessageSnapshot(note("n2"), count = 2)), island.state)
    }

    @Test fun `without access to the notifications their entries go`() {
        three().send(IslandEvent.NotificationsLost)
        assertEquals(pill(song()), island.state)
    }

    // Cards

    @Test fun `the others stay above an open card and change places with it`() {
        // As in the video: timer, torch, music.
        island.media(song()).live(route).live(timer(), route)
        assertEquals(pill(timer(), route), island.state)
        island.act(IslandAction.ExpandSecond)
        assertEquals(IslandUiState.ExpandedLive(route, listOf(timer(), song())), island.state)
        island.act(IslandAction.SwitchTo(timer().id))
        assertEquals(IslandUiState.ExpandedLive(timer(), listOf(route, song())), island.state)
        island.act(IslandAction.SwitchTo(song().id))
        assertEquals(IslandUiState.ExpandedMedia(song(), listOf(timer(), route)), island.state)
        assertEquals(pill(song(), timer()), island.act(IslandAction.Collapse).state)
    }

    @Test fun `a swipe on the dot turns the open card too`() {
        three().act(IslandAction.Expand)
        assertEquals(IslandUiState.ExpandedMedia(song(), listOf(message, timer())), island.state)
        assertEquals(IslandUiState.ExpandedLive(message, listOf(timer(), song())), island.act(IslandAction.Cycle).state)
        assertEquals(island.now + IslandTimings.EXPANDED_IDLE_MS, island.model.nextDeadlineMs())
    }

    @Test fun `switching opens nothing by itself`() {
        three()
        assertEquals(pill(song(), message), island.act(IslandAction.SwitchTo(timer().id)).state)
        island.environment(IslandEnvironment(locked = true)).act(IslandAction.SwitchTo(timer().id))
        assertTrue(island.model.expandedUntilMs == null)
    }
}
