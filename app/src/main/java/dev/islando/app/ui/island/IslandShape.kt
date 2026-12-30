package dev.islando.app.ui.island

import androidx.compose.animation.core.FloatSpringSpec
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import dev.islando.app.core.IslandFrame
import dev.islando.app.core.IslandGeometry
import dev.islando.app.core.IslandUiState
import dev.islando.app.core.MotionStyle
import dev.islando.app.core.PxRect
import dev.islando.app.core.atCamera
import dev.islando.app.core.followed
import dev.islando.app.core.isOpened
import dev.islando.app.core.others
import dev.islando.app.core.second
import dev.islando.app.ui.theme.IslandTheme
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** How far a pressed island grows on each side and at the bottom. The window reserves 4 dp. */
private const val SWELL_DP = 3f

/** Share of the corner radius by which the curve eases into the straight edges. */
private const val CORNER_SMOOTHING = 0.6f
private const val MIN_SMOOTHING = 0.01f

private const val RIM_DP = 0.5f

/** The island has its own colour once it is this much wider than the camera on both sides. */
private const val GROWN_DP = 5f

/** Width to which the pill draws together while another app takes it, and for how long. */
private const val SQUEEZED = 0.8f
private const val SQUEEZE_MS = 80

/** The circle hangs on to the pill by a neck up to this distance; at rest it is 5 dp away. */
private const val NECK_DP = 4f
private const val NECK_ANGLE = 0.87f

/** Lets the old card get out of the way first. */
private const val SWAP_DELAY_MS = 50

/** The circle leaves the pill once a closing card reaches out less than this on each side. */
private const val CIRCLE_ROOM_DP = 36

/** How far the finger can take the right end of the pill, the circle, and the lower edge of a card. */
private const val END_PULL_DP = 56f
private const val CIRCLE_PULL_DP = 36f
private const val MAX_LIFT = 0.8f

/** The content of the circle is gone once it has moved this far. */
private const val CIRCLE_FADE_DP = 22f

/** A card that is pushed up gets narrower on each side by this share. */
private const val LIFT_SQUEEZE = 0.7f

/** Free space below the content of a card. The content shrinks so that no more than this is used up. */
private const val CARD_PADDING_DP = 12f

/** Where a swipe does nothing, the island gives way by half as much. */
private const val RESISTANCE = 0.5f
private const val MAX_THROW_DP = 700f

/** Hangs below the camera, unlike the pills beside it. */
internal val IslandUiState.isCard: Boolean
    get() = isOpened || this is IslandUiState.NotificationPeek || this == IslandUiState.Succeeded

/** Whose content is in the pill, if it belongs to an activity. */
internal val IslandUiState.pillId: String?
    get() = when (this) {
        is IslandUiState.CompactMedia -> media.id
        is IslandUiState.CompactLive -> activity.id
        else -> null
    }

/** The shape of the island. All target frames are symmetric, so left and right share one half width. */
@Stable
internal class IslandShape(private var geometry: IslandGeometry) {
    private val springs = geometry.frameFor(IslandUiState.Idle).run {
        Springs(bounds.width / 2f, bounds.bottom, cornerRadiusPx, 0f)
    }

    /** The upper edge, which may run ahead. */
    private val head = Springs(geometry.frameFor(IslandUiState.Idle).bounds.top)

    /** Separate from the frame, so that a held island flows on into the opening motion. */
    private val swell = Springs(0f)

    /** What the finger adds: the right end moved out, the circle moved into the pill, the lower edge lifted. */
    private val pull = Springs(0f, 0f, 0f)
    private val held = FloatArray(3)

    /** Set while a finger moves the island. */
    var isPulled by mutableStateOf(false)
        private set

    /** Counts, because a quick finger can come and go within one frame. */
    var releases by mutableIntStateOf(0)
        private set
    private var showsCard = false
    private var pillId: String? = null
    private var style = MotionStyle.ORIGINAL

    /** 0 while the second circle hides behind the end of the pill, 1 in its place beside it. */
    private val split = Springs(0f)
    private var circleRadius = 0f
    private var circleGap = 0f

    /**
     * Whose circle it is. Null while one goes into the pill, which it does before another comes out,
     * so that neither content is ever seen on top of the pill.
     */
    var circleId by mutableStateOf<String?>(null)
        private set

    var isPressed by mutableStateOf(false)

    /** Current growth under the finger in pixels. */
    val swellPx: Float get() = swell[0]

    /** The camera stays covered. */
    val endPull: Float
        get() = pull[0].coerceAtLeast(min(0f, geometry.anchor.width / 2f - springs[0] - springs[3]))
    private val lift: Float
        get() = pull[2].coerceIn(0f, max(0f, springs[1] - head[0] - geometry.pillHeightPx))
    private val restingHalfWidth get() = springs[0] + swell[0] + endPull / 2f
    private val halfWidth get() = restingHalfWidth - lift * LIFT_SQUEEZE
    private val top get() = head[0]

    /** From the axis; not 0 only for a card on its way out of the circle. */
    val centerX get() = springs[3] + endPull / 2f
    private val bottom get() = springs[1] + swell[0] - lift
    private val maxRadius get() = min(halfWidth, (bottom - top) / 2f).coerceAtLeast(0f)
    private val radius get() = (springs[2] + swell[0]).coerceIn(0f, maxRadius)

    /** By how many pixels each end is still short of [bounds]. */
    fun startGapTo(bounds: PxRect) = bounds.width / 2f - springs[0] + springs[3]
    fun endGapTo(bounds: PxRect) = bounds.width / 2f - springs[0] - springs[3]

    /** Relative to [centerX]. */
    val secondCenterX get() = halfWidth - circleHeight + shownSplit * circleTravel

    /** Half the height of the circle. It never sticks out of a pill that goes into the camera or comes out of it. */
    private val circleHeight get() = if (showsCard) circleRadius else min(circleRadius, (bottom - top) / 2f)
    private val circleTravel get() = 2f * circleRadius + circleGap
    private val shownSplit: Float
        get() = if (circleTravel > 0f) (split[0] - pull[1] / circleTravel).coerceAtLeast(0f) else split[0]

    /** Gone before it would lie on the content of the pill. */
    val secondAlpha get() = (1f - pull[1] / (CIRCLE_FADE_DP * geometry.density)).coerceIn(0f, 1f)

    private val clip = RoundClip()
    private val neck = Path()
    private val outline = Path()
    private val androidOutline = outline.asAndroidPath()

    /**
     * [isCovered] is true while a card closes on top of the pill. [folds] is true for that card: its
     * upper edge hurries ahead, so that card and pill look like one shape almost from the start.
     */
    suspend fun moveTo(
        state: IslandUiState,
        geometry: IslandGeometry,
        style: MotionStyle,
        closing: FloatSpringSpec = Motion.Close,
        isCovered: Boolean = false,
        folds: Boolean = false,
    ) {
        val frame = geometry.frameFor(state)
        val recalibrated = geometry != this.geometry
        val leavesCard = showsCard
        this.geometry = geometry
        this.style = style
        showsCard = state.isCard
        val changesHands = style == MotionStyle.ELASTIC && !isCovered && pillId != null && state.pillId != null && state.pillId != pillId
        pillId = state.pillId
        if (recalibrated && !springs.isMoving) {
            // The pill must follow the sliders directly.
            place(frame)
            return
        }
        val bounds = frame.bounds
        val grows = bounds.width * bounds.height > springs[0] * 2f * (springs[1] - top)
        val spec = when {
            changesHands -> Motion.Release
            showsCard && grows -> Motion.Open
            showsCard || leavesCard -> closing
            grows -> Motion.SmallIn
            else -> Motion.SmallOut
        }
        coroutineScope {
            launch { head.animateTo(if (folds) Motion.Rise else spec, bounds.top) }
            if (changesHands) {
                springs.animateFor(
                    SQUEEZE_MS, Motion.Squeeze,
                    bounds.width / 2f * SQUEEZED, bounds.bottom, frame.cornerRadiusPx, 0f,
                )
            }
            springs.animateTo(spec, bounds.width / 2f, bounds.bottom, frame.cornerRadiusPx, 0f)
        }
    }

    /** A new circle comes out after [awaitRoom]. */
    suspend fun moveSecond(
        state: IslandUiState,
        geometry: IslandGeometry,
        style: MotionStyle,
        awaitRoom: suspend () -> Unit,
    ) {
        this.style = style
        val buds = style == MotionStyle.ELASTIC
        val circle = geometry.secondFor(state)
        if (circle != null) {
            circleRadius = circle.width / 2f
            circleGap = circle.left - geometry.frameFor(state).bounds.right
        }
        val id = state.second?.id
        var isSwap = false
        if (id != circleId) {
            isSwap = id != null && split[0] > 0f
            circleId = null
            // Not needed if it is away already, nor if it goes for good, which the end of this does.
            if (isSwap) split.animateTo(if (buds) Motion.BudIn else Motion.SplitSwap, 0f)
            if (id != null) awaitRoom()
            circleId = id
        }
        split.animateTo(
            if (isSwap && buds) Motion.BudOut else if (circle != null) Motion.SplitIn else Motion.SplitOut,
            if (circle != null) 1f else 0f,
        )
    }

    /** Swells while pressed. When a hold opens the island, the swelling melts into that motion. */
    suspend fun followPress(isOpening: Boolean) {
        val target = if (isPressed && !isOpening) SWELL_DP * geometry.density else 0f
        swell.animateTo(if (isOpening) Motion.Open else Motion.Press, target)
    }

    fun grab() {
        for (i in held.indices) held[i] = pull[i]
        isPulled = true
    }

    /** [distance] is that of the finger. Without [gives] there is nothing to be done to the left. */
    fun pullEnd(distance: Float, gives: Boolean) {
        val density = geometry.density
        pull[0] = held[0] + when {
            distance > 0f -> followed(distance * RESISTANCE, geometry.stretchRoomPx)
            gives -> followed(distance, END_PULL_DP * density)
            else -> followed(distance * RESISTANCE, SWELL_DP * density)
        }
    }

    fun pullCircle(distance: Float) {
        pull[1] = held[1] + followed(distance, CIRCLE_PULL_DP * geometry.density)
    }

    fun lift(distance: Float) {
        pull[2] = held[2] + followed(distance, (springs[1] - head[0] - geometry.pillHeightPx) * MAX_LIFT)
    }

    /** [velocityX] and [velocityY] of the finger carry on in the way back. */
    fun release(velocityX: Float, velocityY: Float) {
        if (!isPulled) return
        val limit = MAX_THROW_DP * geometry.density
        fun hand(index: Int, velocity: Float) {
            if (pull[index] != held[index]) pull.setVelocity(index, velocity.coerceIn(-limit, limit))
        }
        hand(0, velocityX)
        hand(1, -velocityX)
        hand(2, -velocityY)
        isPulled = false
        releases++
    }

    suspend fun letGo() {
        if (!isPulled) pull.animateTo(Motion.LetGo, 0f, 0f, 0f)
    }

    fun resetToAnchor(geometry: IslandGeometry) {
        this.geometry = geometry
        showsCard = false
        pillId = null
        place(geometry.frameFor(IslandUiState.Idle))
    }

    /** Lies on the pill or on its circle, ready to grow out of it. */
    fun startAt(bounds: PxRect, geometry: IslandGeometry) {
        this.geometry = geometry
        showsCard = false
        place(IslandFrame(bounds, bounds.height / 2f), bounds.centerX - geometry.anchor.centerX)
    }

    private fun place(frame: IslandFrame, centerX: Float = 0f) = with(frame.bounds) {
        head.snapTo(top)
        springs.snapTo(width / 2f, bottom, frame.cornerRadiusPx, centerX)
    }

    fun DrawScope.drawShape(axisFraction: Float) {
        val look = IslandTheme.look
        val rim = look.rim
        if (rim != null) drawBody(axisFraction, grown(rim), inset = 0f)
        drawBody(axisFraction, grown(look.fill), inset = if (rim == null) 0f else RIM_DP * geometry.density)
    }

    /** Whatever its colour, the island comes out of a black camera and goes back into it. */
    private fun grown(color: Color): Color {
        if (color == Color.Black) return color
        val share = (halfWidth - geometry.anchor.width / 2f) / (GROWN_DP * geometry.density)
        return lerp(Color.Black, color, share.coerceIn(0f, 1f))
    }

    /** On another colour than black the camera gets a clean edge. */
    fun DrawScope.drawCamera(axisFraction: Float) {
        if (IslandTheme.look.fill == Color.Black) return
        val camera = geometry.anchor
        drawCircle(Color.Black, camera.width / 2f, Offset(size.width / 2f + axisFraction, camera.centerY))
    }

    private fun DrawScope.drawBody(axisFraction: Float, color: Color, inset: Float) {
        val axis = size.width / 2f + axisFraction + centerX
        val shown = shownSplit
        if (shown > 0f) {
            val circle = circleHeight * (0.7f + 0.3f * shown.coerceAtMost(1f))
            drawCircle(color, (circle - inset).coerceAtLeast(0f), Offset(axis + secondCenterX, top + circleHeight))
            if (style == MotionStyle.ELASTIC && !showsCard) drawNeck(axis, circle, color, inset)
        }
        val corner = radius
        // Zero for a pill, whose ends stay plain half circles.
        val smoothing = if (corner < 1f) 0f else min(CORNER_SMOOTHING, maxRadius / corner - 1f)
        if (smoothing < MIN_SMOOTHING) {
            drawRoundRect(
                color = color,
                topLeft = Offset(axis - halfWidth + inset, top + inset),
                size = Size((halfWidth - inset) * 2f, bottom - top - inset * 2f),
                cornerRadius = CornerRadius((corner - inset).coerceAtLeast(0f)),
            )
        } else {
            androidOutline.setSmoothRect(
                axis - halfWidth + inset, top + inset, axis + halfWidth - inset, bottom - inset, corner - inset, smoothing,
            )
            drawPath(outline, color)
        }
    }

    /** Like between two drops: wide while the circle leaves the pill, then thinner until it tears. */
    private fun DrawScope.drawNeck(axis: Float, circle: Float, color: Color, inset: Float) {
        val end = radius
        val from = axis + halfWidth - end
        val to = axis + secondCenterX
        val distance = to - from
        val gap = distance - end - circle
        val reach = NECK_DP * geometry.density
        if (gap >= reach || distance <= end - circle) return
        // Wide enough to bridge the crease where the two overlap.
        val crease = acos((0.93f * distance / (end + circle)).coerceIn(0f, 1f))
        val angle = max(NECK_ANGLE * (1f - gap / reach).coerceAtMost(1f), crease)
        val x1 = from + end * cos(angle)
        val x2 = to - circle * cos(angle)
        if (x2 <= x1) return
        val y = top + circleHeight
        val y1 = end * sin(angle) - inset
        val y2 = circle * sin(angle) - inset
        if (y1 <= 0f || y2 <= 0f) return
        // Never so far in that the two sides would cross.
        val pull = min((x2 - x1) / 2f, 0.9f * min(y1, y2) / cos(angle))
        val dx = pull * sin(angle)
        val dy = pull * cos(angle)
        neck.rewind()
        neck.moveTo(x1, y - y1)
        neck.cubicTo(x1 + dx, y - y1 + dy, x2 - dx, y - y2 + dy, x2, y - y2)
        neck.lineTo(x2, y + y2)
        neck.cubicTo(x2 - dx, y + y2 - dy, x1 + dx, y + y1 - dy, x1, y + y1)
        neck.close()
        drawPath(neck, color)
    }

    /** Lets the content give way with the shape. A card gets smaller, a pill is emptied from its right end. */
    fun GraphicsLayerScope.applyPull(axisFraction: Float) {
        val lift = lift
        val end = endPull
        if (lift == 0f && end >= 0f) {
            alpha = 1f
            scaleX = 1f
            scaleY = 1f
            return
        }
        val height = springs[1] - head[0]
        val fits = (height - lift) / (height - CARD_PADDING_DP * geometry.density).coerceAtLeast(1f)
        val scale = min(halfWidth / restingHalfWidth, fits).coerceIn(0f, 1f)
        val axis = size.width / 2f + axisFraction + centerX
        transformOrigin = TransformOrigin(axis / size.width, top / size.height)
        scaleX = scale
        scaleY = scale
        alpha = (1f - lift / (springs[1] - head[0]) + min(0f, end) / (END_PULL_DP * geometry.density)).coerceIn(0f, 1f)
    }

    /**
     * Clips to plain round corners even where the shape has smoothed ones: they hardly differ, no
     * content rests there, and unlike a free path they are cheap to clip on every frame.
     */
    fun ContentDrawScope.drawClipped(axisFraction: Float) {
        val axis = size.width / 2f + axisFraction + centerX
        with(clip) { drawInside(axis - halfWidth, top, axis + halfWidth, bottom, radius) }
    }
}

/** One card below the pill, with its own shape so that two can pass each other. */
@Stable
internal class Sheet(id: String, geometry: IslandGeometry) {
    var id by mutableStateOf(id)
    val shape = IslandShape(geometry)

    /** Its activity gets the pill, so the card turns into it, lying on top of the old one. */
    fun foldsInto(state: IslandUiState) = state.loweredId == null && state.pillId == id
}

/**
 * The card below the pill while other activities keep the pill. It grows out of what was held and
 * folds into the pill. When another takes its place, the original style only changes the content;
 * the other one sends it up into the pill while the new one comes out from behind it.
 */
@Stable
internal class LoweredCard {
    private var last: IslandUiState = IslandUiState.Idle

    /** The one in front comes last. */
    var sheets by mutableStateOf(emptyList<Sheet>())
        private set

    suspend fun moveTo(
        state: IslandUiState,
        geometry: IslandGeometry,
        style: MotionStyle,
        reveals: RevealTracker,
    ) = coroutineScope {
        val before = last
        last = state
        val id = state.loweredId
        val isSwap = id != null && before.loweredId != null && before.loweredId != id
        if (isSwap && style == MotionStyle.ORIGINAL) sheets.last().id = id
        if (id != null && sheets.none { it.id == id }) {
            val fromCircle = before.second?.id == id
            val origin = geometry.secondFor(before).takeIf { fromCircle }
                ?: geometry.frameFor(before.atCamera).bounds
            sheets = listOf(Sheet(id, geometry).apply { shape.startAt(origin, geometry) }) + sheets
        }
        for (sheet in sheets) launch {
            if (sheet.id == id) {
                if (isSwap && style == MotionStyle.ELASTIC) delay((SWAP_DELAY_MS * motionScale()).toLong())
                sheet.shape.moveTo(state, geometry, style)
            } else {
                val folds = sheet.foldsInto(state)
                val closing = if (id != null) Motion.SwapOut else Motion.Close
                sheet.shape.moveTo(state.atCamera, geometry, style, closing, folds = folds)
                // Until then the same content has appeared in the pill below it.
                if (folds) reveals.awaitRest()
                sheets = sheets - sheet
            }
        }
    }

    /** Returns once the closing card is hardly wider than [pill]. */
    suspend fun awaitRoomBeside(pill: PxRect, geometry: IslandGeometry) {
        val margin = CIRCLE_ROOM_DP * geometry.density
        snapshotFlow { sheets.all { it.shape.endGapTo(pill) > -margin } }.first { it }
    }
}

/** Whose card hangs below the pill. */
internal val IslandUiState.loweredId: String?
    get() = when {
        others.isEmpty() -> null
        this is IslandUiState.ExpandedMedia -> media.id
        this is IslandUiState.ExpandedLive -> activity.id
        else -> null
    }

/**
 * Rounded rectangle whose curvature sets in gradually: at each corner a Bezier curve, an arc and
 * another Bezier curve. Needs (1 + [smoothing]) * [radius] on every half side.
 */
private fun android.graphics.Path.setSmoothRect(
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    radius: Float,
    smoothing: Float,
) {
    val angle = 45f * smoothing
    val radians = angle * PI.toFloat() / 180f
    val sweep = 90f - 2f * angle
    val box = 2f * radius

    // Distances of the curve's points from the corner along the edge; depth is that of the arc's
    // ends from the edge.
    val start = (1f + smoothing) * radius
    val arc = radius * (1f - sin(radians))
    val depth = radius * (1f - cos(radians))
    val near = arc + radius * tan(radians / 2f) * cos(radians)
    val far = near + (start - near) / 3f

    rewind()
    moveTo(left + start, top)
    lineTo(right - start, top)
    cubicTo(right - far, top, right - near, top, right - arc, top + depth)
    arcTo(right - box, top, right, top + box, 270f + angle, sweep, false)
    cubicTo(right, top + near, right, top + far, right, top + start)
    lineTo(right, bottom - start)
    cubicTo(right, bottom - far, right, bottom - near, right - depth, bottom - arc)
    arcTo(right - box, bottom - box, right, bottom, angle, sweep, false)
    cubicTo(right - near, bottom, right - far, bottom, right - start, bottom)
    lineTo(left + start, bottom)
    cubicTo(left + far, bottom, left + near, bottom, left + arc, bottom - depth)
    arcTo(left, bottom - box, left + box, bottom, 90f + angle, sweep, false)
    cubicTo(left, bottom - near, left, bottom - far, left, bottom - start)
    lineTo(left, top + start)
    cubicTo(left, top + far, left, top + near, left + depth, top + arc)
    arcTo(left, top, left + box, top + box, 180f + angle, sweep, false)
    cubicTo(left + near, top, left + far, top, left + start, top)
    close()
}

/** Clips to a rounded rectangle that may change on every frame. */
internal class RoundClip {
    private val path = Path()
    private val androidPath = path.asAndroidPath()

    fun ContentDrawScope.drawInside(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        radius: Float,
    ) {
        // The platform path takes plain floats; the Compose one would need a new RoundRect per frame.
        androidPath.rewind()
        androidPath.addRoundRect(
            left, top, right, bottom, radius, radius, android.graphics.Path.Direction.CW,
        )
        clipPath(path) { this@drawInside.drawContent() }
    }
}

/**
 * Album art and sound bars on their way between the pill and the player, in screen pixels. Same
 * springs as [IslandShape], so they move in step with it.
 */
@Stable
internal class MediaMotion(state: IslandUiState, private var geometry: IslandGeometry) {
    private val springs = Springs(*geometry.mediaTargets(state))

    val artLeft get() = springs[0]
    val artTop get() = springs[1]
    val artSize get() = springs[2]
    val artRadius get() = springs[3]
    val barsLeft get() = springs[4]
    val barsTop get() = springs[5]
    val barsWidth get() = springs[6]
    val barsHeight get() = springs[7]

    suspend fun moveTo(state: IslandUiState, geometry: IslandGeometry) {
        val recalibrated = geometry != this.geometry
        this.geometry = geometry
        val targets = geometry.mediaTargets(state)
        if (recalibrated && !springs.isMoving) {
            springs.snapTo(*targets)
        } else {
            springs.animateTo(if (state.isCard) Motion.Open else Motion.Close, *targets)
        }
    }
}

private fun IslandGeometry.mediaTargets(state: IslandUiState): FloatArray {
    val art = checkNotNull(artworkFor(state))
    val bars = checkNotNull(waveformFor(state))
    return floatArrayOf(
        art.bounds.left, art.bounds.top, art.bounds.width, art.cornerRadiusPx,
        bars.left, bars.top, bars.width, bars.height,
    )
}

/**
 * Gives the content a fixed size and position on screen. The position is relative to the island
 * axis, which is the centre of every window, so resizing the window neither moves nor remeasures it.
 */
internal fun Modifier.placeAt(bounds: PxRect, geometry: IslandGeometry) =
    layout { measurable, constraints ->
        val placeable = measurable.measure(
            Constraints.fixed(bounds.width.roundToInt(), bounds.height.roundToInt()),
        )
        val x = (bounds.left - floor(geometry.anchor.centerX)).roundToInt()
        layout(constraints.maxWidth, constraints.maxHeight) {
            placeable.place(constraints.maxWidth / 2 + x, bounds.top.roundToInt())
        }
    }
