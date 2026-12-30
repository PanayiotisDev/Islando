package dev.islando.app.data

import dev.islando.app.core.RingerMode
import dev.islando.app.core.SystemPulse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RingerSlideTest {
    private val slide = RingerSlide()

    private fun move(old: Int, new: Int, atMs: Long, mode: RingerMode = RingerMode.RING) =
        slide.onVolume(old, new, max = 10, mode = mode, nowMs = atMs)

    @Test fun `sliding up from vibrate shows the slider only`() {
        assertEquals(SystemPulse.RingerVolume(0.1f), move(0, 1, 16))
        assertEquals(SystemPulse.RingerVolume(0.2f), move(1, 2, 130))
        assertNull(slide.onMode(RingerMode.RING, 250))
    }

    @Test fun `sliding down to zero shows the mode at once`() {
        assertEquals(SystemPulse.RingerVolume(0.1f), move(2, 1, 0))
        val vibrate = SystemPulse.RingerChanged(RingerMode.VIBRATE)
        assertEquals(vibrate, move(1, 0, 60, RingerMode.VIBRATE))
        assertEquals(vibrate, slide.onMode(RingerMode.VIBRATE, 310))
    }

    @Test fun `a fast finger may skip steps while it moves`() {
        move(7, 5, 0)
        assertEquals(SystemPulse.RingerChanged(RingerMode.VIBRATE), move(5, 0, 50, RingerMode.VIBRATE))
        assertEquals(SystemPulse.RingerVolume(0.4f), move(0, 4, 300))
    }

    @Test fun `at zero with the mode still unknown the settled mode follows`() {
        move(2, 1, 0)
        assertNull(move(1, 0, 60, RingerMode.RING))
        assertEquals(SystemPulse.RingerChanged(RingerMode.VIBRATE), slide.onMode(RingerMode.VIBRATE, 310))
    }

    @Test fun `the mode button shows the name of the mode`() {
        assertNull(move(5, 0, 0, RingerMode.VIBRATE))
        assertEquals(SystemPulse.RingerChanged(RingerMode.VIBRATE), slide.onMode(RingerMode.VIBRATE, 250))
        assertNull(move(0, 5, 5_000))
        assertEquals(SystemPulse.RingerChanged(RingerMode.RING), slide.onMode(RingerMode.RING, 5_250))
    }

    @Test fun `switching long after a slide is a switch again`() {
        move(4, 5, 0)
        assertNull(move(5, 0, 1_500, RingerMode.SILENT))
        assertEquals(SystemPulse.RingerChanged(RingerMode.SILENT), slide.onMode(RingerMode.SILENT, 1_750))
    }
}
