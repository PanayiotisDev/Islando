package dev.islando.app.ui.island

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import dev.islando.app.core.IslandGeometry
import dev.islando.app.core.Practice
import dev.islando.app.core.PracticeStep
import dev.islando.app.core.isOpened
import dev.islando.app.core.uiState

private const val HINT_MS = 2_200

/** Until the island has the shape that the finger touches. */
private const val HINT_DELAY_MS = 500

/**
 * A finger that makes the gesture of this step. [isOnIsland]: over the island in its own window, where it is touched.
 * Otherwise below the status bar, the only place where touches arrive then.
 */
@Composable
internal fun GestureHint(practice: Practice, geometry: IslandGeometry, isOnIsland: Boolean, color: Color, edge: Color) {
    val direction = when (practice.step) {
        PracticeStep.NEXT, PracticeStep.REMOVE -> -1f
        PracticeStep.RESTORE -> 1f
        PracticeStep.HOLD -> 0f
        else -> return
    }
    val state = practice.uiState()
    if (practice.isDone || state.isOpened) return
    val pill = geometry.frameFor(state).bounds
    val isNext = practice.step == PracticeStep.NEXT
    val target = if (isNext) geometry.secondFor(state) ?: return else pill
    key(practice.step) {
        val time by rememberInfiniteTransition(label = "finger").animateFloat(
            0f, 1f,
            infiniteRepeatable(tween(HINT_MS, easing = LinearEasing), initialStartOffset = StartOffset(HINT_DELAY_MS)),
            label = "finger",
        )
        Canvas(Modifier.fillMaxSize()) {
            val radius = 8.dp.toPx()
            // Comes down, moves or stays, and lifts.
            val touch = smooth(time / 0.15f) * (1f - smooth((time - 0.75f) / 0.15f))
            val way = smooth((time - 0.2f) / 0.45f)
            val y = if (isOnIsland) target.centerY else maxOf(target.bottom, geometry.contentTopPx) + radius + 3.dp.toPx()
            val reach = 44.dp.toPx() * direction
            val from = when {
                // The circle itself has to be touched.
                isNext -> target.centerX
                // Beside the camera, which would hide it.
                direction == 0f && isOnIsland -> geometry.anchor.right + radius + 3.dp.toPx()
                else -> target.centerX - reach / 2
            }
            // The window can begin beside the edge of the screen, but the camera is always in its middle.
            val start = if (isOnIsland) size.width / 2 + from - geometry.anchor.centerX else from
            val finger = Offset(start + reach * way, y)
            if (direction == 0f) {
                drawCircle(color, radius + 6.dp.toPx() * way, finger, 0.3f * touch * way)
            } else {
                drawLine(color, Offset(start, y), finger, 2.dp.toPx(), StrokeCap.Round, alpha = 0.5f * touch)
            }
            val size = radius * (1.25f - 0.25f * touch)
            drawCircle(edge, size + 1.5.dp.toPx(), finger, touch)
            drawCircle(color, size, finger, touch)
        }
    }
}

internal fun smooth(value: Float): Float {
    val x = value.coerceIn(0f, 1f)
    return x * x * (3 - 2 * x)
}
