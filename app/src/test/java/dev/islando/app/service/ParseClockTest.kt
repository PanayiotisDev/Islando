package dev.islando.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ParseClockTest {
    @Test fun `reads minutes, hours and other digits`() {
        assertEquals(266_000L, parseClock("04:26"))
        assertEquals(3_866_000L, parseClock("1:04:26"))
        assertEquals(266_000L, parseClock("٠٤:٢٦"))
    }

    @Test fun `anything else is no time`() {
        listOf("", "Paused", "26", "4:x", "1:2:3:4").forEach { assertNull(it, parseClock(it)) }
    }
}
