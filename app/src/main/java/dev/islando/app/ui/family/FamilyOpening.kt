package dev.islando.app.ui.family

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.roundToIntRect

/** Place and picture of a tile, for the page that grows out of it. */
@Stable
internal class TileFace {
    /** In the root of the window. */
    var bounds by mutableStateOf<Rect?>(null)
    var picture: GraphicsLayer? = null
}

/** How far a page is open, and where that puts it. Read only while placing and drawing. */
@Stable
private class Opening(private val progress: () -> Float, private val face: TileFace?, private val head: Dp) {
    val share get() = progress().coerceIn(0f, 1f)

    /** Without a tile the page only fades. */
    val origin get() = face?.bounds
    val picture get() = face?.picture

    /** Of the whole layout, noted when this is measured. */
    var width = 0
    var height = 0

    /** It ends below the stage, so that the title of the page keeps its place at the upper edge all the way. */
    fun Density.bounds(): IntRect {
        val from = origin ?: return IntRect(0, 0, width, height)
        return lerp(from, Rect(0f, head.toPx(), width.toFloat(), height.toFloat()), share).roundToIntRect()
    }

    fun Density.shift() = if (origin == null) 0 else bounds().top - head.roundToPx()

    val shape = object : Shape {
        override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
            val radius = with(density) { FamilyRadius.tile.toPx() } * (1f - share)
            return if (radius <= 0f || origin == null) {
                Outline.Rectangle(size.toRect())
            } else {
                Outline.Rounded(RoundRect(size.toRect(), CornerRadius(radius)))
            }
        }
    }
}

/**
 * The page [open] grows out of its tile and goes back into it when [open] becomes null. [headOf] is the height at which
 * the title of a page begins. A page that is on its way out is told so, and takes no touches; a tap on what is
 * left of it calls [onReopen]. [under] stays composed, so that a page can close without a pause.
 */
@Composable
internal fun <T : Any> OpensFromTile(
    open: T?,
    faceOf: (T) -> TileFace?,
    headOf: @Composable (T) -> Dp,
    onReopen: (T) -> Unit,
    under: @Composable () -> Unit,
    page: @Composable (T, isOpen: Boolean) -> Unit,
) {
    val transition = updateTransition(open, label = "page")
    val progress = transition.animateFloat({ FamilyMotion.flow(PROGRESS_THRESHOLD) }, label = "opening") {
        if (it == null) 0f else 1f
    }
    val behind = Family.colors.background
    val coversAll by remember(transition) { derivedStateOf { progress.value >= 1f } }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                layout(placeable.width, placeable.height) { if (!coversAll) placeable.place(0, 0) }
            }.drawWithContent {
                drawContent()
                // Gone before the page arrives, or a strip of it would vanish at the end.
                val gone = (progress.value - UNDER_FROM) / (UNDER_UNTIL - UNDER_FROM)
                if (gone > 0f) drawRect(behind, alpha = gone.coerceAtMost(1f))
            },
        ) { under() }
        // On its way back it still shows what it was.
        val shown = transition.targetState ?: transition.currentState
        if (shown != null) {
            key(shown) {
                val head = headOf(shown)
                val opening = remember(progress, head) { Opening({ progress.value }, faceOf(shown), head) }
                val isOpen = transition.targetState != null
                val reopen by rememberUpdatedState { onReopen(shown) }
                OpeningPage(opening, if (isOpen) Modifier else Modifier.leaving(opening) { reopen() }) {
                    page(shown, isOpen)
                }
            }
        }
    }
}

@Composable
private fun OpeningPage(opening: Opening, modifier: Modifier, content: @Composable () -> Unit) {
    val c = Family.colors
    val paint = remember { Paint() }
    Box(
        Modifier
            .layout { measurable, constraints ->
                opening.width = constraints.maxWidth
                opening.height = constraints.maxHeight
                val bounds = with(opening) { bounds() }
                val placeable = measurable.measure(Constraints.fixed(bounds.width, bounds.height))
                layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(bounds.left, bounds.top) }
            }
            .then(modifier)
            .graphicsLayer {
                val share = opening.share
                shape = opening.shape
                clip = share < 1f
                // The tile below has a shadow of its own.
                shadowElevation = if (share < 1f) SHADOW.toPx() * (share * 5f).coerceAtMost(1f) else 0f
                ambientShadowColor = Color.Black
                spotShadowColor = Color.Black
                alpha = if (opening.origin == null) share else 1f
            }
            .drawBehind { drawRect(lerp(c.card, c.background, opening.share)) }
            .drawWithContent {
                drawContent()
                drawTile(opening, paint)
            },
    ) {
        Box(
            // Laid out only once, at its full size.
            Modifier.layout { measurable, constraints ->
                val placeable = measurable.measure(Constraints.fixed(opening.width, opening.height))
                layout(constraints.maxWidth, constraints.maxHeight) {
                    val bounds = with(opening) { bounds() }
                    val shift = with(opening) { shift() }
                    placeable.placeWithLayer(-bounds.left, shift - bounds.top) {
                        alpha = ((opening.share - PAGE_FROM) / (PAGE_UNTIL - PAGE_FROM)).coerceIn(0f, 1f)
                    }
                }
            },
        ) { content() }
    }
}

/** What the tile says, until the page has taken over. */
private fun ContentDrawScope.drawTile(opening: Opening, paint: Paint) {
    val alpha = 1f - opening.share / TILE_UNTIL
    val picture = opening.picture ?: return
    if (alpha <= 0f || opening.origin == null || picture.isReleased) return
    paint.alpha = alpha
    drawIntoCanvas { it.saveLayer(size.toRect(), paint) }
    drawLayer(picture)
    drawIntoCanvas { it.restore() }
}

/** Nothing on a page that closes may be switched by accident. */
private fun Modifier.leaving(opening: Opening, onReopen: () -> Unit) = clearAndSetSemantics {}
    .pointerInput(opening) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.type == PointerEventType.Release && opening.share < REOPENS_BELOW) onReopen()
                event.changes.forEach { it.consume() }
            }
        }
    }

private const val PROGRESS_THRESHOLD = 0.001f
private const val TILE_UNTIL = 0.4f
private const val PAGE_FROM = 0.08f
private const val PAGE_UNTIL = 0.6f
private const val UNDER_FROM = 0.5f
private const val UNDER_UNTIL = 0.9f

/** From here on the page looks like its tile again. */
private const val REOPENS_BELOW = 0.1f
private val SHADOW = 8.dp
