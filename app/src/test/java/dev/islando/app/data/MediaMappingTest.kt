package dev.islando.app.data

import android.media.session.PlaybackState
import dev.islando.app.core.IslandImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** PlaybackState constants are inlined by the compiler, so no Android runtime is needed. */
class MediaMappingTest {
    private fun raw(
        state: Int = PlaybackState.STATE_PLAYING,
        title: String? = "Song",
        artist: String? = "Artist",
        speed: Float = 1f,
        actions: Long = 0,
        position: Long = 5_000,
        duration: Long = 200_000,
    ) = RawMedia(
        sessionId = "s1", packageName = "player", title = title, artist = artist,
        durationMs = duration, playbackState = state, positionMs = position,
        positionUpdatedAtMs = 1_000, speed = speed, actions = actions, art = IslandImage("a", null),
        accentArgb = RED,
    )

    private fun map(raw: RawMedia) = requireNotNull(mapMedia(raw)) { "$raw" }

    @Test fun `playing session is mapped completely`() {
        val m = map(raw())
        assertEquals("s1", m.sessionId)
        assertEquals("player", m.packageName)
        assertEquals("Song", m.title)
        assertEquals("Artist", m.artist)
        assertEquals(200_000, m.durationMs)
        assertEquals(IslandImage("a", null), m.art)
        assertEquals(RED, m.accentArgb)
        assertTrue(m.isPlaying)
        assertEquals(6_500, m.playback.at(2_500, m.durationMs))
    }

    @Test fun `nothing worth showing is null`() {
        listOf(null, "", "   ").forEach { assertNull("title '$it'", mapMedia(raw(title = it))) }
        listOf(PlaybackState.STATE_NONE, PlaybackState.STATE_STOPPED, PlaybackState.STATE_ERROR)
            .forEach { assertNull("state $it", mapMedia(raw(state = it))) }
    }

    @Test fun `missing artist is empty`() = assertEquals("", map(raw(artist = null)).artist)

    @Test fun `paused does not advance whatever speed is reported`() {
        val m = map(raw(state = PlaybackState.STATE_PAUSED, speed = 1f))
        assertFalse(m.isPlaying)
        assertEquals(0f, m.playback.speed, 0f)
        assertEquals(5_000, m.playback.at(60_000))
    }

    @Test fun `buffering and skipping count as playing with speed 0`() {
        listOf(
            PlaybackState.STATE_BUFFERING, PlaybackState.STATE_SKIPPING_TO_NEXT,
            PlaybackState.STATE_SKIPPING_TO_PREVIOUS, PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM,
        ).forEach {
            val m = map(raw(state = it))
            assertTrue("state $it", m.isPlaying)
            assertEquals("state $it", 0f, m.playback.speed, 0f)
        }
    }

    @Test fun `playback speed is kept`() =
        assertEquals(1.5f, map(raw(speed = 1.5f)).playback.speed, 0f)

    @Test fun `actions become capabilities`() {
        val none = map(raw(actions = 0))
        assertFalse(none.canSkipNext || none.canSkipPrevious || none.canSeek)
        val all = map(
            raw(
                actions = PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or
                    PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_SEEK_TO,
            ),
        )
        assertTrue(all.canPlayPause && all.canSkipNext && all.canSkipPrevious && all.canSeek)
        assertTrue(map(raw(actions = PlaybackState.ACTION_SKIP_TO_NEXT)).canSkipNext)
        assertFalse(map(raw(actions = PlaybackState.ACTION_SKIP_TO_NEXT)).canSkipPrevious)
    }

    @Test fun `separate play and pause actions allow play pause`() {
        assertTrue(map(raw(actions = PlaybackState.ACTION_PAUSE)).canPlayPause)
        val paused = raw(state = PlaybackState.STATE_PAUSED, actions = PlaybackState.ACTION_PLAY)
        assertTrue(map(paused).canPlayPause)
    }

    @Test fun `unknown duration and position stay harmless`() {
        val m = map(raw(duration = -1, position = -1))
        assertTrue(m.durationMs <= 0)
        assertTrue(m.playback.at(1_000, m.durationMs) >= 0)
    }

    @Test fun `first playing session wins`() = assertEquals(
        "b",
        selectSession(listOf(candidate("a"), candidate("b", true), candidate("c", true)), "a"),
    )

    @Test fun `otherwise the current session is kept`() =
        assertEquals("b", selectSession(listOf(candidate("a"), candidate("b")), "b"))

    @Test fun `otherwise the first`() {
        assertEquals("a", selectSession(listOf(candidate("a"), candidate("b")), "gone"))
        assertEquals("a", selectSession(listOf(candidate("a"), candidate("b")), null))
    }

    @Test fun `no sessions`() = assertNull(selectSession(emptyList(), "a"))

    @Test fun `accent keeps the hue within the limits`() {
        assertEquals("saturation", 0xFFFF4040.toInt(), accent { RED })
        assertEquals("value", 0xFF3030BF.toInt(), accent { argb(0x000050) })
        assertEquals("both fine already", argb(0xE0A080), accent { argb(0xE0A080) })
    }

    @Test fun `art without colour has a neutral accent`() {
        val neutral = argb(0xD1D1D6)
        listOf(0x000000, 0x808080, 0xFFFFFF, 0x8A8278).forEach { rgb ->
            assertEquals(Integer.toHexString(rgb), neutral, accent { argb(rgb) })
        }
        assertEquals("transparent", neutral, accent { 0x00FF0000 })
    }

    @Test fun `small vivid area beats a large dull one`() {
        val art = accent { i -> if (i % SIZE < SIZE / 8) argb(0xE0A080) else argb(0x707478) }
        assertEquals(argb(0xE0A080), art)
    }

    @Test fun `reds on both sides of the hue origin count as one`() {
        // Hues 350 and 10 against more green than either of them. Bands, 14 + 14 + 22 rows.
        val art = accent { i ->
            when (i / SIZE) {
                in 0..13 -> argb(0xFF002B)
                in 14..27 -> argb(0xFF2B00)
                else -> argb(0x00FF00)
            }
        }
        assertEquals(0xFF, art shr 16 and 0xFF)
        assertTrue(art shr 8 and 0xFF < 0x60)
    }

    @Test fun `accent of tiny art`() =
        assertEquals(0xFFFF4040.toInt(), accentOf(intArrayOf(RED), 1, 1))

    private fun accent(pixel: (Int) -> Int) = accentOf(IntArray(SIZE * SIZE, pixel), SIZE, SIZE)

    private fun argb(rgb: Int) = 0xFF000000.toInt() or rgb

    private fun candidate(id: String, playing: Boolean = false) = SessionCandidate(id, playing)

    private companion object {
        const val SIZE = 50
        const val RED = 0xFFFF0000.toInt()
    }
}
