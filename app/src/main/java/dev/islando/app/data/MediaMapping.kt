package dev.islando.app.data

import android.media.session.PlaybackState
import dev.islando.app.core.IslandImage
import dev.islando.app.core.MediaSnapshot
import dev.islando.app.core.PlaybackPosition
import kotlin.math.roundToInt

data class RawMedia(
    val sessionId: String,
    val packageName: String,
    val title: String?,
    val artist: String?,
    val durationMs: Long,
    /** `PlaybackState.STATE_*` */
    val playbackState: Int,
    val positionMs: Long,
    val positionUpdatedAtMs: Long,
    val speed: Float,
    /** `PlaybackState.ACTION_*` bits */
    val actions: Long,
    val art: IslandImage? = null,
    val accentArgb: Int? = null,
)

/** Null when there is nothing worth showing: blank title, or state none, stopped or error. */
fun mapMedia(raw: RawMedia): MediaSnapshot? {
    val title = raw.title?.trim().orEmpty()
    if (title.isEmpty() || raw.playbackState in INACTIVE_STATES) return null

    fun can(actions: Long) = raw.actions and actions != 0L
    val durationMs = raw.durationMs.coerceAtLeast(0)
    return MediaSnapshot(
        sessionId = raw.sessionId,
        packageName = raw.packageName,
        title = title,
        artist = raw.artist?.trim().orEmpty(),
        art = raw.art,
        isPlaying = isPlayingState(raw.playbackState),
        durationMs = durationMs,
        playback = PlaybackPosition(
            positionMs = raw.positionMs.coerceAtLeast(0),
            updatedAtMs = raw.positionUpdatedAtMs,
            speed = if (raw.playbackState in ADVANCING_STATES) raw.speed else 0f,
        ),
        canPlayPause = can(
            PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE,
        ),
        canSkipPrevious = can(PlaybackState.ACTION_SKIP_TO_PREVIOUS),
        canSkipNext = can(PlaybackState.ACTION_SKIP_TO_NEXT),
        canSeek = durationMs > 0 && can(PlaybackState.ACTION_SEEK_TO),
        accentArgb = raw.accentArgb,
    )
}

/** True also while buffering or skipping, so that a track change does not look like a pause. */
internal fun isPlayingState(playbackState: Int): Boolean =
    playbackState in ADVANCING_STATES || playbackState in WAITING_STATES

data class SessionCandidate(val sessionId: String, val isPlaying: Boolean)

/** [candidates] are in system priority order. */
fun selectSession(candidates: List<SessionCandidate>, currentId: String?): String? {
    val selected = candidates.firstOrNull { it.isPlaying }
        ?: candidates.firstOrNull { it.sessionId == currentId }
        ?: candidates.firstOrNull()
    return selected?.sessionId
}

/**
 * The dominant lively colour of an image, bright enough to be read on black. [pixels] are ARGB, row by
 * row. A pixel counts by its saturation * value, which is simply its largest channel difference.
 */
internal fun accentOf(pixels: IntArray, width: Int, height: Int): Int {
    val weights = FloatArray(HUE_BUCKETS)
    val sums = Array(HUE_BUCKETS) { FloatArray(3) }
    var samples = 0
    for (y in 0 until height step (height / ACCENT_GRID).coerceAtLeast(1)) {
        for (x in 0 until width step (width / ACCENT_GRID).coerceAtLeast(1)) {
            samples++
            val pixel = pixels[y * width + x]
            if (pixel ushr 24 < 128) continue
            val rgb = FloatArray(3) { (pixel shr (16 - 8 * it) and 0xFF) / 255f }
            val weight = rgb.max() - rgb.min()
            if (weight < MIN_CHROMA) continue
            val bucket = hueBucket(rgb)
            weights[bucket] += weight
            for (i in rgb.indices) sums[bucket][i] += rgb[i] * weight
        }
    }
    val best = weights.indices.maxBy { weights[it] }
    if (weights[best] <= samples * MIN_ACCENT_SHARE) return NEUTRAL_ACCENT
    return liftedArgb(FloatArray(3) { sums[best][it] / weights[best] })
}

/** The first bucket is centred on red, where the hue circle starts and ends. */
private fun hueBucket(rgb: FloatArray): Int {
    val (r, g, b) = rgb
    val max = rgb.max()
    val chroma = max - rgb.min()
    val sextant = when (max) {
        r -> (g - b) / chroma
        g -> (b - r) / chroma + 2f
        else -> (r - g) / chroma + 4f
    }
    return (sextant / 6f * HUE_BUCKETS).roundToInt().mod(HUE_BUCKETS)
}

/** Keeps the hue; limits the HSV saturation and raises the HSV value. */
private fun liftedArgb(rgb: FloatArray): Int {
    val max = rgb.max()
    val chroma = max - rgb.min()
    val saturation = (chroma / max).coerceAtMost(MAX_ACCENT_SATURATION)
    val value = max.coerceAtLeast(MIN_ACCENT_VALUE)
    return rgb.fold(0xFF) { argb, channel ->
        val lifted = value * (1f - saturation * (max - channel) / chroma)
        (argb shl 8) or (lifted * 255f).roundToInt()
    }
}

private const val ACCENT_GRID = 24
private const val HUE_BUCKETS = 12

/** Below this a pixel is grey to the eye. */
private const val MIN_CHROMA = 0.12f

/** Mean weight per sample that a hue needs; a small vivid logo on a grey cover passes. */
private const val MIN_ACCENT_SHARE = 0.02f
private const val MAX_ACCENT_SATURATION = 0.75f
private const val MIN_ACCENT_VALUE = 0.75f
private const val NEUTRAL_ACCENT = 0xFFD1D1D6.toInt()

private val INACTIVE_STATES = setOf(
    PlaybackState.STATE_NONE,
    PlaybackState.STATE_STOPPED,
    PlaybackState.STATE_ERROR,
)

private val ADVANCING_STATES = setOf(
    PlaybackState.STATE_PLAYING,
    PlaybackState.STATE_FAST_FORWARDING,
    PlaybackState.STATE_REWINDING,
)

private val WAITING_STATES = setOf(
    PlaybackState.STATE_BUFFERING,
    PlaybackState.STATE_CONNECTING,
    PlaybackState.STATE_SKIPPING_TO_PREVIOUS,
    PlaybackState.STATE_SKIPPING_TO_NEXT,
    PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM,
)
