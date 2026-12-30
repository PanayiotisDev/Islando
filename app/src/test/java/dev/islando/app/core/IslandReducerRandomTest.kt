package dev.islando.app.core

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Seeded, so a failure is reproducible: the message names the seed and the step. */
class IslandReducerRandomTest {
    private val actions = listOf(
        IslandAction.Expand, IslandAction.Expand, IslandAction.Expand, IslandAction.Collapse,
        IslandAction.DismissMedia, IslandAction.Interacted, IslandAction.TogglePlayPause,
        IslandAction.SkipPrevious, IslandAction.SkipNext, IslandAction.SeekTo(5_000),
        IslandAction.OpenMediaApp, IslandAction.OpenPeek, IslandAction.DismissPeek,
        IslandAction.ExpandSecond, IslandAction.Cycle, IslandAction.Cycle, IslandAction.Restore,
        IslandAction.Restore, IslandAction.OpenShade, IslandAction.SwitchTo("media"),
        IslandAction.SwitchTo(timer().id), IslandAction.SwitchTo("message:chat.app"), IslandAction.OpenLive(timer().key),
        IslandAction.DismissLive(ongoing().key),
        IslandAction.PressButton(ongoing().key, LiveButton(0, "End")),
        IslandAction.AnswerQuestion(ongoing().key, 1, isYes = true),
        IslandAction.Command(timer().key, LiveCommand.TOGGLE_TIMER),
        IslandAction.StartReply, IslandAction.StartReply, IslandAction.StopReply,
        IslandAction.SendReply("n1", "Yes"),
    )

    private val levelPulses = listOf<SystemPulse>(
        SystemPulse.ChargingStarted(50), SystemPulse.BatteryLow(15),
    )
    private val otherPulses = levelPulses + listOf<SystemPulse>(
        SystemPulse.BluetoothDisconnected("d0"), SystemPulse.RingerChanged(RingerMode.VIBRATE),
        SystemPulse.DoNotDisturbChanged(true), SystemPulse.FlashlightChanged(false),
    )

    private fun headset(r: Random) = SystemPulse.BluetoothConnected("d${r.nextInt(2)}")

    private fun randomEvent(r: Random, now: Long): IslandEvent = when (r.nextInt(32)) {
        in 0..4 -> IslandEvent.MediaChanged(
            song("s${r.nextInt(3)}", r.nextInt(3) > 0, "T${r.nextInt(3)}", now, r.nextLong(200_000)),
        )
        5 -> IslandEvent.MediaChanged(null)
        in 6..9 -> IslandEvent.NotificationPosted(
            note("n${r.nextInt(4)}", body = "b${r.nextInt(3)}").copy(canReply = r.nextInt(3) > 0),
        )
        10 -> IslandEvent.NotificationRemoved("n${r.nextInt(4)}", isPlayer = r.nextInt(6) == 0)
        11 -> IslandEvent.PulseRaised(otherPulses[r.nextInt(otherPulses.size)])
        12 -> IslandEvent.EnvironmentChanged(
            IslandEnvironment(r.nextInt(5) > 0, r.nextInt(5) == 0, r.nextInt(5) == 0, r.nextInt(5) == 0),
        )
        13 -> IslandEvent.EnvironmentChanged(IslandEnvironment())
        14 -> IslandEvent.Timeout
        15 -> IslandEvent.PulseRaised(headset(r))
        16 -> IslandEvent.PulseUpdated(headset(r).copy(batteryPercent = r.nextInt(101)))
        in 17..19 -> IslandEvent.LiveChanged(listOfNotNull(
            listOf(null, null, call(), call(incoming = true), call(incoming = true, key = "c2"))[r.nextInt(5)],
            if (r.nextBoolean()) timer() else null,
            listOf(null, ongoing(), ongoing(OngoingKind.PLAIN), ongoing(OngoingKind.ASSISTANT),
                ongoing(OngoingKind.ASSISTANT).copy(question = LiveQuestion(1L + r.nextInt(2), "Send?", r.nextBoolean())))[r.nextInt(5)],
        ))
        20 -> IslandEvent.ForegroundChanged(listOf(null, "player.s1", "phone.app", "maps.app")[r.nextInt(4)])
        21 -> IslandEvent.PulseRaised(listOf(SystemPulse.Unlocked, SystemPulse.RingerVolume(0.5f))[r.nextInt(2)])
        22 -> if (r.nextInt(5) == 0) IslandEvent.NotificationsLost else IslandEvent.Timeout
        23 -> IslandEvent.ReplyHandled("n${r.nextInt(4)}", isTaken = r.nextInt(3) > 0)
        else -> IslandEvent.UserAction(actions[r.nextInt(actions.size)])
    }

    private fun forEachStep(check: (IslandHarness, IslandEvent, IslandModel) -> Unit) {
        for (seed in 1..200) {
            val r = Random(seed)
            val island = IslandHarness(now = 1L + r.nextLong(1_000_000))
            repeat(500) { step ->
                val gap = if (r.nextInt(4) == 0) r.nextLong(12_000) else r.nextLong(400)
                val before = island.model
                val event = randomEvent(r, island.now)
                try {
                    // Sometimes the timer is late.
                    if (r.nextInt(5) == 0) island.stall(gap) else island.advance(gap)
                    val previous = island.model
                    island.send(event)
                    check(island, event, previous)
                } catch (e: AssertionError) {
                    throw AssertionError("seed $seed step $step event $event before $before", e)
                }
            }
        }
    }

    @Test fun `invariants and strictly later deadlines hold for random sequences`() =
        forEachStep { _, _, _ -> } // IslandHarness checks both after every reduce.

    @Test fun `a banner is replaced by another key only after its dwell`() {
        forEachStep { island, event, previous ->
            val old = previous.transient as? IslandModel.Transient.Peek ?: return@forEachStep
            val new = island.model.transient as? IslandModel.Transient.Peek ?: return@forEachStep
            if (event is IslandEvent.NotificationPosted && old.notification.key != new.notification.key) {
                assertTrue("dwell ${island.now - old.shownAtMs}", island.now - old.shownAtMs >= 1_500)
            }
        }
    }

    @Test fun `no transient or expansion outlives its limit`() {
        forEachStep { island, _, _ ->
            when (val t = island.model.transient) {
                is IslandModel.Transient.Peek -> {
                    assertTrue(island.now - t.shownAtMs < 10_000)
                    assertTrue(t.untilMs - island.now <= 5_000)
                }
                is IslandModel.Transient.Pulse -> {
                    val limit = when {
                        t.isExpanded -> 5_000
                        t.pulse.canExpand || t.pulse in levelPulses -> 3_200
                        else -> 2_000
                    }
                    assertTrue(t.untilMs - island.now <= limit)
                }
                null -> Unit
            }
            island.model.expandedUntilMs?.let { assertTrue(it - island.now <= if (island.model.replyKey != null) 60_000 else 10_000) }
            island.model.pending?.let { assertTrue(it.expiresAtMs - island.now <= 8_000) }
        }
    }

    @Test fun `only holding, a ringing call or a question opens a card`() {
        forEachStep { island, event, previous ->
            val opened = (island.state as? IslandUiState.ExpandedLive)?.activity
            if (opened?.opensItself == true) return@forEachStep
            if (island.state.isOpened && !previous.uiState().isOpened) {
                val holds = listOf(IslandAction.Expand, IslandAction.ExpandSecond)
                val action = (event as? IslandEvent.UserAction)?.action
                assertTrue("$event", action in holds || action is IslandAction.SwitchTo)
            }
        }
    }

    @Test fun `an update changes neither the time nor the size of a pulse`() {
        forEachStep { island, event, previous ->
            if (event !is IslandEvent.PulseUpdated) return@forEachStep
            val old = (previous.transient as? IslandModel.Transient.Pulse)
                ?.takeIf { it.untilMs > island.now }
            val new = island.model.transient as? IslandModel.Transient.Pulse
            assertEquals(old?.untilMs, new?.untilMs)
            assertEquals(old?.isExpanded, new?.isExpanded)
        }
    }

    @Test fun `nothing changes before the announced deadline`() {
        forEachStep { island, _, _ ->
            val justBefore = (island.model.nextDeadlineMs() ?: (island.now + 1_000_000)) - 1
            assertEquals(island.model, reduce(island.model, IslandEvent.Timeout, justBefore))
        }
    }

    @Test fun `without events the machine comes to rest with no timer`() {
        forEachStep { island, _, _ ->
            var model = island.model
            var steps = 0
            while (true) {
                val deadline = model.nextDeadlineMs() ?: break
                model = reduce(model, IslandEvent.Timeout, deadline)
                checkInvariants(model, deadline)
                assertTrue("does not settle", ++steps < 10)
            }
            assertNull(model.transient)
            val state = model.uiState()
            assertTrue(
                "$state",
                state == IslandUiState.Hidden || state.isIdle || state is IslandUiState.CompactMedia ||
                    model.messages.isNotEmpty() ||
                    model.live.isNotEmpty(),
            )
        }
    }
}
