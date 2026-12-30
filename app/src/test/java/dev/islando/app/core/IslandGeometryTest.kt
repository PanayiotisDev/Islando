package dev.islando.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Numbers measured on the SM-S921B: 1080 px wide, density 3, inset 103 px, cutout (511,0)-(569,103). Lens centre (540,55.9) from Samsung's own config. */
class IslandGeometryTest {
    private val cutout = PxRect(511f, 0f, 569f, 103f)
    private val hosts = OverlayHostKind.entries

    private fun s24(
        host: OverlayHostKind = OverlayHostKind.APPLICATION_OVERLAY,
        calibration: CutoutCalibration = CutoutCalibration(),
    ) = IslandGeometry(1080, 103, 3f, cutout, calibration, host)

    private val compact = IslandUiState.CompactMedia(song())
    private val expanded = IslandUiState.ExpandedMedia(song())
    private val peek = IslandUiState.NotificationPeek(note(body = "x".repeat(36)))
    private val longPeek = IslandUiState.NotificationPeek(note(body = "x".repeat(37)))
    private val device = IslandUiState.EventPulse(SystemPulse.BluetoothConnected("Buds"))
    private val deviceCard = device.copy(isExpanded = true)
    private val charging = IslandUiState.EventPulse(SystemPulse.ChargingStarted(50))
    private val batteryLow = IslandUiState.EventPulse(SystemPulse.BatteryLow(15))
    private val ringer = IslandUiState.EventPulse(SystemPulse.RingerChanged(RingerMode.SILENT))
    private val narrowPulses = listOf<SystemPulse>(
        SystemPulse.BluetoothDisconnected("Buds"),
        SystemPulse.DoNotDisturbChanged(true),
        SystemPulse.FlashlightChanged(true),
    ).map { IslandUiState.EventPulse(it) }

    /** Touchable at pill size: these get the touch strip and room to swell. */
    private val small = listOf<IslandUiState>(compact, device)
    private val cards = listOf<IslandUiState>(peek, longPeek, deviceCard, expanded)
    private val levelPulses = listOf(charging, batteryLow)
    private val switchPulses = listOf(ringer) + narrowPulses
    private val states: List<IslandUiState> =
        listOf(IslandUiState.Hidden, IslandUiState.Idle, IslandUiState.Succeeded) + small + cards + levelPulses + switchPulses

    private val calibrations = listOf(
        CutoutCalibration(),
        CutoutCalibration(0.25f, 0.25f, 0.25f, 0.25f),
        CutoutCalibration(0.5f, -0.5f, 1.25f, -3.75f),
        CutoutCalibration(-0.25f, 3.25f, 12.5f, 7.5f),
        CutoutCalibration(40f, 40f, 40f, 40f),
        CutoutCalibration(-40f, -40f, -40f, -40f),
        CutoutCalibration(-39.75f, 39.75f, 40f, -40f),
        CutoutCalibration(40f, -40f, -40f, 40f),
    )

    private fun forAll(check: (IslandGeometry, String) -> Unit) = hosts.forEach { host ->
        calibrations.forEach { check(s24(host, it), "$host $it") }
    }

    private fun assertRect(l: Float, t: Float, r: Float, b: Float, actual: PxRect?) {
        val rect = checkNotNull(actual)
        assertEquals(l, rect.left, 0.01f)
        assertEquals(t, rect.top, 0.01f)
        assertEquals(r, rect.right, 0.01f)
        assertEquals(b, rect.bottom, 0.01f)
    }

    private fun assertInside(outer: PxRect, inner: PxRect, message: String) {
        assertTrue("$message left $outer $inner", inner.left >= outer.left - 0.01f)
        assertTrue("$message top $outer $inner", inner.top >= outer.top - 0.01f)
        assertTrue("$message right $outer $inner", inner.right <= outer.right + 0.01f)
        assertTrue("$message bottom $outer $inner", inner.bottom <= outer.bottom + 0.01f)
    }

    private fun assertContains(window: WindowBounds, rect: PxRect, message: String) {
        assertTrue("$message left $window $rect", window.x <= rect.left)
        assertTrue("$message right $window $rect", window.x + window.width >= rect.right)
        assertTrue("$message bottom $window $rect", window.height >= rect.bottom)
    }

    private fun assertContains(outer: WindowBounds, inner: WindowBounds, message: String) {
        assertTrue("$message $outer $inner", outer.x <= inner.x)
        assertTrue("$message $outer $inner", outer.x + outer.width >= inner.x + inner.width)
        assertTrue("$message $outer $inner", outer.height >= inner.height)
    }

    // Frames

    @Test fun `s24 pills match the documented numbers for both hosts`() = hosts.forEach { host ->
        val g = s24(host)
        assertRect(511f, 26.93f, 569f, 84.93f, g.anchor)
        assertEquals(g.anchor, g.frameFor(IslandUiState.Idle).bounds)
        assertEquals(29f, g.frameFor(IslandUiState.Idle).cornerRadiusPx, 0.01f)
        assertEquals(103f, g.contentTopPx, 0f)
        assertEquals(0f, g.axisFraction, 0f)

        assertRect(357f, 8.93f, 723f, 102.93f, g.frameFor(compact).bounds)
        assertRect(357f, 8.93f, 723f, 102.93f, g.frameFor(device).bounds)
        assertRect(279f, 8.93f, 801f, 102.93f, g.frameFor(charging).bounds)
        assertRect(243f, 8.93f, 837f, 102.93f, g.frameFor(batteryLow).bounds)
        (small + levelPulses).forEach {
            assertEquals("$it", 47f, g.frameFor(it).cornerRadiusPx, 0.01f)
        }

        assertRect(315f, 8.93f, 765f, 102.93f, g.frameFor(ringer).bounds)
        narrowPulses.forEach { assertRect(357f, 8.93f, 723f, 102.93f, g.frameFor(it).bounds) }
        switchPulses.forEach { assertEquals("$it", 47f, g.frameFor(it).cornerRadiusPx, 0.01f) }
    }

    @Test fun `everything about the sound has one size, and so has nearly everything else`() {
        val g = s24()
        val sound = RingerMode.entries.map { SystemPulse.RingerChanged(it) } + SystemPulse.RingerVolume(0.4f)
        assertEquals(1, sound.map { g.frameFor(IslandUiState.EventPulse(it)) }.toSet().size)
        val compacts = listOf(
            song(), timer(), ongoing(), ongoing(OngoingKind.VOICE_RECORDING).copy(startedAtMs = 1), MessageSnapshot(note()),
        )
        assertEquals(1, compacts.map { g.frameFor(compactState(it, null)) }.toSet().size)
    }

    @Test fun `a card below the pill leaves pill and circle free and keeps its size`() = forAll { g, name ->
        listOf(
            IslandUiState.ExpandedMedia(song(), listOf(timer(), ongoing())),
            IslandUiState.ExpandedLive(timer(), listOf(song())),
        ).forEach { state ->
            val alone = if (state is IslandUiState.ExpandedMedia) state.copy(others = emptyList()) else IslandUiState.ExpandedLive(timer())
            val pill = g.frameFor(state.atCamera).bounds
            val card = g.frameFor(state).bounds
            assertEquals(name, 24f, card.top - pill.bottom, 0.01f)
            assertEquals(name, g.contentFor(alone).height, card.height, 0.01f)
            assertEquals(name, card, g.contentFor(state))
            assertContains(g.settledWindow(state), card, name)
            assertEquals(name, 1 + state.others.size, g.touchAreas(state).size)
            assertFalse(name, g.looksSame(state, alone))
            assertAxis(g, g.settledWindow(state), name)
        }
    }

    @Test fun `replying only adds a row below the message`() = forAll { g, name ->
        for (body in listOf("Hello", "A body that needs two lines on the card")) {
            val card = IslandUiState.ExpandedLive(MessageSnapshot(note(body = body).copy(canReply = true)))
            val form = card.copy(reply = ReplyForm())
            val before = g.frameFor(card).bounds
            val after = g.frameFor(form).bounds
            assertEquals(name, IslandGeometry.REPLY_ROW_DP * g.density, after.height - before.height, 0.01f)
            assertEquals(name, before.top, after.top, 0f)
            assertEquals(name, before.width, after.width, 0f)
            assertFalse(name, form.closesOnOutsideTouch)
        }
    }

    @Test fun `a question gets a taller card at the same place, its pill stays as it is`() = forAll { g, name ->
        val task = ongoing(OngoingKind.ASSISTANT)
        val asking = task.copy(question = LiveQuestion(1, "Send?"))
        val card = g.frameFor(IslandUiState.ExpandedLive(task)).bounds
        val question = g.frameFor(IslandUiState.ExpandedLive(asking)).bounds
        val controls = task.copy(buttons = List(3) { LiveButton(it, "$it") })
        assertEquals(name, question, g.frameFor(IslandUiState.ExpandedLive(controls)).bounds)
        assertTrue(name, question.height > card.height + 40f * g.density)
        assertEquals(name, card.top, question.top, 0f)
        assertEquals(name, card.width, question.width, 0f)
        assertEquals(name, g.frameFor(IslandUiState.CompactLive(task)), g.frameFor(IslandUiState.CompactLive(asking)))
    }

    @Test fun `the empty island takes swipes only above the status bar`() {
        assertEquals(WindowBounds(329, 422, 103), s24(OverlayHostKind.ACCESSIBILITY_OVERLAY).settledWindow(IslandUiState.Recallable))
        assertEquals(s24().settledWindow(IslandUiState.Idle), s24().settledWindow(IslandUiState.Recallable))
        hosts.forEach { assertTrue(s24(it).looksSame(IslandUiState.Idle, IslandUiState.Recallable)) }
    }

    @Test fun `s24 cards match the documented numbers for both hosts`() = hosts.forEach { host ->
        val g = s24(host)
        listOf(peek, deviceCard).forEach {
            assertRect(50f, 8.93f, 1030f, 246.94f, g.frameFor(it).bounds)
            assertEquals("$it", 119f, g.frameFor(it).cornerRadiusPx, 0.01f)
        }
        assertRect(50f, 8.93f, 1030f, 300.94f, g.frameFor(longPeek).bounds)
        assertEquals(120f, g.frameFor(longPeek).cornerRadiusPx, 0.01f)
        assertRect(50f, 8.93f, 1030f, 513.94f, g.frameFor(expanded).bounds)
        assertEquals(120f, g.frameFor(expanded).cornerRadiusPx, 0.01f)
        assertRect(389.99f, 8.93f, 690.01f, 308.94f, g.frameFor(IslandUiState.Succeeded).bounds)
    }

    @Test fun `whatever opens starts where the pill did, and its content stays below the top of the camera`() = forAll { g, name ->
        val pill = g.frameFor(compact).bounds
        (cards + IslandUiState.Succeeded + IslandUiState.ExpandedLive(call())).forEach { state ->
            val black = g.frameFor(state).bounds
            assertEquals("$name $state", pill.top, black.top, 0.01f)
            val content = g.contentFor(state)
            assertEquals("$name $state", maxOf(g.anchor.top, 0f), content.top, 0.01f)
            assertEquals("$name $state", black.copy(top = content.top), content)
        }
        small.forEach { assertEquals("$name $it", g.frameFor(it).bounds, g.contentFor(it)) }
    }

    @Test fun `s24 art and bars match the documented numbers`() {
        val g = s24()
        assertRect(375f, 19.93f, 447f, 91.93f, g.artworkFor(compact)?.bounds)
        assertRect(633f, 33.43f, 687f, 78.43f, g.waveformFor(compact))
        assertRect(104f, 80.93f, 272f, 248.93f, g.artworkFor(expanded)?.bounds)
        assertRect(904f, 134.93f, 970f, 194.93f, g.waveformFor(expanded))
    }

    @Test fun `frames are centred, on screen and contain the camera`() = forAll { g, name ->
        states.forEach { state ->
            val message = "$name $state"
            val frame = g.frameFor(state)
            val b = frame.bounds
            assertEquals(message, g.anchor.centerX, b.centerX, 0.01f)
            assertTrue("$message $b", b.width > 0f && b.height > 0f)
            assertTrue("$message $b", b.left >= 0f && b.right <= 1080f && b.bottom <= 2340f)
            assertTrue("$message $frame", frame.cornerRadiusPx <= minOf(b.width, b.height) / 2f + 0.01f)
            if (state != IslandUiState.Hidden && state != IslandUiState.Idle) {
                assertTrue("$message $b", b.top >= 0f)
            }
            // Calibration can push the idle pill, and only that, partly over the top edge.
            val hole = g.anchor.copy(top = maxOf(g.anchor.top, 0f))
            assertInside(b, hole, "$message camera")
        }
        cards.forEach { assertTrue("$name $it", g.frameFor(it).bounds.bottom > g.contentTopPx) }
        assertTrue(name, g.contentTopPx >= 103f && g.contentTopPx >= g.anchor.bottom)
    }

    @Test fun `art and bars stay inside the frame and beside the camera`() = forAll { g, name ->
        listOf(compact, expanded).forEach { state ->
            val message = "$name $state"
            val frame = g.frameFor(state).bounds
            val art = checkNotNull(g.artworkFor(state))
            val bars = checkNotNull(g.waveformFor(state))
            assertInside(frame, art.bounds, "$message art")
            assertInside(frame, bars, "$message bars")
            assertTrue("$message $art", art.bounds.right < g.anchor.left)
            assertTrue("$message $bars", bars.left > g.anchor.right)
            assertTrue("$message $art", art.cornerRadiusPx <= art.bounds.height / 2f)
        }
        (states - compact - expanded).forEach {
            assertNull("$name $it", g.artworkFor(it))
            assertNull("$name $it", g.waveformFor(it))
        }
    }

    // Windows

    @Test fun `s24 windows at rest`() {
        val overlay = s24()
        val accessibility = s24(OverlayHostKind.ACCESSIBILITY_OVERLAY)
        assertEquals(WindowBounds(344, 392, 151), overlay.settledWindow(compact))
        assertEquals(WindowBounds(344, 392, 115), accessibility.settledWindow(compact))
        assertEquals(WindowBounds(344, 392, 151), overlay.settledWindow(device))
        assertEquals(WindowBounds(344, 392, 115), accessibility.settledWindow(device))
        listOf(overlay, accessibility).forEach { g ->
            assertEquals(WindowBounds(510, 60, 85), g.settledWindow(IslandUiState.Idle))
            assertEquals(WindowBounds(278, 524, 103), g.settledWindow(charging))
            assertEquals(WindowBounds(314, 452, 103), g.settledWindow(ringer))
            assertEquals(WindowBounds(49, 982, 247), g.settledWindow(peek))
            assertEquals(WindowBounds(49, 982, 247), g.settledWindow(deviceCard))
            assertEquals(WindowBounds(49, 982, 301), g.settledWindow(longPeek))
            assertEquals(WindowBounds(49, 982, 514), g.settledWindow(expanded))
        }
    }

    @Test fun `only small touchable states differ between the hosts`() {
        val overlay = s24()
        val accessibility = s24(OverlayHostKind.ACCESSIBILITY_OVERLAY)
        states.forEach {
            val isSame = overlay.settledWindow(it) == accessibility.settledWindow(it)
            assertEquals("$it", it !in small, isSame)
        }
    }

    @Test fun `settled window contains the frame, room to swell and nothing more`() = forAll { g, name ->
        states.forEach { state ->
            val message = "$name $state"
            val rect = g.frameFor(state).bounds
            val swell = if (state in small) 12f else 0f
            val window = g.settledWindow(state)
            val needed = PxRect(rect.left - swell, rect.top, rect.right + swell, rect.bottom + swell)
            assertContains(window, needed, message)
            assertTrue("$message $window $rect", window.width <= needed.width + 4)
            val hasLip = state in small && g.host == OverlayHostKind.APPLICATION_OVERLAY
            val bottom = if (hasLip) maxOf(needed.bottom, g.contentTopPx + 48f) else needed.bottom
            assertTrue("$message $window $rect", window.height >= bottom)
            assertTrue("$message $window $rect", window.height < bottom + 1)
        }
    }

    @Test fun `every window is symmetric around the axis`() = forAll { g, name ->
        states.forEach { from ->
            assertAxis(g, g.settledWindow(from), name)
            states.forEach { to -> assertAxis(g, g.transitionWindow(g.settledWindow(from), to), name) }
        }
    }

    private fun assertAxis(g: IslandGeometry, w: WindowBounds, name: String) {
        // Section 8: the renderer draws at size.width / 2f + axisFraction.
        assertEquals("$name even width", 0, w.width % 2)
        assertEquals("$name $w", g.anchor.centerX, w.x + w.width / 2f + g.axisFraction, 0.001f)
        assertTrue(name, g.axisFraction in 0f..1f)
    }

    @Test fun `transition window contains current and target frames and windows`() = forAll { g, name ->
        states.forEach { from ->
            states.forEach { to ->
                val current = g.settledWindow(from)
                val window = g.transitionWindow(current, to)
                assertContains(window, g.frameFor(from).bounds, "$name from $from to $to")
                assertContains(window, g.frameFor(to).bounds, "$name from $from to $to")
                assertContains(window, current, "$name from $from")
                assertContains(window, g.settledWindow(to), "$name to $to")
                val target = g.frameFor(to).bounds
                assertTrue("$name room for overshoot", window.height >= target.bottom + 15)
                assertTrue("$name room for overshoot", window.x <= target.left - 15)
            }
        }
    }

    @Test fun `interrupted transition still contains everything`() = forAll { g, name ->
        val first = g.transitionWindow(g.settledWindow(compact), expanded)
        val second = g.transitionWindow(first, IslandUiState.Idle)
        assertContains(second, first, name)
        assertContains(second, g.frameFor(IslandUiState.Idle).bounds, name)
    }

    @Test fun `a full width window changes only its height between states`() = forAll { g, name ->
        val windows = states.map { it to g.transitionWindow(g.settledWindow(it), it) }
        assertEquals(name, 1, windows.map { (_, w) -> g.fullWidth(w).run { x to width } }.toSet().size)
        windows.forEach { (state, w) ->
            assertEquals("$name $state", w.height, g.fullWidth(w).height)
            assertContains(g.fullWidth(w), w, "$name $state")
        }
    }

    @Test fun `the tap strip stays reachable when the pill hangs below the status bar`() {
        val g = IslandGeometry(1080, 74, 2.625f, PxRect(479f, 0f, 601f, 132f))
        small.forEach { assertEquals("$it", 175, g.settledWindow(it).height) }
    }

    // Touch and calibration

    @Test fun `only cards opened by the user count as opened`() {
        val opened = listOf<IslandUiState>(deviceCard, expanded)
        states.forEach { assertEquals("$it", it in opened, it.isOpened) }
        (small + cards).forEach { assertTrue("$it", it.isTouchable) }
        (states - small - cards).forEach { assertFalse("$it", it.isTouchable) }
    }

    @Test fun `calibration moves and resizes around the centre`() {
        val g = s24(calibration = CutoutCalibration(1.25f, -2.5f, 4f, 2f))
        assertRect(512.25f, 24.43f, 570.25f, 82.43f, g.anchor)
        assertEquals(0.25f, g.axisFraction, 0.001f)
    }

    @Test fun `the chosen size changes everything but the dot around the camera`() {
        val states = listOf(
            IslandUiState.CompactMedia(song(), timer()), IslandUiState.CompactLive(call()),
            IslandUiState.ExpandedMedia(song()), IslandUiState.ExpandedLive(timer()),
            IslandUiState.NotificationPeek(note()),
        )
        val plain = s24()
        listOf(-40f, -10f, 10f, 40f).forEach { delta ->
            val g = s24(calibration = CutoutCalibration(widthDeltaPx = delta, heightDeltaPx = delta))
            assertEquals(plain.frameFor(IslandUiState.Idle), g.frameFor(IslandUiState.Idle))
            assertEquals(plain.settledWindow(IslandUiState.Idle), g.settledWindow(IslandUiState.Idle))
            states.forEach { state ->
                val old = plain.frameFor(state).bounds
                val new = g.frameFor(state).bounds
                assertEquals("$state", old.width + delta, new.width, 0.01f)
                // A pill keeps room for the album art.
                val before = plain.contentFor(state).height
                val height = (before + delta).coerceAtLeast(78f)
                assertEquals("$state", height, g.contentFor(state).height, 0.01f)
                assertTrue("$state", new.left >= 0f && new.right <= 1080f && new.top >= 0f)
                assertTrue("covers the camera $state", new.top <= g.anchor.top && new.bottom >= g.anchor.bottom)
                g.secondFor(state)?.let { assertEquals(new.height, it.height, 0.01f) }
            }
        }
    }

    @Test fun `a real hole rect is used as it is and a missing one is centred`() {
        val hole = PxRect(511f, 45f, 569f, 103f)
        assertEquals(hole, IslandGeometry(1080, 103, 3f, hole).anchor)
        val none = IslandGeometry(1080, 103, 3f, null)
        assertEquals(540f, none.anchor.centerX, 0.01f)
        assertTrue(none.anchor.top >= 0f && none.anchor.bottom <= 103f)
        assertTrue(IslandGeometry(1080, 0, 3f, null).anchor.top >= 0f)
    }

    @Test fun `on the stage the whole pill and the space below it react`() {
        for (host in hosts) {
            val g = s24(host).onStage()
            val touch = g.touchAreas(compact).first()
            assertEquals(0f, touch.top)
            assertEquals(103f + 56 * 3, touch.bottom)
            assertEquals("drawn as everywhere", s24(host).frameFor(compact), g.frameFor(compact))
        }
    }
}
