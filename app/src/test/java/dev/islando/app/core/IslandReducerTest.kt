package dev.islando.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** One or more tests per rule of the reducer. Times are spec values. */
class IslandReducerTest {
    private val island = IslandHarness()
    private val charging = SystemPulse.ChargingStarted(55)
    private val headset = SystemPulse.BluetoothConnected("Buds")
    private val chargedHeadset = headset.copy(batteryPercent = 80)
    private val goneHeadset = SystemPulse.BluetoothDisconnected("Buds")
    private val switchPulses = listOf<SystemPulse>(
        goneHeadset, SystemPulse.RingerChanged(RingerMode.SILENT),
        SystemPulse.DoNotDisturbChanged(true), SystemPulse.FlashlightChanged(true),
    )

    private fun compact(media: MediaSnapshot = song()) = IslandUiState.CompactMedia(media)
    private fun expanded(media: MediaSnapshot = song()) = IslandUiState.ExpandedMedia(media)
    private fun peek(notification: NotificationSnapshot = note()) =
        IslandUiState.NotificationPeek(notification)

    private fun small(pulse: SystemPulse = headset) = IslandUiState.EventPulse(pulse)
    private fun deviceCard(pulse: SystemPulse = headset) =
        IslandUiState.EventPulse(pulse, isExpanded = true)

    private fun openDeviceCard() = island.pulse(headset).act(IslandAction.Expand)
    private fun expandedIsland() = island.media(song()).act(IslandAction.Expand)

    @Test fun `starts idle with no timer`() {
        assertEquals(IslandUiState.Idle, island.bareState)
        assertNull(island.model.nextDeadlineMs())
    }

    // Media

    @Test fun `playback shows compact without a timer`() {
        island.media(song())
        assertEquals(compact(), island.bareState)
        assertNull(island.model.nextDeadlineMs())
        assertEquals(compact(), island.advance(3_600_000).bareState)
    }

    @Test fun `pause lingers 8 s then idle`() {
        val paused = song(playing = false)
        island.media(song()).media(paused)
        assertEquals(island.now + 8_000, island.model.nextDeadlineMs())
        assertEquals(compact(paused), island.advance(7_999).bareState)
        assertEquals(IslandUiState.Idle, island.advance(1).bareState)
        assertNull(island.model.nextDeadlineMs())
    }

    @Test fun `repeated paused updates do not extend the linger`() {
        island.media(song()).media(song(playing = false))
        repeat(4) { island.advance(1_900).media(song(playing = false, title = "Song $it")) }
        assertTrue(island.bareState is IslandUiState.CompactMedia)
        assertEquals(IslandUiState.Idle, island.advance(400).bareState)
    }

    @Test fun `resuming during and after the linger shows compact again`() {
        island.media(song()).media(song(playing = false)).advance(5_000).media(song())
        assertEquals(compact(), island.advance(60_000).bareState)
        island.media(song(playing = false)).advance(20_000)
        assertEquals(IslandUiState.Idle, island.bareState)
        assertEquals(compact(), island.media(song()).bareState)
    }

    @Test fun `session first seen paused stays idle`() {
        assertEquals(IslandUiState.Idle, island.media(song(playing = false)).bareState)
        assertNull(island.model.nextDeadlineMs())
        assertEquals(IslandUiState.Idle, island.act(IslandAction.Expand).bareState)
    }

    @Test fun `switch to a session first seen paused goes idle`() {
        island.media(song()).media(song("s2", playing = false))
        assertEquals(IslandUiState.Idle, island.bareState)
    }

    @Test fun `track change updates compact`() {
        val next = song(title = "Next")
        assertEquals(compact(next), island.media(song()).media(next).bareState)
    }

    @Test fun `session end in compact goes idle`() {
        assertEquals(IslandUiState.Idle, island.media(song()).media(null).bareState)
    }

    // Expanded

    @Test fun `holding expands and 10 s without interaction collapses`() {
        expandedIsland()
        assertEquals(expanded(), island.bareState)
        assertEquals(island.now + 10_000, island.model.nextDeadlineMs())
        assertEquals(expanded(), island.advance(9_999).bareState)
        assertEquals(compact(), island.advance(1).bareState)
    }

    @Test fun `every interaction restarts the 10 s`() {
        val interactions = listOf(
            IslandAction.Interacted, IslandAction.TogglePlayPause, IslandAction.SkipPrevious,
            IslandAction.SkipNext, IslandAction.SeekTo(1_000),
        )
        expandedIsland()
        interactions.forEach {
            island.advance(9_000).act(it)
            assertEquals("$it", island.now + 10_000, island.model.nextDeadlineMs())
        }
        assertEquals(compact(), island.advance(10_000).bareState)
    }

    @Test fun `interaction does not expand`() {
        island.media(song()).act(IslandAction.Interacted).act(IslandAction.TogglePlayPause)
        assertEquals(compact(), island.bareState)
    }

    @Test fun `media updates do not count as interaction`() {
        expandedIsland().advance(6_000).media(song(title = "Next")).advance(4_000)
        assertEquals(compact(song(title = "Next")), island.bareState)
    }

    @Test fun `collapse and open app return to compact`() {
        assertEquals(compact(), expandedIsland().act(IslandAction.Collapse).bareState)
        island.act(IslandAction.Expand)
        assertEquals(compact(), island.act(IslandAction.OpenMediaApp).bareState)
        assertEquals("tap on compact", compact(), island.act(IslandAction.OpenMediaApp).bareState)
    }

    @Test fun `expand without anything to show is ignored`() {
        assertEquals(IslandUiState.Idle, island.act(IslandAction.Expand).bareState)
    }

    @Test fun `pause while expanded stays expanded until timeout`() {
        val paused = song(playing = false)
        expandedIsland().media(paused)
        assertEquals(expanded(paused), island.advance(9_999).bareState)
        assertEquals(IslandUiState.Idle, island.advance(1).bareState)
    }

    @Test fun `pause while expanded then early collapse keeps the rest of the linger`() {
        val paused = song(playing = false)
        expandedIsland().media(paused).advance(3_000).act(IslandAction.Collapse)
        assertEquals(compact(paused), island.bareState)
        assertEquals(IslandUiState.Idle, island.advance(5_000).bareState)
    }

    @Test fun `session end while expanded collapses to idle`() {
        assertEquals(IslandUiState.Idle, expandedIsland().media(null).bareState)
        assertNull(island.model.nextDeadlineMs())
    }

    @Test fun `session end while expanded reveals the waiting peek`() {
        assertEquals(peek(), expandedIsland().notify(note()).media(null).bareState)
    }

    @Test fun `another session while expanded stays expanded`() {
        assertEquals(expanded(song("s2")), expandedIsland().media(song("s2")).bareState)
        val paused = song("s3", playing = false)
        assertEquals(expanded(paused), island.media(paused).bareState)
        assertEquals(IslandUiState.Idle, island.act(IslandAction.Collapse).bareState)
    }

    // Notifications

    @Test fun `notification peeks 5 s over idle and over compact`() {
        assertEquals(peek(), island.notify(note()).bareState)
        assertEquals(peek(), island.advance(4_999).bareState)
        assertEquals(IslandUiState.Idle, island.advance(1).bareState)
        island.media(song()).notify(note("n2"))
        assertEquals(peek(note("n2")), island.bareState)
        assertEquals(compact(), island.advance(5_000).bareState)
    }

    @Test fun `media changes behind a peek are shown afterwards`() {
        island.notify(note()).media(song())
        assertEquals(peek(), island.bareState)
        assertEquals(compact(), island.advance(5_000).bareState)
    }

    @Test fun `notification drops a pulse for good`() {
        assertEquals(peek(), island.pulse(charging).notify(note()).bareState)
        assertEquals(IslandUiState.Idle, island.act(IslandAction.DismissPeek).bareState)
    }

    @Test fun `notification while expanded waits and shows after collapse`() {
        expandedIsland().notify(note())
        assertEquals(expanded(), island.advance(7_999).bareState)
        assertEquals(peek(), island.act(IslandAction.Collapse).bareState)
        assertEquals(peek(), island.advance(4_999).bareState)
        assertEquals(compact(), island.advance(1).bareState)
    }

    @Test fun `notification waiting 8 s is dropped`() {
        expandedIsland().notify(note()).advance(8_000)
        assertEquals(expanded(), island.bareState)
        assertEquals(compact(), island.act(IslandAction.Collapse).bareState)
    }

    @Test fun `expansion timeout reveals the waiting peek`() {
        expandedIsland().advance(5_000).notify(note()).advance(5_000)
        assertEquals(peek(), island.bareState)
    }

    @Test fun `removal also clears the waiting banner`() {
        expandedIsland().notify(note()).remove("n1").act(IslandAction.Collapse)
        assertEquals(compact(), island.bareState)
    }

    @Test fun `burst keeps the first 1500 ms then shows only the newest`() {
        island.notify(note("n1"))
        (2..6).forEach { island.advance(100).notify(note("n$it")) }
        assertEquals(peek(note("n1")), island.advance(999).bareState)
        assertEquals(peek(note("n6")), island.advance(1).bareState)
        assertEquals(peek(note("n6")), island.advance(4_999).bareState)
        assertEquals(IslandUiState.Idle, island.advance(1).bareState)
    }

    @Test fun `after the dwell a new notification replaces at once`() {
        assertEquals(peek(note("n2")), island.notify(note("n1")).advance(1_500).notify(note("n2")).bareState)
    }

    @Test fun `update changes text in place and extends to at most 10 s`() {
        island.notify(note())
        repeat(3) {
            island.advance(3_000).notify(note(body = "Update $it"))
            assertEquals(peek(note(body = "Update $it")), island.bareState)
        }
        assertEquals(peek(note(body = "Update 2")), island.advance(999).bareState)
        assertEquals(IslandUiState.Idle, island.advance(1).bareState)
    }

    @Test fun `update early in the peek runs 5 s from the update`() {
        island.notify(note()).advance(2_000).notify(note(body = "More"))
        assertEquals(island.now + 5_000, island.model.nextDeadlineMs())
    }

    @Test fun `removal closes only its own banner`() {
        island.notify(note()).remove("other")
        assertEquals(peek(), island.bareState)
        assertEquals(IslandUiState.Idle, island.remove("n1").bareState)
    }

    @Test fun `closing a banner in a burst shows the waiting one`() {
        island.notify(note("n1")).notify(note("n2")).remove("n1")
        assertEquals(peek(note("n2")), island.bareState)
        island.notify(note("n3")).act(IslandAction.DismissPeek)
        assertEquals(peek(note("n3")), island.bareState)
        assertEquals(IslandUiState.Idle, island.act(IslandAction.OpenPeek).bareState)
    }

    // Pulses

    @Test fun `pulse with a value lasts 3200 ms over idle and over compact`() {
        listOf(charging, SystemPulse.BatteryLow(15), headset).forEach {
            assertEquals(small(it), island.pulse(it).bareState)
            assertEquals(small(it), island.advance(3_199).bareState)
            assertEquals("$it", IslandUiState.Idle, island.advance(1).bareState)
        }
        island.media(song()).pulse(charging)
        assertEquals(small(charging), island.advance(3_199).bareState)
        assertEquals(compact(), island.advance(1).bareState)
    }

    @Test fun `every other pulse lasts 2 s`() = switchPulses.forEach {
        assertEquals(small(it), island.pulse(it).advance(1_999).bareState)
        assertEquals("$it", IslandUiState.Idle, island.advance(1).bareState)
    }

    @Test fun `pulse during peek or expanded is dropped`() {
        assertEquals(peek(), island.notify(note()).pulse(charging).bareState)
        assertEquals(IslandUiState.Idle, island.act(IslandAction.DismissPeek).bareState)
        assertEquals(expanded(), expandedIsland().pulse(charging).bareState)
        assertEquals(compact(), island.act(IslandAction.Collapse).bareState)
    }

    @Test fun `pulse replaces pulse and runs its full time`() {
        island.pulse(charging).advance(1_500).pulse(headset)
        assertEquals(small(), island.advance(3_199).bareState)
        assertEquals(IslandUiState.Idle, island.advance(1).bareState)
    }

    // Device card

    @Test fun `holding a device pulse opens its card for 5 s`() {
        island.pulse(headset).advance(3_000).act(IslandAction.Expand)
        assertEquals(deviceCard(), island.bareState)
        assertEquals(island.now + 5_000, island.model.nextDeadlineMs())
        assertEquals(deviceCard(), island.advance(4_999).bareState)
        assertEquals(IslandUiState.Idle, island.advance(1).bareState)
    }

    @Test fun `collapse shrinks the device card for another 2 s`() {
        openDeviceCard().advance(1_000).act(IslandAction.Collapse)
        assertEquals(small(), island.bareState)
        assertEquals(small(), island.advance(1_999).bareState)
        assertEquals(IslandUiState.Idle, island.advance(1).bareState)
    }

    @Test fun `a shrunk device card can be opened again`() {
        openDeviceCard().act(IslandAction.Collapse).advance(500).act(IslandAction.Expand)
        assertEquals(deviceCard(), island.bareState)
        assertEquals(island.now + 5_000, island.model.nextDeadlineMs())
    }

    @Test fun `expand on an open device card and collapse on a small one change nothing`() {
        var before = openDeviceCard().model
        assertEquals(before, island.advance(1_000).act(IslandAction.Expand).model)
        before = island.act(IslandAction.Collapse).model
        assertEquals(before, island.advance(1_000).act(IslandAction.Collapse).model)
    }

    @Test fun `holding a device pulse over media opens the device, then returns to compact`() {
        island.media(song()).pulse(headset).act(IslandAction.Expand)
        assertEquals(deviceCard(), island.bareState)
        assertEquals(compact(), island.advance(5_000).bareState)
    }

    @Test fun `other pulses ignore expand`() {
        (switchPulses + charging + SystemPulse.BatteryLow(15)).forEach {
            val before = island.pulse(it).model
            assertEquals("$it", before, island.advance(500).act(IslandAction.Expand).model)
        }
    }

    @Test fun `disconnecting replaces the open card of the device`() {
        assertEquals(small(goneHeadset), openDeviceCard().pulse(goneHeadset).bareState)
        assertEquals(IslandUiState.Idle, island.advance(2_000).bareState)
    }

    @Test fun `battery level arriving later is shown without extra time`() {
        island.pulse(headset).advance(1_000).update(chargedHeadset)
        assertEquals(small(chargedHeadset), island.bareState)
        assertEquals(small(chargedHeadset), island.advance(2_199).bareState)
        assertEquals(IslandUiState.Idle, island.advance(1).bareState)
    }

    @Test fun `battery level arriving in the open card keeps it open without extra time`() {
        openDeviceCard().advance(1_000).update(chargedHeadset)
        assertEquals(deviceCard(chargedHeadset), island.bareState)
        assertEquals(island.now + 4_000, island.model.nextDeadlineMs())
    }

    @Test fun `update is ignored unless the pulse of that device is showing`() {
        assertEquals(IslandUiState.Idle, island.update(chargedHeadset).bareState)
        island.pulse(headset).update(chargedHeadset.copy(deviceName = "Other"))
        assertEquals(small(), island.bareState)
        assertEquals("expired", IslandUiState.Idle, island.stall(3_200).update(chargedHeadset).bareState)
        listOf(goneHeadset, charging).forEach {
            assertEquals(small(it), island.pulse(it).update(chargedHeadset).bareState)
        }
        assertEquals(peek(), island.pulse(headset).notify(note()).update(chargedHeadset).bareState)
        assertEquals(IslandUiState.Idle, island.act(IslandAction.DismissPeek).bareState)
    }

    @Test fun `update is ignored while media is expanded`() {
        assertEquals(expanded(), expandedIsland().update(chargedHeadset).bareState)
        assertEquals(compact(), island.act(IslandAction.Collapse).bareState)
    }

    @Test fun `banner waits while the device card is open`() {
        openDeviceCard().notify(note("n1")).notify(note("n2"))
        assertEquals(deviceCard(), island.advance(4_999).bareState)
        assertEquals(peek(note("n2")), island.advance(1).bareState)
        assertEquals(IslandUiState.Idle, island.advance(5_000).bareState)
    }

    @Test fun `closing the device card shows the waiting banner at once`() {
        openDeviceCard().notify(note()).act(IslandAction.Collapse)
        assertEquals(peek(), island.bareState)
        assertEquals("no pulse left", IslandUiState.Idle, island.act(IslandAction.DismissPeek).bareState)
    }

    @Test fun `banner that waited 8 s behind the device card is dropped`() {
        openDeviceCard().notify(note()).stall(8_000).send(IslandEvent.Timeout)
        assertEquals(IslandUiState.Idle, island.bareState)
    }

    @Test fun `banner removed while the device card is open never shows`() {
        openDeviceCard().notify(note()).remove("n1").act(IslandAction.Collapse)
        assertEquals(small(), island.bareState)
    }

    // Swipe on compact

    @Test fun `dismissed media returns on the next play`() {
        assertEquals(IslandUiState.Idle, island.media(song()).act(IslandAction.DismissMedia).bareState)
        assertEquals(IslandUiState.Idle, island.media(song(title = "Next")).bareState)
        assertEquals(IslandUiState.Idle, island.media(song(playing = false)).bareState)
        assertEquals(compact(), island.media(song()).bareState)
    }

    @Test fun `dismissed media returns when the session changes`() {
        island.media(song()).act(IslandAction.DismissMedia)
        assertEquals(compact(song("s2")), island.media(song("s2")).bareState)
    }

    @Test fun `peek over dismissed media returns to idle`() {
        island.media(song()).act(IslandAction.DismissMedia).notify(note())
        assertEquals(peek(), island.bareState)
        assertEquals(IslandUiState.Idle, island.advance(5_000).bareState)
    }

    // Hidden

    private val hiding = mapOf(
        "locked" to IslandEnvironment(locked = true),
        "screen off" to IslandEnvironment(interactive = false),
        "landscape" to IslandEnvironment(landscape = true),
        "fullscreen" to IslandEnvironment(immersive = true),
    )

    @Test fun `each hiding reason discards expansion and keeps media`() = hiding.forEach { (name, env) ->
        val it = IslandHarness().media(song()).act(IslandAction.Expand).notify(note()).environment(env)
        assertEquals(name, IslandUiState.Hidden, it.bareState)
        assertNull(name, it.model.nextDeadlineMs())
        assertEquals(name, compact(), it.environment(IslandEnvironment()).bareState)
    }

    @Test fun `each hiding reason discards banners and pulses`() = hiding.forEach { (name, env) ->
        val it = IslandHarness().notify(note()).notify(note("n2")).environment(env)
        assertEquals(name, IslandUiState.Idle, it.environment(IslandEnvironment()).bareState)
        it.pulse(headset).act(IslandAction.Expand).environment(env)
        assertEquals(name, IslandUiState.Idle, it.environment(IslandEnvironment()).bareState)
    }

    @Test fun `nothing that happens while hidden is replayed`() {
        island.environment(IslandEnvironment(locked = true)).notify(note()).pulse(charging)
        island.media(song()).act(IslandAction.Expand)
        assertEquals(IslandUiState.Hidden, island.bareState)
        assertEquals(compact(), island.environment(IslandEnvironment()).bareState)
    }

    @Test fun `linger runs out while hidden`() {
        island.media(song()).media(song(playing = false))
        island.environment(IslandEnvironment(landscape = true)).advance(9_000)
        assertEquals(IslandUiState.Idle, island.environment(IslandEnvironment()).bareState)
    }

    // Late timers and projection

    @Test fun `late timer is applied before the event that overtook it`() {
        island.media(song()).act(IslandAction.Expand).stall(10_001).notify(note())
        assertEquals("expansion had ended, so no waiting", peek(), island.bareState)
        island.stall(5_001).pulse(charging)
        assertEquals("peek had ended", small(charging), island.bareState)
    }

    @Test fun `interaction after the deadline does not revive the card`() {
        expandedIsland().stall(10_000).act(IslandAction.Interacted)
        assertEquals(compact(), island.bareState)
    }

    @Test fun `position echo does not produce a new ui state`() {
        island.media(song(at = island.now))
        val before = island.bareState
        island.advance(1_000).media(song(at = island.now, position = 1_020))
        assertEquals(before, island.bareState)
        island.media(song(at = island.now, position = 90_000))
        assertNotEquals("a seek is news", before, island.bareState)
    }

    @Test fun `host choice prefers accessibility`() {
        assertNull(PermissionStatus().host)
        assertFalse(PermissionStatus(notificationListener = true).canRun)
        assertEquals(OverlayHostKind.APPLICATION_OVERLAY, PermissionStatus(overlay = true).host)
        assertEquals(OverlayHostKind.ACCESSIBILITY_OVERLAY, PermissionStatus(accessibilityHost = true).host)
        assertEquals(
            OverlayHostKind.ACCESSIBILITY_OVERLAY,
            PermissionStatus(overlay = true, accessibilityHost = true).host,
        )
    }
}
