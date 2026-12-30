package dev.islando.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaModelsTest {
    @Test fun `position advances with speed`() {
        val normal = PlaybackPosition(10_000, 1_000, 1f)
        assertEquals(10_000, normal.at(1_000))
        assertEquals(12_500, normal.at(3_500))
        assertEquals(13_000, normal.copy(speed = 1.5f).at(3_000))
        assertEquals(10_000, normal.copy(speed = 0f).at(99_000))
    }

    @Test fun `position is clamped at both ends`() {
        val p = PlaybackPosition(10_000, 1_000, 1f)
        assertEquals("a clock before the anchor does not rewind", 10_000, p.at(0))
        assertEquals(12_000, p.at(60_000, durationMs = 12_000))
        assertEquals("unknown duration", 69_000, p.at(60_000, durationMs = 0))
        assertEquals("unknown duration", 69_000, p.at(60_000, durationMs = -1))
        assertEquals("rewinding stops at 0", 0, p.copy(speed = -8f).at(60_000))
        assertEquals(0, PlaybackPosition(-1, 0, 0f).at(5_000))
    }

    @Test fun `position stays accurate after hours`() {
        val elapsed = 10 * 3_600_000L + 123
        val actual = PlaybackPosition(0, 0, 1f).at(elapsed)
        assertTrue("$actual", kotlin.math.abs(actual - elapsed) <= 4)
    }

    @Test fun `predicts periodic position reports`() {
        val base = song(at = 1_000, position = 5_000)
        assertTrue(base.predicts(base))
        assertTrue(base.predicts(song(at = 2_000, position = 6_000)))
        assertTrue(base.predicts(song(at = 2_000, position = 6_999)))
        assertTrue(base.predicts(song(at = 61_000, position = 65_500)))
    }

    @Test fun `does not predict seeks`() {
        val base = song(at = 1_000, position = 5_000)
        assertFalse(base.predicts(song(at = 2_000, position = 7_000)))
        assertFalse(base.predicts(song(at = 2_000, position = 5_000)))
        assertFalse(base.predicts(song(at = 2_000, position = 0)))
    }

    @Test fun `paused position must match exactly`() {
        val base = song(playing = false, at = 1_000, position = 5_000)
        assertTrue(base.predicts(song(playing = false, at = 9_000, position = 5_000)))
        assertFalse(base.predicts(song(playing = false, at = 9_000, position = 5_001)))
    }

    @Test fun `does not predict any other change`() {
        val base = song(at = 1_000, position = 5_000).copy(art = IslandImage("a", null))
        val changes = listOf(
            base.copy(title = "Other"), base.copy(artist = "Other"), base.copy(sessionId = "s9"),
            base.copy(durationMs = 1), base.copy(art = IslandImage("b", null)), base.copy(art = null),
            base.copy(isPlaying = false), base.copy(canSkipNext = true), base.copy(canSeek = true),
            base.copy(accentArgb = 1),
            base.copy(playback = base.playback.copy(speed = 0f)),
            base.copy(playback = base.playback.copy(speed = 2f)),
        )
        changes.forEach { assertFalse("$it", base.predicts(it)) }
    }

    @Test fun `images compare by key`() {
        assertEquals(IslandImage("a", null), IslandImage("a", null))
        assertEquals(IslandImage("a", null).hashCode(), IslandImage("a", null).hashCode())
        assertNotEquals(IslandImage("a", null), IslandImage("b", null))
    }
}
