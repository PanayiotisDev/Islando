package dev.islando.app.ui.island

import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.islando.app.R
import dev.islando.app.core.CallSnapshot
import dev.islando.app.core.IslandAction
import dev.islando.app.core.LiveActivity
import dev.islando.app.core.LiveCommand
import dev.islando.app.core.MediaSnapshot
import dev.islando.app.core.MessageSnapshot
import dev.islando.app.core.OngoingSnapshot
import dev.islando.app.core.ReplyForm
import dev.islando.app.core.TimerSnapshot
import dev.islando.app.ui.theme.IslandTheme
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay

private const val DIM_ALPHA = 0.3f
internal val ButtonSize = 44.dp
private val MessageIconSize = 22.dp
internal val PhotoBackground get() = IslandTheme.look.raised
private val BigTimeStyle
    get() = EventStyle.copy(fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.Medium)

/** Left and right of the camera. */
@Composable
internal fun CompactLiveContent(activity: LiveActivity) {
    when (activity) {
        is CallSnapshot -> if (activity.isIncoming) RingingRow(activity) else EventRow(
            left = {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Glyph(R.drawable.ic_ui_phone, 16.dp, IslandTheme.look.green)
                    activity.connectedAtMs?.let { EventLabel(elapsedTime(it), IslandTheme.look.green) }
                }
            },
            right = {
                Waveform(
                    isPlaying = activity.connectedAtMs != null,
                    isLarge = false,
                    accentArgb = IslandTheme.look.green.toArgb(),
                    modifier = Modifier.size(18.dp, 15.dp),
                )
            },
        )
        is TimerSnapshot -> EventRow(
            left = { TimerRing(activity, 20.dp) },
            right = { EventLabel(remainingTime(activity), IslandTheme.look.time) },
        )
        is OngoingSnapshot -> CompactOngoing(activity)
        is MessageSnapshot -> EventRow(
            left = { AppImage(activity.latest.icon, Modifier.size(MessageIconSize)) },
            right = { EventLabel(activity.count.toString(), IslandTheme.look.primary) },
        )
        is MediaSnapshot -> Unit
    }
}

/** A ringing call that was made small. */
@Composable
private fun RingingRow(call: CallSnapshot) = EventRow(
    left = { CallerPhoto(call, 24.dp) },
    right = { Glyph(R.drawable.ic_ui_phone, 15.dp, IslandTheme.look.secondary) },
)

@Composable
private fun CallerPhoto(call: CallSnapshot, size: Dp, modifier: Modifier = Modifier) {
    if (call.photo != null) {
        ArtworkImage(call.photo, modifier.size(size).clip(CircleShape))
    } else {
        Box(
            modifier.size(size).background(PhotoBackground, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Glyph(R.drawable.ic_ui_person, size * 0.64f, IslandTheme.look.secondary) }
    }
}

/** Inside the small circle beside the pill. */
@Composable
internal fun SecondContent(activity: LiveActivity) {
    when (activity) {
        is MediaSnapshot -> ArtworkImage(activity.art, Modifier.revealed(0).size(24.dp).clip(CircleShape))
        is TimerSnapshot -> TimerRing(activity, 20.dp, Modifier.revealed(0))
        is CallSnapshot -> Glyph(
            R.drawable.ic_ui_phone, 17.dp, IslandTheme.look.green, modifier = Modifier.revealed(0),
        )
        is OngoingSnapshot -> Box(Modifier.revealed(0)) { OngoingMark(activity, isSmall = true) }
        is MessageSnapshot -> AppImage(activity.latest.icon, Modifier.revealed(0).size(MessageIconSize))
    }
}

/** The held card. [isCurrent] is false while it fades out. */
@Composable
internal fun ExpandedLiveContent(
    activity: LiveActivity,
    reply: ReplyForm?,
    isCurrent: Boolean,
    onAction: (IslandAction) -> Unit,
) {
    when (activity) {
        is CallSnapshot -> CallCard(activity, isCurrent, onAction)
        is TimerSnapshot -> TimerCard(activity, isCurrent, onAction)
        is OngoingSnapshot -> if (activity.question != null) {
            if (activity.question.needsAnswer) {
                QuestionCard(activity, activity.question, isCurrent, onAction)
            } else {
                NoticeCard(activity, activity.question, isCurrent, onAction)
            }
        } else if (activity.hasControls) {
            ControlsCard(activity, isCurrent, onAction)
        } else {
            OngoingCard(activity, isCurrent, onAction)
        }
        is MessageSnapshot -> MessageCard(activity, reply, isCurrent, onAction)
        is MediaSnapshot -> Unit
    }
}

@Composable
private fun CallCard(call: CallSnapshot, isCurrent: Boolean, onAction: (IslandAction) -> Unit) {
    fun send(command: LiveCommand) = onAction(IslandAction.Command(call.key, command))
    Row(
        Modifier.fillMaxSize().opens(call.key, isCurrent, onAction).padding(start = 16.dp, end = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CallerPhoto(call, ButtonSize, Modifier.ridesOnStart().revealed(0))
        // Starts below the camera, therefore not centred.
        Column(Modifier.align(Alignment.Top).padding(top = 25.dp).weight(1f).ridesOnStart().revealed(0)) {
            when {
                call.isIncoming -> Line(stringResource(R.string.ui_incoming_call), BodyStyle)
                call.connectedAtMs != null ->
                    Line(elapsedTime(call.connectedAtMs), TimeStyle.copy(color = IslandTheme.look.green, fontSize = 14.sp))
                else -> Line(stringResource(R.string.ui_call), BodyStyle)
            }
            Line(call.name, TitleStyle)
        }
        Row(
            Modifier.ridesOnEnd().revealed(isImmediate = true),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (call.isIncoming) {
                RoundButton(R.drawable.ic_ui_hang_up, R.string.ui_decline, IslandTheme.look.redFill, IslandTheme.look.onFill, enabled = isCurrent) {
                    send(LiveCommand.DECLINE)
                }
                RoundButton(R.drawable.ic_ui_phone, R.string.ui_answer, IslandTheme.look.greenFill, IslandTheme.look.onFill, enabled = isCurrent) {
                    send(LiveCommand.ANSWER)
                }
            } else if (call.canHangUp) {
                RoundButton(R.drawable.ic_ui_hang_up, R.string.ui_hang_up, IslandTheme.look.redFill, IslandTheme.look.onFill, enabled = isCurrent) {
                    send(LiveCommand.HANG_UP)
                }
            }
        }
    }
}

@Composable
private fun TimerCard(timer: TimerSnapshot, isCurrent: Boolean, onAction: (IslandAction) -> Unit) {
    fun send(command: LiveCommand) = onAction(IslandAction.Command(timer.key, command))
    Row(
        Modifier.fillMaxSize().opens(timer.key, isCurrent, onAction).padding(start = 16.dp, end = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.ridesOnStart().revealed(0), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (timer.canToggle) {
                RoundButton(
                    if (timer.isRunning) R.drawable.ic_ui_pause else R.drawable.ic_ui_play,
                    if (timer.isRunning) R.string.ui_pause else R.string.ui_resume,
                    IslandTheme.look.time.copy(alpha = DIM_ALPHA),
                    IslandTheme.look.time,
                    isCurrent,
                ) { send(LiveCommand.TOGGLE_TIMER) }
            }
            if (timer.canCancel) {
                RoundButton(
                    R.drawable.ic_ui_close, R.string.ui_cancel, PhotoBackground, enabled = isCurrent,
                ) { send(LiveCommand.CANCEL_TIMER) }
            }
        }
        Line(
            timer.label.ifEmpty { stringResource(R.string.ui_timer) },
            BodyStyle.copy(color = IslandTheme.look.time, textAlign = TextAlign.End),
            Modifier.weight(1f).padding(top = 14.dp).ridesOnEnd().revealed(0),
        )
        EventLabel(
            remainingTime(timer), IslandTheme.look.time, Modifier.ridesOnEnd().revealed(1), BigTimeStyle,
        )
    }
}

internal fun Modifier.opens(key: String, enabled: Boolean, onAction: (IslandAction) -> Unit) = clickable(
    interactionSource = null,
    indication = null,
    enabled = enabled,
) { onAction(IslandAction.OpenLive(key)) }

@Composable
internal fun RoundButton(
    icon: Int,
    label: Int,
    background: Color,
    tint: Color = IslandTheme.look.primary,
    enabled: Boolean = true,
    size: Dp = ButtonSize,
    onClick: () -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val isPressed by interactions.collectIsPressedAsState()
    val scale = animateFloatAsState(if (isPressed) 0.88f else 1f, spring(0.6f, 700f), label = "press")
    Box(
        Modifier
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
            .size(size)
            .background(background, CircleShape)
            .clickable(interactions, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Glyph(icon, size * 0.55f, tint, description = stringResource(label)) }
}

/** Empties while the time runs. */
@Composable
private fun TimerRing(timer: TimerSnapshot, diameter: Dp, modifier: Modifier = Modifier) {
    val now = rememberSeconds(timer) { timer.nextChangeMs(it) }
    Canvas(modifier.size(diameter)) {
        val width = 2.5.dp.toPx() * IslandTheme.look.lineShare
        val stroke = Stroke(width, cap = StrokeCap.Round)
        val topLeft = Offset(width / 2f, width / 2f)
        val arc = Size(size.width - width, size.height - width)
        val left = if (timer.totalMs > 0) timer.remainingAt(now.value).toFloat() / timer.totalMs else 0f
        drawArc(IslandTheme.look.time, 0f, 360f, false, topLeft, arc, DIM_ALPHA, stroke)
        if (left > 0f) {
            drawArc(IslandTheme.look.time, -90f, -360f * left.coerceAtMost(1f), false, topLeft, arc, 1f, stroke)
        }
        // The hand of the clock, at the end of the arc.
        val angle = (-90f - 360f * left.coerceIn(0f, 1f)) * PI.toFloat() / 180f
        val hand = Offset(cos(angle), sin(angle)) * (size.width * 0.27f)
        drawLine(IslandTheme.look.time, center, center + hand, width * 0.8f, StrokeCap.Round)
    }
}

@Composable
internal fun elapsedTime(sinceMs: Long): String {
    val now = rememberSeconds(sinceMs) { 1000 - (it - sinceMs).mod(1000L) }
    return formatTime((now.value - sinceMs).coerceAtLeast(0) / 1000)
}

/** Rounded up, so that it reaches 0:00 only when it rings. */
@Composable
private fun remainingTime(timer: TimerSnapshot): String {
    val now = rememberSeconds(timer) { timer.nextChangeMs(it) }
    return formatTime((timer.remainingAt(now.value) + 999) / 1000)
}

private fun TimerSnapshot.nextChangeMs(nowMs: Long): Long? {
    val remaining = remainingAt(nowMs)
    return if (isRunning && remaining > 0) remaining % 1000 + 1 else null
}

/** The current time, refreshed when a displayed second changes. [untilNext] is null once it stands still. */
@Composable
internal fun rememberSeconds(source: Any, untilNext: (nowMs: Long) -> Long?): State<Long> {
    val now = remember(source) { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(source) {
        while (true) {
            // Waiting for a frame also stops the loop while the window is not shown.
            withFrameNanos { now.longValue = SystemClock.elapsedRealtime() }
            delay(untilNext(now.longValue) ?: break)
        }
    }
    return now
}
