package dev.islando.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OngoingActivityTest {
    private val island = IslandHarness()
    private val route = ongoing()
    private val recording = ongoing(OngoingKind.VOICE_RECORDING, "0|recorder.app|1|null|1")

    @Test fun `what starts together is ordered by importance, a download waits behind`() {
        island.live(ongoing = recording, timer = timer()).media(song())
        assertEquals(IslandUiState.CompactMedia(song(), recording), island.state)
        val download = ongoing(OngoingKind.TRANSFER, "0|shop.app|1|null|1")
        island.live(recording, timer(), download)
        assertEquals(IslandUiState.CompactMedia(song(), download), island.state)
        island.live(route)
        assertEquals(IslandUiState.CompactLive(route, song()), island.state)
    }

    @Test fun `an activity is hidden while its own app is open`() {
        island.media(song()).live(timer = timer()).foreground("player.s1")
        assertEquals(IslandUiState.CompactLive(timer()), island.state)
        island.foreground("clock.app")
        assertEquals(IslandUiState.CompactMedia(song()), island.state)
        island.foreground("other.app")
        assertEquals(IslandUiState.CompactLive(timer(), song()), island.state)
        island.foreground(null)
        assertEquals(IslandUiState.CompactLive(timer(), song()), island.state)
    }

    @Test fun `a ringing call shows even inside its own app`() {
        island.foreground("phone.app").live(call(incoming = true))
        assertEquals(IslandUiState.ExpandedLive(call(incoming = true)), island.state)
        island.live(call())
        assertEquals(IslandUiState.Idle, island.state)
    }

    @Test fun `a screen recording never hides behind its own app`() {
        val screen = ongoing(OngoingKind.SCREEN_RECORDING, "0|recorder.app|1|null|1")
        island.live(ongoing = screen).foreground("recorder.app")
        assertEquals(IslandUiState.CompactLive(screen), island.state)
        island.live(ongoing = recording).foreground("recorder.app")
        assertEquals(IslandUiState.Idle, island.state)
    }

    @Test fun `opening the app closes its card but no other`() {
        island.live(ongoing = route).act(IslandAction.Expand).foreground("other.app")
        assertEquals(IslandUiState.ExpandedLive(route), island.state)
        island.foreground("maps.app")
        assertEquals(IslandUiState.Idle, island.state)
        assertNull(island.model.expandedUntilMs)
    }

    @Test fun `a swiped activity stays away until its notification has gone`() {
        island.live(ongoing = route).act(IslandAction.DismissLive(route.key))
        assertEquals(IslandUiState.Recallable, island.state)
        island.live(ongoing = route.copy(text = "Turn left"))
        assertEquals(IslandUiState.Recallable, island.state)
        island.live().live(ongoing = route)
        assertEquals(IslandUiState.CompactLive(route), island.state)
    }

    @Test fun `unlocking is only shown when nothing else is`() {
        island.pulse(SystemPulse.Unlocked)
        assertEquals(IslandUiState.EventPulse(SystemPulse.Unlocked), island.state)
        island.advance(IslandTimings.SHORT_PULSE_MS)
        assertEquals(IslandUiState.Idle, island.state)
        island.media(song()).pulse(SystemPulse.Unlocked)
        assertEquals(IslandUiState.CompactMedia(song()), island.state)
    }

    @Test fun `elapsed time counts up and stands still while paused`() {
        assertEquals(4_000L, recording.copy(startedAtMs = 1_000).elapsedAt(5_000))
        assertEquals(7_000L, recording.copy(startedAtMs = 1_000, pausedElapsedMs = 7_000).elapsedAt(50_000))
        assertEquals(0L, recording.elapsedAt(5_000))
    }

    @Test fun `the app is read from the notification key`() {
        assertEquals("maps.app", route.packageName)
        assertEquals("", ongoing(key = "odd").packageName)
    }
}
