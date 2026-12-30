package dev.islando.app.ui.island

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.islando.app.core.hasSwiped
import dev.islando.app.core.isSwipe
import dev.islando.app.core.onward
import dev.islando.app.core.pulled
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sign

private val TRIGGER_DISTANCE = 24.dp
private val FLING_VELOCITY = 400.dp
private const val HOLD_MS = 250L

/** A banner dragged by this share of its size has faded out completely. */
private const val FADE_SHARE = 0.6f

/** Displacement of the whole island while a banner is being swiped. */
@Stable
internal class SwipeOffset {
    private val offset = Springs(0f, 0f)
    private var width = 1f
    private var height = 1f
    private var exitX = 0f
    private var exitY = 0f

    /** Counts dismissals, so that one restarts the effect that finishes it. */
    var departures by mutableIntStateOf(0)
        private set
    var isLeaving by mutableStateOf(false)
        private set

    fun begin(size: IntSize) {
        width = size.width.toFloat()
        height = size.height.toFloat()
    }

    fun dragBy(dx: Float, dy: Float) {
        if (dx != 0f) offset[0] += dx
        if (dy != 0f) offset[1] = (offset[1] + dy).coerceAtMost(0f)
    }

    /** Returns whether the swipe was far or fast enough to dismiss. */
    fun release(
        horizontal: Boolean,
        velocity: Float,
        minDistance: Float,
        minVelocity: Float,
    ): Boolean {
        val travelled = if (horizontal) offset[0] else offset[1]
        val dismissed = isSwipe(travelled, velocity, minDistance, minVelocity)
        offset.setVelocity(if (horizontal) 0 else 1, if (dismissed) onward(velocity, travelled) else velocity)
        if (dismissed) {
            exitX = if (horizontal) travelled.sign * width * FADE_SHARE else 0f
            exitY = if (horizontal) 0f else -height * FADE_SHARE
            isLeaving = true
            departures++
        }
        return dismissed
    }

    suspend fun springBack() = offset.animateTo(Motion.SwipeBack, 0f, 0f)

    suspend fun leave() = offset.animateTo(Motion.SwipeAway, exitX, exitY)

    fun reset() {
        offset.snapTo(0f, 0f)
        isLeaving = false
    }

    fun GraphicsLayerScope.applyOffset() {
        translationX = offset[0]
        translationY = offset[1]
        val share = max(abs(offset[0]) / width, abs(offset[1]) / height)
        alpha = (1f - share / FADE_SHARE).coerceIn(0f, 1f)
    }
}

/** Follows the finger sideways or up. Must sit outside the layer that [swipe] moves. */
internal fun Modifier.swipeAway(
    swipe: SwipeOffset,
    key: String,
    onRelease: () -> Unit,
    onDismiss: () -> Unit,
) = pointerInput(key) {
    val tracker = VelocityTracker()
    var horizontal: Boolean? = null
    detectDragGestures(
        onDragStart = {
            swipe.begin(size)
            tracker.resetTracking()
            horizontal = null
        },
        onDrag = { change, delta ->
            tracker.addPointerInputChange(change)
            val sideways = horizontal
                ?: (abs(delta.x) > abs(delta.y)).also { if (delta != Offset.Zero) horizontal = it }
            if (sideways) swipe.dragBy(delta.x, 0f) else swipe.dragBy(0f, delta.y)
        },
        onDragEnd = {
            val sideways = horizontal == true
            val velocity = tracker.calculateVelocity()
            val dismissed = swipe.release(
                horizontal = sideways,
                velocity = if (sideways) velocity.x else velocity.y,
                minDistance = if (sideways) size.width / 4f else TRIGGER_DISTANCE.toPx(),
                minVelocity = FLING_VELOCITY.toPx(),
            )
            if (dismissed) onDismiss() else onRelease()
        },
        onDragCancel = onRelease,
    )
}

private enum class Touch { TAP, HOLD, DRAG, CANCELLED }

internal enum class Swipe { LEFT, RIGHT, DOWN }

/**
 * At most one of tap, hold and swipe per touch. [onPull] is told how far a finger that moves sideways
 * has gone. The swipe happens as soon as it has gone far enough, without waiting for it to let go;
 * a slow finger has twice the room to turn back.
 */
internal suspend fun PointerInputScope.detectPress(
    shape: IslandShape,
    onPressedChange: (Boolean) -> Unit,
    onTap: () -> Unit,
    onHold: () -> Unit,
    onPull: (Float) -> Unit,
    onSwipe: (Swipe) -> Unit,
) = awaitEachGesture {
    val down = awaitFirstDown()
    onPressedChange(true)
    try {
        when (withTimeoutOrNull(HOLD_MS) { awaitTapOrDrag(down) } ?: Touch.HOLD) {
            Touch.TAP -> onTap()
            Touch.DRAG -> {
                onPressedChange(false)
                awaitSwipe(down, shape, onPull)?.let(onSwipe)
            }
            Touch.CANCELLED -> Unit
            Touch.HOLD -> {
                onHold()
                // Stays pressed until the opened island takes over, so that it never shrinks between.
                while (currentEvent.changes.any { it.pressed }) awaitPointerEvent()
            }
        }
    } finally {
        onPressedChange(false)
    }
}

private suspend fun AwaitPointerEventScope.awaitTapOrDrag(down: PointerInputChange): Touch {
    while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
        if (change == null || change.isConsumed) return Touch.CANCELLED
        val distance = (change.position - down.position).getDistance()
        if (distance > viewConfiguration.touchSlop) return Touch.DRAG
        if (!change.pressed) {
            // On a busy phone the touch arrives late, and the timeout alone would miss a hold.
            val heldMs = change.uptimeMillis - down.uptimeMillis
            return if (heldMs >= HOLD_MS) Touch.HOLD else Touch.TAP
        }
    }
}

private suspend fun AwaitPointerEventScope.awaitSwipe(
    down: PointerInputChange,
    shape: IslandShape,
    onPull: (Float) -> Unit,
): Swipe? {
    var change = currentEvent.changes.firstOrNull { it.id == down.id } ?: return null
    val limit = TRIGGER_DISTANCE.toPx()
    val tracker = VelocityTracker()
    // Pulled from where the movement was recognised, so that nothing jumps.
    var start: Float? = null
    try {
        while (!change.isConsumed) {
            tracker.addPointerInputChange(change)
            val moved = change.position - down.position
            val isSideways = abs(moved.x) > abs(moved.y)
            if (isSideways && start == null) {
                start = moved.x
                shape.grab()
            }
            start?.let { onPull(pulled(it, moved.x)) }
            val velocity = tracker.calculateVelocity().x
            val fling = FLING_VELOCITY.toPx()
            val isFlick = !change.pressed && abs(onward(velocity, moved.x)) > fling
            val elapsedMs = change.uptimeMillis - down.uptimeMillis
            if (isSideways && (isFlick || hasSwiped(moved.x, elapsedMs, velocity, limit, fling))) {
                shape.release(onward(velocity, moved.x), 0f)
                return if (moved.x < 0f) Swipe.LEFT else Swipe.RIGHT
            }
            if (!change.pressed) {
                shape.release(velocity, 0f)
                // The system may take this one over for its own shade, and then the touch ends consumed.
                return if (!isSideways && moved.y >= limit) Swipe.DOWN else null
            }
            change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return null
        }
        return null
    } finally {
        shape.release(0f, 0f)
    }
}

/** An open card gets smaller under a finger that moves up, and closes once that has gone far enough. */
internal suspend fun PointerInputScope.detectUpwardSwipe(shape: IslandShape, onSwipe: () -> Unit) {
    val tracker = VelocityTracker()
    var travelled = 0f
    var isDone = false
    fun closeIf(velocity: Float, flick: Float) {
        if (isDone || travelled >= 0f) return
        // What the finger needed to be recognised counts too, as it does on the pill.
        val limit = TRIGGER_DISTANCE.toPx() - viewConfiguration.touchSlop
        if (!isSwipe(travelled, flick, limit, FLING_VELOCITY.toPx())) return
        isDone = true
        shape.release(0f, onward(velocity, travelled))
        onSwipe()
    }
    detectVerticalDragGestures(
        onDragStart = {
            tracker.resetTracking()
            travelled = 0f
            isDone = false
            shape.grab()
        },
        onDragEnd = {
            val velocity = tracker.calculateVelocity().y
            closeIf(velocity, flick = velocity)
            shape.release(0f, velocity)
        },
        onDragCancel = { shape.release(0f, 0f) },
    ) { change, delta ->
        tracker.addPointerInputChange(change)
        travelled += delta
        if (!isDone) {
            shape.lift((-travelled).coerceAtLeast(0f))
            closeIf(tracker.calculateVelocity().y, flick = 0f)
        }
    }
}
