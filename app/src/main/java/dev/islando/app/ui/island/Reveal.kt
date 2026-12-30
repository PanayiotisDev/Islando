package dev.islando.app.ui.island

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import dev.islando.app.core.MotionStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first

private val BLUR = 8.dp
private const val MIN_BLUR_PX = 0.5f
private const val SCALE_BEFORE = 0.9f
private const val SCALE_AFTER = 0.94f

/** When content comes in, and how much later its second group. */
internal enum class Entry(val delayMs: Int, val orderDelayMs: Int) {
    /** With an island that is still growing. */
    GROWING(110, 80),

    /** In the place of similar content, so there is nothing to wait for. */
    REPLACING(0, 0),

    /** Into a pill that draws together first. */
    SWITCHING(75, 35),

    /** Into a circle that comes out of the pill, as soon as it no longer covers the text there. */
    BUDDING(45, 0),

    /** Into a card that folds up, just as its own content has faded. */
    FOLDING(50, 30),

    /** Into the pill below that card, unseen. */
    COVERED(180, 0),
}

/** Knows when all [revealed] content has come to rest. */
@Stable
internal class RevealTracker {
    private val running = MutableStateFlow(0)

    suspend fun track(motion: suspend () -> Unit) {
        running.value += 1
        try {
            motion()
        } finally {
            running.value -= 1
        }
    }

    suspend fun awaitRest() {
        // By the next frame, everything started by the current composition is being tracked.
        withFrameNanos {}
        running.first { it == 0 }
    }
}

/** What the container tells the content of one layer. */
@Immutable
internal data class Reveal(
    val isShown: Boolean,
    val tracker: RevealTracker,
    val entry: Entry = Entry.GROWING,
    /** By how many pixels the ends of the island are still short of their final place. */
    val startGap: () -> Float = { 0f },
    val endGap: () -> Float = { 0f },
)

/** For content; the shapes are told with each motion. */
internal val LocalMotionStyle = staticCompositionLocalOf { MotionStyle.ORIGINAL }

internal val LocalReveal = compositionLocalOf { Reveal(isShown = true, tracker = RevealTracker()) }

/**
 * One group of content that sharpens when its layer appears and blurs away when it leaves. Groups
 * with [order] 0 come first, 1 follows a little later. For small groups only: blur is costly.
 */
@Composable
internal fun Modifier.revealed(order: Int = 0, isImmediate: Boolean = false): Modifier {
    val reveal = LocalReveal.current
    val springs = remember { Springs(0f, SCALE_BEFORE) }
    LaunchedEffect(reveal) {
        reveal.tracker.track {
            val isInvisible = springs[0] == 0f
            if (reveal.isShown) {
                if (isInvisible) {
                    springs.snapTo(0f, SCALE_BEFORE)
                    if (!isImmediate) {
                        val wait = reveal.entry.delayMs + order * reveal.entry.orderDelayMs
                        delay((wait * motionScale()).toLong())
                    }
                }
                springs.animateTo(Motion.RevealIn, 1f, 1f)
            } else if (!isInvisible) {
                springs.animateTo(Motion.RevealOut, 0f, SCALE_AFTER)
            }
        }
    }
    return graphicsLayer {
        val shown = springs[0].coerceIn(0f, 1f)
        val blur = BLUR.toPx() * (1f - shown)
        alpha = shown
        scaleX = springs[1]
        scaleY = springs[1]
        renderEffect = if (blur < MIN_BLUR_PX) null else BlurEffect(blur, blur, TileMode.Decal)
    }
}

/** Moves with the right end of the island while that travels to its place. */
@Composable
internal fun Modifier.ridesOnEnd(): Modifier {
    val gap = LocalReveal.current.endGap
    return graphicsLayer { translationX = -gap() }
}

/** The same with the left end, which would cut off content that waited in its place. */
@Composable
internal fun Modifier.ridesOnStart(): Modifier {
    val gap = LocalReveal.current.startGap
    return graphicsLayer { translationX = gap() }
}
