package dev.islando.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PullTest {
    private fun swipe(travelled: Float, velocity: Float) = isSwipe(travelled, velocity, 24f, 400f)

    @Test fun `starts twice as fast as the finger and never leaves its room`() {
        assertEquals(0f, followed(0f, 100f), 0f)
        assertEquals(10f, followed(5f, 100f), 0.1f)
        assertEquals(-10f, followed(-5f, 100f), 0.1f)
        val way = (0..500).map { followed(it.toFloat(), 100f) }
        assertTrue(way.zipWithNext().all { (a, b) -> b >= a })
        assertTrue(way.all { it <= 100f })
        assertEquals(0f, followed(50f, 0f), 0f)
    }

    @Test fun `a finger that returns to where it came from pulls nothing`() {
        assertEquals(-10f, pulled(-8f, -18f), 0f)
        assertEquals(0f, pulled(-8f, -8f), 0f)
        assertEquals(0f, pulled(-8f, -3f), 0f)
        assertEquals(0f, pulled(-8f, 0f), 0f)
        assertEquals(5f, pulled(-8f, 5f), 0f)
        assertEquals(10f, pulled(8f, 18f), 0f)
        assertEquals(0f, pulled(8f, 3f), 0f)
    }

    @Test fun `far or fast counts`() {
        assertTrue(swipe(-30f, 0f))
        assertFalse(swipe(-20f, 0f))
        assertTrue(swipe(-10f, -500f))
        assertFalse(swipe(-10f, 500f))
        assertTrue(swipe(-60f, 300f))
        assertFalse(swipe(0f, 500f))
    }

    @Test fun `a slow finger has twice the room to change its mind`() {
        fun swiped(travelled: Float, elapsedMs: Long, velocity: Float = 0f) =
            hasSwiped(travelled, elapsedMs, velocity, 24f, 400f)
        assertFalse(swiped(-23f, 50))
        assertTrue(swiped(-24f, 200))
        assertTrue(swiped(-24f, 100, velocity = 900f))
        assertFalse(swiped(-47f, 201))
        assertTrue(swiped(-48f, 5_000))
        assertTrue(swiped(-24f, 5_000, velocity = -500f))
        assertFalse(swiped(-40f, 5_000, velocity = 500f))
    }

    /** Measured for quick swipes that brake at the end. */
    @Test fun `a velocity that points backwards does not undo a swipe`() {
        assertTrue(swipe(-60f, 900f))
        assertEquals(0f, onward(900f, -60f), 0f)
        assertEquals(-900f, onward(-900f, -60f), 0f)
    }
}
