package dev.islando.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveActivityTest {
    private val island = IslandHarness()

    @Test fun `what starts last takes the pill and pushes the others back`() {
        island.live(timer = timer())
        assertEquals(IslandUiState.CompactLive(timer()), island.state)
        island.media(song())
        assertEquals(IslandUiState.CompactMedia(song(), timer()), island.state)
        island.live(call(), timer())
        assertEquals(IslandUiState.CompactLive(call(), song()), island.state)
        island.media(null)
        assertEquals(IslandUiState.CompactLive(call(), timer()), island.state)
        island.live()
        assertEquals(IslandUiState.Idle, island.state)
    }

    @Test fun `a ringing call opens by itself and stays until answered`() {
        island.media(song()).act(IslandAction.Expand).live(call(incoming = true))
        assertEquals(IslandUiState.ExpandedLive(call(incoming = true)), island.state)
        assertFalse(island.state.closesOnOutsideTouch)
        island.advance(60_000)
        assertEquals(IslandUiState.ExpandedLive(call(incoming = true)), island.state)
        island.live(call())
        assertEquals(IslandUiState.CompactLive(call(), song()), island.state)
    }

    @Test fun `a ringing call can be made small and opened again, and a new one opens`() {
        val ringing = call(incoming = true)
        island.live(ringing).act(IslandAction.Collapse)
        assertEquals(IslandUiState.CompactLive(ringing), island.state)
        island.live(ringing.copy(name = "Alex B"))
        assertTrue(island.state is IslandUiState.CompactLive)
        island.act(IslandAction.Expand)
        assertTrue(island.state is IslandUiState.ExpandedLive)
        island.act(IslandAction.Collapse).live(call(incoming = true, key = "c2"))
        assertTrue(island.state is IslandUiState.ExpandedLive)
    }

    @Test fun `messages wait while it rings, events are dropped`() {
        island.live(call(incoming = true)).notify(note()).pulse(SystemPulse.FlashlightChanged(true))
        assertTrue(island.state is IslandUiState.ExpandedLive)
        island.live(call())
        assertEquals(IslandUiState.NotificationPeek(note()), island.state)
    }

    @Test fun `pill and circle open their own card, which closes after ten seconds into the pill`() {
        island.live(timer = timer()).media(song()).act(IslandAction.ExpandSecond)
        assertEquals(IslandUiState.ExpandedLive(timer(), listOf(song())), island.state)
        assertTrue(island.state.closesOnOutsideTouch)
        island.advance(IslandTimings.EXPANDED_IDLE_MS)
        assertEquals(IslandUiState.CompactLive(timer(), song()), island.state)
        island.act(IslandAction.Expand)
        assertEquals(IslandUiState.ExpandedLive(timer(), listOf(song())), island.state)
    }

    @Test fun `a card closes with its own activity only`() {
        island.live(timer = timer()).media(song()).act(IslandAction.ExpandSecond).media(null)
        assertEquals(IslandUiState.ExpandedLive(timer()), island.state)
        island.live()
        assertEquals(IslandUiState.Idle, island.state)
        assertNull(island.model.expandedUntilMs)
    }

    @Test fun `expand second does nothing without a circle`() {
        island.media(song()).act(IslandAction.ExpandSecond)
        assertEquals(IslandUiState.CompactMedia(song()), island.state)
    }

    @Test fun `remaining time counts down, stops at zero and stands still while paused`() {
        val running = timer(endsAt = 10_000)
        assertEquals(4_000L, running.remainingAt(6_000))
        assertEquals(0L, running.remainingAt(11_000))
        assertEquals(3_000L, running.copy(pausedRemainingMs = 3_000).remainingAt(99_000))
    }

    @Test fun `s24 circle sits beside the pill and inside the window`() = OverlayHostKind.entries.forEach { host ->
        val g = IslandGeometry(1080, 103, 3f, PxRect(511f, 0f, 569f, 103f), host = host)
        listOf(
            IslandUiState.CompactMedia(song(), timer()),
            IslandUiState.CompactLive(call(), song()),
        ).forEach { state ->
            val pill = g.frameFor(state).bounds
            val circle = checkNotNull(g.secondFor(state))
            assertEquals(pill.right + 15f, circle.left, 0.01f)
            assertEquals(circle.width, circle.height, 0.01f)
            assertEquals(94f, circle.width, 0.01f)
            val window = g.settledWindow(state)
            val touch = checkNotNull(g.secondTouchArea(state))
            assertTrue(window.x <= pill.left && window.x + window.width >= touch.right)
            assertTrue(window.height >= circle.bottom)
            assertTrue("touch areas are apart", g.pillWindow(state).run { x + width } <= touch.left + 6f)
            assertFalse(g.looksSame(state, IslandUiState.CompactMedia(song())))
        }
        assertNull(g.secondFor(IslandUiState.CompactMedia(song())))
    }
}
