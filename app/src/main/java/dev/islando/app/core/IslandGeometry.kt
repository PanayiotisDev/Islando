package dev.islando.app.core

import androidx.compose.runtime.Immutable
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** Rectangle in physical screen pixels, portrait, origin at the top left corner of the display. */
@Immutable
data class PxRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
}

/**
 * Manual fine tuning in physical pixels (fractions allowed). The offsets move everything; the size
 * changes only what is visible beyond the camera, never the idle pill that covers the hole.
 */
@Immutable
data class CutoutCalibration(
    val offsetXPx: Float = 0f,
    val offsetYPx: Float = 0f,
    val widthDeltaPx: Float = 0f,
    val heightDeltaPx: Float = 0f,
)

/** Target shape of the island for one state, in screen pixels. */
@Immutable
data class IslandFrame(val bounds: PxRect, val cornerRadiusPx: Float)

/** Overlay window position and size for `Gravity.TOP or Gravity.LEFT`; y is always 0. */
@Immutable
data class WindowBounds(val x: Int, val width: Int, val height: Int) {
    /** All windows are centred on the same axis, so the union is simply the larger one per axis. */
    fun union(other: WindowBounds): WindowBounds = WindowBounds(
        x = min(x, other.x),
        width = max(width, other.width),
        height = max(height, other.height),
    )
}

/** Whether the island has a camera to surround. */
enum class CameraFit { FITS, MISSING, ASIDE }

/**
 * Many phones report the area to keep free from the edge of the screen down, and only the outline tells where the
 * hole is. [outline] counts if it is a hole inside [area]; some phones repeat the area there.
 */
fun holeOf(area: PxRect, outline: PxRect?): PxRect {
    if (outline == null) return area
    val isInside = outline.left >= area.left && outline.right <= area.right && outline.bottom <= area.bottom
    return if (isInside && outline.top > 0f && outline.width > 0f && outline.height > 0f) outline else area
}

/** Which kind of system window carries the island. */
enum class OverlayHostKind {
    /**
     * `TYPE_APPLICATION_OVERLAY` (display over other apps). Layered below the status bar, which
     * takes every touch inside its own strip.
     */
    APPLICATION_OVERLAY,

    /**
     * `TYPE_ACCESSIBILITY_OVERLAY`, only while the user has enabled the opt-in service. Layered
     * above the status bar, the shade and the lock screen, so the whole island is tappable.
     */
    ACCESSIBILITY_OVERLAY,
}

/**
 * Single source of truth for sizes, shared by the overlay window (service) and the renderer (UI).
 *
 * The window always starts at screen y = 0 and is symmetric around the island axis. In window
 * coordinates the axis is therefore `windowWidth / 2f + axisFraction` and y equals screen y, which
 * keeps the content still while the window is resized around it.
 */
@Immutable
data class IslandGeometry(
    val screenWidthPx: Int,
    val statusBarHeightPx: Int,
    val density: Float,
    /** `DisplayCutout.getBoundingRectTop()`, or null if the display reports none. */
    val cutout: PxRect?,
    val calibration: CutoutCalibration = CutoutCalibration(),
    val host: OverlayHostKind = OverlayHostKind.APPLICATION_OVERLAY,
    /** How far below the status bar a pill still reacts, on top of itself. */
    val touchReachDp: Float = if (host == OverlayHostKind.APPLICATION_OVERLAY) TOUCH_LIP_DP else 0f,
) {
    /** The same island drawn by the app in its own window, where nothing else wants the touches around it. */
    fun onStage() = copy(host = OverlayHostKind.ACCESSIBILITY_OVERLAY, touchReachDp = STAGE_REACH_DP)

    /** The idle pill: exactly the camera hole, whatever size is chosen for the rest. */
    val anchor: PxRect = run {
        val hole = holeBounds()
        val cx = hole.centerX + calibration.offsetXPx
        val cy = hole.centerY + calibration.offsetYPx
        PxRect(cx - hole.width / 2f, cy - hole.height / 2f, cx + hole.width / 2f, cy + hole.height / 2f)
    }

    val cameraFit: CameraFit = when {
        cutout == null -> CameraFit.MISSING
        abs(cutout.centerX - screenWidthPx / 2f) > screenWidthPx * MAX_OFF_CENTER -> CameraFit.ASIDE
        else -> CameraFit.FITS
    }

    /** Below this line touches surely reach us: above it the default host loses them to the status bar. */
    val contentTopPx: Float = max(statusBarHeightPx.toFloat(), anchor.bottom)

    /** What a pill shrinks to at most while a card above it is pushed up. */
    val pillHeightPx: Float = pill(0f).bounds.height

    /** How far the right end of the island may be pulled out before the window cuts it off. */
    val stretchRoomPx: Float
        get() = density * if (host == OverlayHostKind.ACCESSIBILITY_OVERLAY) STRETCH_DP else SWELL_DP

    val axisFraction: Float = anchor.centerX - floor(anchor.centerX)

    fun frameFor(state: IslandUiState): IslandFrame = when (state) {
        IslandUiState.Hidden, IslandUiState.Idle, IslandUiState.Recallable ->
            IslandFrame(anchor, min(anchor.width, anchor.height) / 2f)
        is IslandUiState.CompactMedia -> pill(COMPACT_WING_DP)
        is IslandUiState.ExpandedMedia -> card(MEDIA_CARD_DP).placedFor(state)
        is IslandUiState.CompactLive ->
            pill(state.activity.wingDp())
        is IslandUiState.ExpandedLive ->
            card(state.cardDp()).placedFor(state)
        is IslandUiState.NotificationPeek -> card(state.notification.cardDp()).aroundCamera()
        is IslandUiState.EventPulse -> when {
            state.isExpanded -> card(ROW_CARD_DP).aroundCamera()
            else -> pill(state.pulse.wingDp())
        }
        IslandUiState.Succeeded -> square()
    }

    /** Where the content is laid out: all of a pill, and a card without the black above the camera. */
    fun contentFor(state: IslandUiState): PxRect {
        val bounds = frameFor(state).bounds
        val isPill = bounds.height <= pillHeightPx
        return if (isPill) bounds else bounds.copy(top = max(bounds.top, cardTop()))
    }

    /** Circle of the second activity, beside the pill. Null: none in that state. */
    fun secondFor(state: IslandUiState): PxRect? {
        if (state.second == null) return null
        val pill = frameFor(state.atCamera).bounds
        val left = pill.right + SECOND_GAP_DP * density
        return PxRect(left, pill.top, left + pill.height, pill.bottom)
    }

    /** Whether nothing moves between the two states. */
    fun looksSame(a: IslandUiState, b: IslandUiState) =
        frameFor(a) == frameFor(b) && frameFor(a.atCamera) == frameFor(b.atCamera) &&
            secondFor(a) == secondFor(b) && a.second?.id == b.second?.id

    /** The circle and a little more, down to the end of the touchable strip. */
    fun secondTouchArea(state: IslandUiState): PxRect? = secondFor(state)?.let {
        val margin = SWELL_DP * density
        PxRect(it.left - margin / 2f, 0f, it.right + margin, pillWindow(state.atCamera).height.toFloat())
    }

    /** Around the empty island, where a swipe brings something back. Only a window above the status bar gets it. */
    val recallArea: PxRect = symmetric(RECALL_HALF_WIDTH_DP * density, 0f, contentTopPx)

    /** Where the island takes touches; between a pill and the card below it they belong to neither. */
    fun touchAreas(state: IslandUiState): List<PxRect> = listOfNotNull(
        pillWindow(state.atCamera).run { PxRect(x.toFloat(), 0f, (x + width).toFloat(), height.toFloat()) },
        secondTouchArea(state),
        frameFor(state).bounds.takeIf { state.others.isNotEmpty() },
    )

    /** Where the album art sits. One picture moves between these places. Null: no art in that state. */
    fun artworkFor(state: IslandUiState): IslandFrame? {
        val bounds = contentFor(state)
        return when (state) {
            is IslandUiState.CompactMedia -> IslandFrame(
                box(bounds.left + 6f * density, bounds.centerY, 24f, 24f),
                7f * density,
            )
            is IslandUiState.ExpandedMedia -> IslandFrame(
                box(bounds.left + 18f * density, bounds.top + MEDIA_HEADER_CENTER_DP * density, 56f, 56f),
                12f * density,
            )
            else -> null
        }
    }

    /** Where the sound bars sit. Null: none in that state. */
    fun waveformFor(state: IslandUiState): PxRect? {
        val bounds = contentFor(state)
        return when (state) {
            is IslandUiState.CompactMedia ->
                box(bounds.right - (12f + 18f) * density, bounds.centerY, 18f, 15f)
            is IslandUiState.ExpandedMedia -> box(
                bounds.right - (20f + 22f) * density,
                bounds.top + MEDIA_HEADER_CENTER_DP * density,
                22f,
                20f,
            )
            else -> null
        }
    }

    /** Tight window for a state at rest. */
    fun settledWindow(state: IslandUiState): WindowBounds {
        val pill = pillWindow(state)
        val second = secondTouchArea(state) ?: return pill
        return pill.union(windowAround(symmetric(second.right - anchor.centerX, 0f, 0f), 0f, 0f))
    }

    /**
     * The same without the circle of the second activity. Small touchable states get room to swell under the finger,
     * and below the status bar an invisible strip, the only place where they can be touched there.
     */
    fun pillWindow(state: IslandUiState): WindowBounds {
        if (state == IslandUiState.Recallable && host == OverlayHostKind.ACCESSIBILITY_OVERLAY) {
            return windowAround(recallArea, recallArea.bottom, margin = 0f)
        }
        val bounds = frameFor(state).bounds
        val isSmall = state.isTouchable && !state.isIdle && !state.isOpened &&
            state !is IslandUiState.NotificationPeek
        if (!isSmall) return windowAround(bounds, bounds.bottom, margin = 0f)
        val margin = SWELL_DP * density
        val lip = if (touchReachDp > 0f) contentTopPx + touchReachDp * density else 0f
        return windowAround(bounds, max(bounds.bottom + margin, lip), margin)
    }

    /** Window that contains the whole transition from [current] to [target], spring overshoot included. */
    fun transitionWindow(current: WindowBounds, target: IslandUiState): WindowBounds {
        val bounds = frameFor(target).bounds
        val margin = OVERSHOOT_DP * density
        return current
            .union(settledWindow(target))
            .union(windowAround(bounds, bounds.bottom + margin, margin))
    }

    /** [window] made as wide as any state can need, so that its x is the same for all of them. */
    fun fullWidth(window: WindowBounds): WindowBounds =
        window.union(windowAround(card(ROW_CARD_DP).bounds, bottom = 0f, margin = OVERSHOOT_DP * density))

    private fun holeBounds(): PxRect {
        if (cutout == null) {
            val half = FALLBACK_HOLE_DP * density / 2f
            val cx = screenWidthPx / 2f
            val cy = max(statusBarHeightPx / 2f, half)
            return PxRect(cx - half, cy - half, cx + half, cy + half)
        }
        // The S24 reports the keep-out area from the screen edge down (58 x 103 px), not the hole.
        val reachesEdge = cutout.top <= 0f && cutout.height > cutout.width
        if (!reachesEdge) return cutout
        val cy = cutout.bottom * HOLE_CENTER_SHARE
        val radius = cutout.width / 2f
        return cutout.copy(top = cy - radius, bottom = cy + radius)
    }

    private fun cardTop() = anchor.top.coerceAtLeast(0f)

    /** Its content begins at the top edge of the camera, which covers the middle of its first 20 dp. */
    private fun card(heightDp: Float): IslandFrame {
        val toEdge = min(anchor.centerX, screenWidthPx - anchor.centerX)
        val halfW = min(toEdge - CARD_MARGIN_DP * density, CARD_MAX_WIDTH_DP * density / 2f)
            .plus(calibration.widthDeltaPx / 2f).coerceAtMost(toEdge)
        val height = anchor.height + (heightDp - CAMERA_DP) * density + calibration.heightDeltaPx
        return IslandFrame(
            symmetric(halfW, cardTop(), cardTop() + height),
            min(height / 2f, CARD_RADIUS_DP * density),
        )
    }

    /** Room for the camera and a circle below it. */
    private fun square(): IslandFrame {
        val top = pill(0f).bounds.top
        val bottom = cardTop() + anchor.height + (SQUARE_DP - CAMERA_DP) * density
        return IslandFrame(symmetric((bottom - top) / 2f, top, bottom), SQUARE_RADIUS_DP * density)
    }

    /** The black starts where that of a pill does, so that the camera never touches its edge. */
    private fun IslandFrame.aroundCamera(): IslandFrame {
        val raised = bounds.copy(top = min(bounds.top, pill(0f).bounds.top))
        return IslandFrame(raised, min(raised.height / 2f, CARD_RADIUS_DP * density))
    }

    /** Content only left and right of the camera, never under it. */
    private fun pill(wingDp: Float): IslandFrame {
        val halfH = (max(anchor.height, PILL_HEIGHT_DP * density) + calibration.heightDeltaPx)
            .coerceAtLeast(max(anchor.height, PILL_MIN_HEIGHT_DP * density)) / 2f
        val top = (anchor.centerY - halfH).coerceAtLeast(0f)
        val height = halfH * 2f
        val halfW = (anchor.width + calibration.widthDeltaPx) / 2f + wingDp * density
        return IslandFrame(symmetric(halfW, top, top + height), height / 2f)
    }

    /** Around the camera, or further down if the other activities keep the pill. */
    private fun IslandFrame.placedFor(state: IslandUiState): IslandFrame {
        if (state.others.isEmpty()) return aroundCamera()
        val down = frameFor(state.atCamera).bounds.bottom + LOWERED_GAP_DP * density - bounds.top
        return copy(bounds = bounds.copy(top = bounds.top + down, bottom = bounds.bottom + down))
    }

    private fun IslandUiState.ExpandedLive.cardDp() = when {
        activity is MessageSnapshot -> activity.cardDp(reply)
        activity !is OngoingSnapshot -> ROW_CARD_DP
        activity.question != null -> activity.question.cardDp()
        activity.hasControls -> QUESTION_CARD_DP
        else -> ROW_CARD_DP
    }

    private fun LiveQuestion.cardDp() = if (needsAnswer || isLong) QUESTION_CARD_DP else TALL_ROW_CARD_DP

    private fun MessageSnapshot.cardDp(reply: ReplyForm?) =
        (if (hasLongBody) TALL_ROW_CARD_DP else ROW_CARD_DP) + if (reply != null) REPLY_ROW_DP else 0f

    private fun NotificationSnapshot.cardDp() = if (hasLongBody) TALL_ROW_CARD_DP else ROW_CARD_DP

    /**
     * As few widths as the contents allow, so that the island does not change its size with every
     * event. Both sides are equal so that the camera stays centred.
     */
    private fun SystemPulse.wingDp(): Float = when (this) {
        is SystemPulse.ChargingStarted -> 77.333f
        is SystemPulse.BatteryLow -> 89.333f
        is SystemPulse.RingerVolume,
        is SystemPulse.RingerChanged -> WIDE_WING_DP
        else -> COMPACT_WING_DP
    }

    private fun LiveActivity.wingDp(): Float =
        if (this is CallSnapshot && !isIncoming) WIDE_WING_DP else COMPACT_WING_DP

    private fun box(left: Float, centerY: Float, widthDp: Float, heightDp: Float) = PxRect(
        left,
        centerY - heightDp * density / 2f,
        left + widthDp * density,
        centerY + heightDp * density / 2f,
    )

    private fun symmetric(halfW: Float, top: Float, bottom: Float) =
        PxRect(anchor.centerX - halfW, top, anchor.centerX + halfW, bottom)

    private fun windowAround(bounds: PxRect, bottom: Float, margin: Float): WindowBounds {
        // One extra pixel covers the fractional part of the axis.
        val half = ceil(bounds.width / 2f + margin).toInt() + 1
        return WindowBounds(
            x = floor(anchor.centerX).toInt() - half,
            width = half * 2,
            height = ceil(bottom).toInt(),
        )
    }

    companion object {
        /** The text field below a message, and the black under it. */
        const val REPLY_ROW_DP = 52f

        /**
         * Samsung places its face unlock ring around the lens at 0.0239 of the screen height
         * (`SEC_FLOATING_FEATURE_LOCKSCREEN_CONFIG_PUNCHHOLE_VI` on the SM-S921B): 55.9 of 103 px.
         */
        private const val HOLE_CENTER_SHARE = 0.543f
        private const val MAX_OFF_CENTER = 0.1f
        private const val FALLBACK_HOLE_DP = 24f

        /** All sizes are chosen with the sliders on a Galaxy S24, in thirds of a dp there. */
        private const val PILL_HEIGHT_DP = 31.333f

        /** The album art and a little black around it. */
        private const val PILL_MIN_HEIGHT_DP = 26f
        private const val COMPACT_WING_DP = 51.333f

        /** Sound events and a call with its time. */
        private const val WIDE_WING_DP = 65.333f
        private const val LOWERED_GAP_DP = 8f
        private const val RECALL_HALF_WIDTH_DP = 70f
        private const val SECOND_GAP_DP = 5f

        /** Height of the S24 camera hole, which the card heights below include. */
        private const val CAMERA_DP = 19.33f
        private const val ROW_CARD_DP = 73.333f
        private const val TALL_ROW_CARD_DP = 91.333f

        /** Two lines of text and a row of buttons. */
        private const val QUESTION_CARD_DP = 134f
        private const val MEDIA_CARD_DP = 162.333f
        private const val MEDIA_HEADER_CENTER_DP = 46f
        private const val SQUARE_DP = 94f
        private const val SQUARE_RADIUS_DP = 30f
        private const val CARD_MARGIN_DP = 16.667f
        private const val CARD_MAX_WIDTH_DP = 400f
        private const val CARD_RADIUS_DP = 40f
        private const val TOUCH_LIP_DP = 16f
        private const val STAGE_REACH_DP = 56f
        private const val SWELL_DP = 4f
        private const val STRETCH_DP = 16f
        private const val OVERSHOOT_DP = 10f
    }
}
