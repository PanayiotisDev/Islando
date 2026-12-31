package dev.islando.app.ui.island

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.islando.app.R
import dev.islando.app.core.DeviceKind
import dev.islando.app.core.MotionStyle
import dev.islando.app.core.SystemPulse
import dev.islando.app.ui.theme.IslandTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Half of the camera hole and some air: nothing may come closer to the middle of the pill. */
private val CameraClearance = 13.dp
internal val EventGlyphSize = 20.dp

private const val LOW_PERCENT = 20
private const val DIM_ALPHA = 0.3f

/** Lets the content become sharp before something moves in it. */
internal const val START_DELAY_MS = 220
private const val FILL_MS = 700
private const val CHECK_MS = 300
private const val SWAP_MS = 200
private const val TURN_MS = 1_100
private const val UNLOCK_DELAY_MS = 420
private const val RING_MS = 450

@Composable
internal fun EventContent(pulse: SystemPulse) {
    when (pulse) {
        is SystemPulse.ChargingStarted -> EventRow(
            left = { EventLabel(stringResource(R.string.ui_charging), IslandTheme.look.primary) },
            right = { BatteryLevel(pulse.levelPercent, IslandTheme.look.green) },
        )
        is SystemPulse.BatteryLow -> EventRow(
            left = { EventLabel(stringResource(R.string.ui_battery_low), IslandTheme.look.primary) },
            right = { BatteryLevel(pulse.levelPercent, IslandTheme.look.red) },
        )
        is SystemPulse.BluetoothConnected -> EventRow(
            left = {
                Glyph(
                    pulse.kind.icon, EventGlyphSize, IslandTheme.look.primary,
                    modifier = Modifier.turning(),
                    description = stringResource(R.string.ui_device_connected, pulse.deviceName),
                )
            },
            right = { BatteryRing(pulse.batteryPercent, diameter = 18.dp, strokeWidth = 2.5.dp) },
        )
        is SystemPulse.BluetoothDisconnected -> EventRow(
            left = {
                Glyph(
                    pulse.kind.icon, EventGlyphSize, IslandTheme.look.secondary,
                    description = stringResource(R.string.ui_device_disconnected, pulse.deviceName),
                )
            },
            right = { Cross() },
        )
        is SystemPulse.RingerChanged, is SystemPulse.RingerVolume ->
            if (LocalMotionStyle.current == MotionStyle.ELASTIC) SoundRow(pulse) else RingerRow(pulse)
        is SystemPulse.DoNotDisturbChanged -> SwitchRow(
            icon = R.drawable.ic_ui_moon,
            description = stringResource(R.string.ui_do_not_disturb),
            isOn = pulse.isOn,
            onColor = IslandTheme.look.doNotDisturb,
        )
        is SystemPulse.HotspotChanged -> SwitchRow(
            icon = R.drawable.ic_ui_link,
            description = stringResource(R.string.ui_hotspot),
            isOn = pulse.isOn,
            onColor = IslandTheme.look.green,
        )
        SystemPulse.Unlocked -> EventRow(left = { OpeningLock() }, right = { ClosingRing() })
        is SystemPulse.TransferDone -> EventRow(
            left = {
                if (pulse.icon != null) {
                    AppImage(pulse.icon, Modifier.size(EventGlyphSize))
                } else {
                    RecordingDot(10.dp, isBlinking = false)
                }
            },
            right = { DoneCheck() },
        )
        is SystemPulse.FlashlightChanged -> TorchRow(pulse.isOn)
    }
}

@Composable
internal fun TorchRow(isOn: Boolean) = SwitchRow(
    icon = R.drawable.ic_ui_torch,
    description = stringResource(R.string.ui_flashlight),
    isOn = isOn,
    onColor = IslandTheme.look.primary,
)

/** Only connected devices have more to show. */
@Composable
internal fun ExpandedEventContent(pulse: SystemPulse) {
    if (pulse !is SystemPulse.BluetoothConnected) return
    Box(Modifier.fillMaxSize()) {
        Glyph(
            pulse.kind.icon, 34.dp, IslandTheme.look.primary,
            modifier = Modifier.align(Alignment.CenterStart).padding(start = 20.dp).ridesOnStart().revealed(0).turning(),
        )
        // Starts below the camera, therefore not centred.
        Column(Modifier.padding(start = 72.dp, top = 26.dp, end = 70.dp).ridesOnStart().revealed(0)) {
            Line(stringResource(R.string.ui_connected), BodyStyle)
            Line(pulse.deviceName, TitleStyle)
        }
        BatteryRing(
            pulse.batteryPercent,
            diameter = 40.dp,
            strokeWidth = 4.dp,
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 18.dp).ridesOnEnd().revealed(1),
            hasNumber = true,
        )
    }
}

/** Two halves that keep clear of the camera between them. */
@Composable
internal fun EventRow(left: @Composable () -> Unit, right: @Composable () -> Unit) {
    Row(Modifier.fillMaxSize()) {
        Box(
            Modifier.weight(1f).fillMaxHeight().padding(start = 12.dp, end = CameraClearance),
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(Modifier.ridesOnStart().revealed(0)) { left() }
        }
        Box(
            Modifier.weight(1f).fillMaxHeight().padding(start = CameraClearance, end = 13.dp),
            contentAlignment = Alignment.CenterEnd,
        ) {
            Box(Modifier.ridesOnEnd().revealed(1)) { right() }
        }
    }
}

@Composable
private fun SwitchRow(icon: Int, description: String, isOn: Boolean, onColor: Color) {
    val rolls = LocalMotionStyle.current == MotionStyle.ELASTIC
    val target = if (isOn) onColor else IslandTheme.look.secondary
    val color by animateColorAsState(target, if (rolls) tween(SWAP_MS) else snap())
    EventRow(
        left = { Glyph(icon, EventGlyphSize, color, description = description) },
        right = {
            val label: @Composable (Boolean) -> Unit = {
                EventLabel(
                    stringResource(if (it) R.string.ui_on else R.string.ui_off),
                    if (it) onColor else IslandTheme.look.secondary,
                )
            }
            if (rolls) RollingStack(isOn, { if (it) 0 else 1 }, label) else label(isOn)
        },
    )
}

/** Shrinks instead of being cut off when the system font is large or wide. */
@Composable
internal fun EventLabel(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    style: TextStyle = EventStyle,
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = style.copy(color = color),
        softWrap = false,
        maxLines = 1,
        autoSize = TextAutoSize.StepBased(
            minFontSize = 9.sp,
            maxFontSize = style.fontSize,
            stepSize = 0.25.sp,
        ),
    )
}

@Composable
private fun BatteryLevel(percent: Int, color: Color) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EventLabel(
            stringResource(R.string.ui_percent, percent), color, Modifier.weight(1f, fill = false),
        )
        BatteryGlyph(percent, color)
    }
}

@Composable
private fun BatteryGlyph(percent: Int, color: Color) {
    val level = remember { Animatable(0f) }
    LaunchedEffect(percent) {
        level.animateTo(
            percent.coerceIn(0, 100) / 100f,
            tween(FILL_MS, START_DELAY_MS, FastOutSlowInEasing),
        )
    }
    Canvas(Modifier.size(width = 25.dp, height = 12.dp)) {
        val nub = Size(1.5.dp.toPx(), 4.dp.toPx())
        val body = Size(size.width - nub.width - 1.dp.toPx(), size.height)
        val corner = CornerRadius(3.5.dp.toPx())
        val dim = color.copy(alpha = DIM_ALPHA)
        drawRoundRect(dim, size = body, cornerRadius = corner)
        clipRect(right = body.width * level.value) {
            drawRoundRect(color, size = body, cornerRadius = corner)
        }
        drawRoundRect(
            dim,
            topLeft = Offset(size.width - nub.width, (size.height - nub.height) / 2f),
            size = nub,
            cornerRadius = CornerRadius(nub.width / 2f),
        )
    }
}

/**
 * Battery of a connected device. While [percent] is unknown there is a check mark: alone, or inside
 * the empty ring if that [hasNumber] otherwise.
 */
@Composable
private fun BatteryRing(
    percent: Int?,
    diameter: Dp,
    strokeWidth: Dp,
    modifier: Modifier = Modifier,
    hasNumber: Boolean = false,
) {
    val levelColor =
        if (percent != null && percent <= LOW_PERCENT) IslandTheme.look.red else IslandTheme.look.green
    val check = remember { Animatable(0f) }
    val known = remember { Animatable(if (percent == null) 0f else 1f) }
    val sweep = remember { Animatable(0f) }
    LaunchedEffect(percent) {
        if (percent == null) {
            check.animateTo(1f, tween(CHECK_MS, START_DELAY_MS, FastOutSlowInEasing))
        } else {
            launch { known.animateTo(1f, tween(SWAP_MS)) }
            sweep.animateTo(
                percent.coerceIn(0, 100) / 100f,
                tween(FILL_MS, START_DELAY_MS, FastOutSlowInEasing),
            )
        }
    }
    val description = percent?.let { stringResource(R.string.ui_battery_level, it) }
    Box(
        modifier.size(diameter).clearAndSetSemantics {
            if (description != null) contentDescription = description
        },
        contentAlignment = Alignment.Center,
    ) {
        val checkPath = remember { Path() }
        Canvas(Modifier.fillMaxSize()) {
            val stroke = strokeWidth.toPx()
            val color = lerp(IslandTheme.look.green, levelColor, known.value)
            drawRing(color, stroke, sweep.value, alpha = if (hasNumber) 1f else known.value)
            if (known.value < 1f) {
                drawCheck(
                    checkPath,
                    progress = check.value,
                    alpha = 1f - known.value,
                    extent = size.width * if (hasNumber) 0.5f else 0.9f,
                    strokeWidth = if (hasNumber) 3.dp.toPx() else 2.2.dp.toPx(),
                )
            }
        }
        if (hasNumber && percent != null) {
            EventLabel(
                percent.toString(),
                levelColor,
                Modifier.padding(horizontal = 6.dp).graphicsLayer { alpha = known.value },
                RingNumberStyle,
            )
        }
    }
}

private val RingNumberStyle get() = EventStyle.copy(fontSize = 14.sp)

internal fun DrawScope.drawRing(color: Color, strokeWidth: Float, level: Float, alpha: Float) {
    val width = strokeWidth * IslandTheme.look.lineShare
    val stroke = Stroke(width, cap = StrokeCap.Round)
    val topLeft = Offset(width / 2f, width / 2f)
    val arc = Size(size.width - width, size.height - width)
    drawArc(color, 0f, 360f, false, topLeft, arc, alpha * DIM_ALPHA, stroke)
    // Round caps would leave a dot at zero.
    if (level > 0f) drawArc(color, -90f, 360f * level, false, topLeft, arc, alpha, stroke)
}

/** The part of a check mark that has been written after [progress], centred in the draw area. */
private fun DrawScope.drawCheck(
    path: Path,
    progress: Float,
    alpha: Float,
    extent: Float,
    strokeWidth: Float,
) {
    if (progress <= 0f) return
    val origin = Offset((size.width - extent) / 2f, (size.height - extent) / 2f)
    val start = origin + Offset(0.12f, 0.54f) * extent
    val corner = origin + Offset(0.38f, 0.8f) * extent
    val end = origin + Offset(0.88f, 0.22f) * extent
    val bend = 0.32f
    path.rewind()
    path.moveTo(start.x, start.y)
    val down = lerp(start, corner, (progress / bend).coerceAtMost(1f))
    path.lineTo(down.x, down.y)
    if (progress > bend) {
        val up = lerp(corner, end, (progress - bend) / (1f - bend))
        path.lineTo(up.x, up.y)
    }
    drawPath(
        path,
        IslandTheme.look.green,
        alpha,
        Stroke(strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
}

@Composable
private fun Cross() {
    Canvas(Modifier.size(10.dp)) {
        val stroke = 1.8.dp.toPx()
        val near = stroke / 2f
        val far = size.width - near
        drawLine(
            IslandTheme.look.secondary, Offset(near, near), Offset(far, far), stroke, StrokeCap.Round,
        )
        drawLine(
            IslandTheme.look.secondary, Offset(near, far), Offset(far, near), stroke, StrokeCap.Round,
        )
    }
}

/** Turns around its upright axis once, as if it were taken in the hand. */
@Composable
private fun Modifier.turning(): Modifier {
    val turn = remember { Animatable(0f) }
    LaunchedEffect(Unit) { turn.animateTo(1f, tween(TURN_MS, START_DELAY_MS, FastOutSlowInEasing)) }
    return graphicsLayer {
        rotationY = 360f * turn.value
        cameraDistance = 16f
    }
}

/** Follows each further step of the volume keys. */
@Composable
internal fun VolumeBar(level: Float) {
    val shown = remember { Animatable(level) }
    LaunchedEffect(level) { shown.animateTo(level, spring(1f, 600f)) }
    Canvas(Modifier.size(width = 54.dp, height = 5.dp * IslandTheme.look.lineShare)) {
        val corner = CornerRadius(size.height / 2f)
        drawRoundRect(IslandTheme.look.track, cornerRadius = corner)
        clipRect(right = size.width * shown.value) {
            drawRoundRect(IslandTheme.look.primary, cornerRadius = corner)
        }
    }
}

@Composable
private fun OpeningLock() {
    val open = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay((UNLOCK_DELAY_MS * motionScale()).toLong())
        open.animateTo(1f, spring(0.5f, 500f))
    }
    val description = stringResource(R.string.ui_unlocked)
    Canvas(Modifier.size(EventGlyphSize).semantics { contentDescription = description }) {
        val unit = size.width / 18f
        val isLine = IslandTheme.look.hasLineIcons
        val width = if (isLine) 1.4f * unit else 2f * unit
        val stroke = Stroke(width, cap = StrokeCap.Round)
        // The shackle lifts and swings out around its left leg.
        val lift = -1.6f * unit * open.value
        withTransform({
            translate(top = lift)
            scale(1f - 2f * open.value.coerceIn(0f, 1f), 1f, Offset(5.8f * unit, 8f * unit))
        }) {
            drawArc(
                IslandTheme.look.primary, 180f, 180f, false,
                Offset(5.8f * unit, 2.6f * unit), Size(6.4f * unit, 6.4f * unit), style = stroke,
            )
            for (x in floatArrayOf(5.8f, 12.2f)) {
                val end = if (x > 6f) 6.4f + 2.6f * (1f - open.value.coerceIn(0f, 1f)) else 10f
                drawLine(
                    IslandTheme.look.primary, Offset(x * unit, 5.8f * unit), Offset(x * unit, end * unit), width,
                    StrokeCap.Round,
                )
            }
        }
        drawRoundRect(
            IslandTheme.look.primary, Offset(3.4f * unit, 8f * unit), Size(11.2f * unit, 8.4f * unit),
            CornerRadius(2.2f * unit),
            style = if (isLine) stroke else Fill,
        )
    }
}

/** Fills while the lock opens. */
@Composable
private fun ClosingRing() {
    val sweep = remember { Animatable(0f) }
    LaunchedEffect(Unit) { sweep.animateTo(1f, tween(RING_MS, START_DELAY_MS, FastOutSlowInEasing)) }
    Canvas(Modifier.size(15.dp)) { drawRing(IslandTheme.look.green, 2.dp.toPx(), sweep.value, alpha = 1f) }
}

@Composable
private fun DoneCheck() {
    val written = remember { Animatable(0f) }
    LaunchedEffect(Unit) { written.animateTo(1f, tween(CHECK_MS, START_DELAY_MS, FastOutSlowInEasing)) }
    val path = remember { Path() }
    val description = stringResource(R.string.ui_done)
    Canvas(Modifier.size(17.dp).semantics { contentDescription = description }) {
        drawRing(IslandTheme.look.green, 1.8.dp.toPx(), 1f, alpha = 1f)
        drawCheck(path, written.value, 1f, size.width * 0.5f, 1.8.dp.toPx())
    }
}

/** When the tick is there, from the moment the island starts to draw together. */
internal const val SUCCESS_AT_MS = START_DELAY_MS + RING_MS

/** Below the camera: a circle closes, then the tick is written into it. */
@Composable
internal fun SucceededContent() {
    val ring = remember { Animatable(0f) }
    val written = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        ring.animateTo(1f, tween(RING_MS, START_DELAY_MS, FastOutSlowInEasing))
        written.animateTo(1f, tween(CHECK_MS, easing = FastOutSlowInEasing))
    }
    val path = remember { Path() }
    Box(Modifier.fillMaxSize().padding(bottom = 13.dp), contentAlignment = Alignment.BottomCenter) {
        Canvas(Modifier.revealed().size(52.dp)) {
            val stroke = 4.dp.toPx()
            drawRing(IslandTheme.look.green, stroke, ring.value, alpha = 1f)
            drawCheck(path, written.value, 1f, size.width * 0.5f, stroke * IslandTheme.look.lineShare)
        }
    }
}

private val DeviceKind.icon: Int
    get() = when (this) {
        DeviceKind.HEADPHONES -> R.drawable.ic_ui_headphones
        DeviceKind.SPEAKER -> R.drawable.ic_ui_speaker
        DeviceKind.WATCH -> R.drawable.ic_ui_watch
    }
