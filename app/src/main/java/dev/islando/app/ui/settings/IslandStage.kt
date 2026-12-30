package dev.islando.app.ui.settings

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.islando.app.core.IslandController
import dev.islando.app.core.IslandGeometry
import dev.islando.app.core.IslandUiState
import dev.islando.app.core.PxRect
import dev.islando.app.core.atCamera
import dev.islando.app.ui.family.Family
import dev.islando.app.ui.family.FamilyColors
import dev.islando.app.ui.family.FamilyMotion
import dev.islando.app.ui.family.FamilyRadius
import dev.islando.app.ui.family.softShadow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull

/** Even around the bare camera the waves are capsules, not circles. */
private val MIN_CORE_WIDTH = 104.dp

/** What scrolls below the waves fades out here, so that nothing is cut off beside them. */
private val FADE = 28.dp

/** Less than a pixel. */
private val STEP = 0.2.dp

/** The list gets the room; in the guide even an open player ends above the text. */
internal enum class StageSize(val height: Dp) { LIST(82.dp), HOME(112.dp), GUIDE(168.dp) }

/** Also while the bar is hidden, so that nothing moves when it goes. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun statusBarHeight(): Dp = WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding()

@Composable
internal fun stageHeight(size: StageSize): Dp =
    statusBarHeight() + size.height

/** The real island lies on these waves, which spread from it and follow its size. The last one reaches the sides and [size]. */
@Composable
internal fun IslandStage(controller: IslandController, size: StageSize) {
    val height = animateDpAsState(stageHeight(size), FamilyMotion.flow(STEP), label = "stage")
    val statusBar = statusBarHeight()
    val pills = remember(controller) {
        combine(controller.geometry, controller.uiState, ::pillBounds).filterNotNull().distinctUntilChanged()
    }
    val geometry by controller.geometry.collectAsStateWithLifecycle()
    val practice by controller.practice.collectAsStateWithLifecycle()
    val light = rememberWaveLight(practice)
    val pill by pills.collectAsStateWithLifecycle(geometry?.anchor)

    val page = Family.colors.background
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val right = maxWidth
        val density = LocalDensity.current
        // On its side or in a split screen the camera is not above this surface.
        val core = pill.takeIf { constraints.maxWidth == geometry?.screenWidthPx }
        Box(
            Modifier
                .layout { measurable, constraints ->
                    val bottom = height.value.roundToPx()
                    val placeable = measurable.measure(Constraints.fixed(constraints.maxWidth, bottom))
                    layout(placeable.width, bottom) { placeable.place(0, 0) }
                }
                .drawBehind {
                    val solid = 1f - FADE.toPx() / this.size.height
                    drawRect(Brush.verticalGradient(0f to page, solid to page, 1f to page.copy(alpha = 0f)))
                },
        ) {
            with(density) {
                Waves(
                    centerX = core?.centerX?.toDp() ?: (right / 2),
                    centerY = core?.centerY?.toDp() ?: (statusBar / 2),
                    width = (core?.width?.toDp() ?: 0.dp).coerceAtLeast(MIN_CORE_WIDTH),
                    height = core?.height?.toDp() ?: 28.dp,
                    right = right,
                    bottom = height,
                    light = light,
                )
            }
        }
    }
}

/** Null while a card is open: the waves stay as they are. */
private fun pillBounds(geometry: IslandGeometry?, state: IslandUiState): PxRect? {
    if (geometry == null) return null
    return geometry.frameFor(state.atCamera).bounds.takeIf {
        it.height <= maxOf(geometry.pillHeightPx, geometry.anchor.height)
    }
}

/** Where the waves are. Read only while placing them, so that a moving wave composes nothing. */
@Stable
private class WavePlaces(
    val x: State<Dp>,
    val y: State<Dp>,
    private val width: State<Dp>,
    private val height: State<Dp>,
    private val bottom: State<Dp>,
    private val right: Dp,
    private val count: Int,
) {
    // The last wave touches the sides and the bottom; past the sides its roundness would be cut off.
    fun halfWidth(index: Int): Dp {
        val inner = width.value / 2
        val all = (maxOf(x.value, right - x.value) - inner).coerceAtLeast(0.dp)
        return inner + all * (index + 1) / count
    }

    fun halfHeight(index: Int): Dp {
        val inner = height.value / 2
        val all = (bottom.value - y.value - inner).coerceAtLeast(0.dp)
        return inner + all * (index + 1) / count
    }

    /** The last wave is halfway between a capsule and a surface with round corners; the waves before it lead there. */
    fun roundness(index: Int): Float {
        val flatter = (1f - FamilyRadius.pattern / halfHeight(count - 1)).coerceAtLeast(0f) / 2
        return 1f - flatter * (index + 1) / count
    }

    fun shape(index: Int) = object : Shape {
        override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) =
            Outline.Rounded(RoundRect(size.toRect(), CornerRadius(size.height / 2f * roundness(index))))
    }
}

@Composable
private fun Waves(
    centerX: Dp,
    centerY: Dp,
    width: Dp,
    height: Dp,
    right: Dp,
    bottom: State<Dp>,
    light: WaveLight,
) {
    val c = Family.colors
    val x = animateDpAsState(centerX, FamilyMotion.flow(STEP), label = "x")
    val y = animateDpAsState(centerY, FamilyMotion.flow(STEP), label = "y")
    val w = animateDpAsState(width, FamilyMotion.flow(STEP), label = "width")
    val h = animateDpAsState(height, FamilyMotion.flow(STEP), label = "height")
    val places = remember(x, y, w, h, bottom, right) { WavePlaces(x, y, w, h, bottom, right, c.pattern.size) }
    Box(Modifier.fillMaxSize()) {
        for (i in c.pattern.indices.reversed()) {
            val shape = remember(places) { places.shape(i) }
            Box(
                Modifier
                    .layout { measurable, _ ->
                        val halfWidth = places.halfWidth(i)
                        val halfHeight = places.halfHeight(i)
                        val left = (places.x.value - halfWidth).roundToPx()
                        val top = (places.y.value - halfHeight).roundToPx()
                        val placeable = measurable.measure(
                            Constraints.fixed(
                                (places.x.value + halfWidth).roundToPx() - left,
                                (places.y.value + halfHeight).roundToPx() - top,
                            ),
                        )
                        layout(0, 0) { placeable.place(left, top) }
                    }
                    .softShadow(8.dp, shape)
                    .clip(shape)
                    .wave(c, i, light),
            )
        }
    }
}

private fun Modifier.wave(c: FamilyColors, index: Int, light: WaveLight): Modifier {
    val color = c.pattern[index]
    return background(Brush.verticalGradient(listOf(color, lerp(color, c.backdrop, 0.28f)))).drawBehind {
        val alpha = light.on(index)
        if (alpha > 0f) drawRect(Brush.verticalGradient(c.glow), alpha = alpha)
    }
}
