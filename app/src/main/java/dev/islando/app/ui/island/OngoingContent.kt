package dev.islando.app.ui.island

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.islando.app.R
import dev.islando.app.core.AssistantPhase
import dev.islando.app.core.IslandAction
import dev.islando.app.core.IslandImage
import dev.islando.app.core.LiveButton
import dev.islando.app.core.OngoingKind
import dev.islando.app.core.OngoingSnapshot
import dev.islando.app.ui.theme.IslandTheme
import kotlinx.coroutines.delay

private const val BLINK_MS = 350
private const val BLINK_PAUSE_MS = 650L
private const val BLINK_ALPHA = 0.35f

internal val OngoingKind.label: Int
    get() = when (this) {
        OngoingKind.VOICE_RECORDING -> R.string.ui_voice_recording
        OngoingKind.SCREEN_RECORDING -> R.string.ui_screen_recording
        OngoingKind.STOPWATCH -> R.string.ui_stopwatch
        OngoingKind.TORCH -> R.string.ui_flashlight
        OngoingKind.TRANSFER,
        OngoingKind.GENERAL,
        OngoingKind.PLAIN,
        OngoingKind.ASSISTANT -> R.string.ui_open
    }

/** Named by its app; the others are called by what they do. */
private val OngoingSnapshot.hasOwnName: Boolean
    get() = kind == OngoingKind.GENERAL || kind == OngoingKind.PLAIN

private val OngoingSnapshot.color: Color
    get() = when (kind) {
        OngoingKind.VOICE_RECORDING, OngoingKind.SCREEN_RECORDING -> IslandTheme.look.red
        OngoingKind.STOPWATCH -> IslandTheme.look.time
        OngoingKind.TORCH, OngoingKind.TRANSFER, OngoingKind.GENERAL, OngoingKind.PLAIN,
        OngoingKind.ASSISTANT -> IslandTheme.look.primary
    }

@Composable
internal fun CompactOngoing(activity: OngoingSnapshot) = if (activity.kind == OngoingKind.TORCH) TorchRow(isOn = true) else EventRow(
    left = { OngoingMark(activity, isSmall = true) },
    right = {
        when {
            activity.hasTime -> EventLabel(ongoingTime(activity), activity.color)
            activity.shortText.isNotEmpty() -> EventLabel(activity.shortText, activity.color)
            activity.progress != null -> ProgressRing(activity.progress, 18.dp, 2.5.dp)
            activity.kind == OngoingKind.ASSISTANT -> PhaseMark(activity.phase)
        }
    },
)

/** Sound waves while the assistant hears the user, the red dot while it watches. */
@Composable
private fun PhaseMark(phase: AssistantPhase) {
    when (phase) {
        AssistantPhase.LISTENING -> Waveform(
            isPlaying = true,
            isLarge = false,
            accentArgb = IslandTheme.look.primary.toArgb(),
            modifier = Modifier.size(18.dp, 15.dp),
        )
        AssistantPhase.TEACHING -> RecordingDot(10.dp)
        AssistantPhase.WORKING -> Unit
    }
}

/** What stands for the activity: sound waves, a blinking dot, a watch or the picture of the app. */
@Composable
internal fun OngoingMark(activity: OngoingSnapshot, isSmall: Boolean) {
    val size = if (isSmall) 22.dp else 40.dp
    when (activity.kind) {
        OngoingKind.VOICE_RECORDING -> Waveform(
            isPlaying = activity.pausedElapsedMs == null,
            isLarge = false,
            accentArgb = activity.color.toArgb(),
            modifier = if (isSmall) Modifier.size(18.dp, 15.dp) else Modifier.size(34.dp, 28.dp),
        )
        OngoingKind.SCREEN_RECORDING -> Box(Modifier.size(size), contentAlignment = Alignment.Center) {
            RecordingDot(if (isSmall) 10.dp else 20.dp)
        }
        OngoingKind.STOPWATCH ->
            Glyph(R.drawable.ic_ui_stopwatch, size, activity.color)
        OngoingKind.TORCH ->
            Glyph(R.drawable.ic_ui_torch, size, activity.color)
        OngoingKind.TRANSFER, OngoingKind.GENERAL, OngoingKind.PLAIN, OngoingKind.ASSISTANT -> AppImage(
            activity.icon,
            Modifier.size(size).clip(RoundedCornerShape(if (isSmall) 5.dp else 10.dp)),
        )
    }
}

/** Two short fades and a rest, instead of drawing on every frame. */
@Composable
internal fun RecordingDot(diameter: Dp, isBlinking: Boolean = true) {
    val alpha = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        while (isBlinking && motionScale() > 0f) {
            delay(BLINK_PAUSE_MS)
            alpha.animateTo(BLINK_ALPHA, tween(BLINK_MS))
            alpha.animateTo(1f, tween(BLINK_MS))
        }
    }
    Box(
        Modifier
            .size(diameter)
            .graphicsLayer { this.alpha = alpha.value }
            .background(IslandTheme.look.red, CircleShape),
    )
}

@Composable
internal fun ProgressRing(progress: Float, diameter: Dp, strokeWidth: Dp) {
    val shown = remember { Animatable(progress) }
    LaunchedEffect(progress) { shown.animateTo(progress, spring(1f, 200f)) }
    Canvas(Modifier.size(diameter)) {
        drawRing(IslandTheme.look.accent, strokeWidth.toPx(), shown.value, alpha = 1f)
    }
}

@Composable
private fun ongoingTime(activity: OngoingSnapshot): String {
    val paused = activity.pausedElapsedMs
    return if (paused != null) formatTime(paused / 1000) else elapsedTime(activity.startedAtMs ?: 0)
}

@Composable
internal fun OngoingCard(activity: OngoingSnapshot, isCurrent: Boolean, onAction: (IslandAction) -> Unit) {
    Row(
        Modifier.fillMaxSize().opens(activity.key, isCurrent && activity.opensApp, onAction).padding(start = 18.dp, end = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.ridesOnStart().revealed(0)) { OngoingMark(activity, isSmall = false) }
        // Starts below the camera, therefore not centred.
        Column(Modifier.align(Alignment.Top).padding(top = 24.dp).weight(1f).ridesOnStart().revealed(0)) {
            val name = activity.title.ifEmpty { stringResource(activity.kind.label) }
            if (activity.hasTime) {
                Line(ongoingTime(activity), BodyStyle.copy(color = activity.color, fontFeatureSettings = "tnum"))
                Line(stringResource(activity.kind.label).takeIf { !activity.hasOwnName } ?: name, TitleStyle)
            } else {
                Line(name, TitleStyle, isScrolling = isCurrent)
                if (activity.text.isNotEmpty()) Line(activity.text, BodyStyle)
            }
        }
        Row(
            Modifier.ridesOnEnd().revealed(1),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            activity.progress?.let { ProgressRing(it, 34.dp, 4.dp) }
            // Next to the ring there is room for one only.
            for (button in activity.buttons.take(if (activity.progress == null) 2 else 1)) {
                NotificationButton(button, isCurrent) {
                    onAction(IslandAction.PressButton(activity.key, button))
                }
            }
        }
    }
}

/** Shows the icon the app gave it, otherwise its text. */
@Composable
internal fun NotificationButton(button: LiveButton, isEnabled: Boolean, onClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val isPressed by interactions.collectIsPressedAsState()
    val scale = animateFloatAsState(if (isPressed) 0.88f else 1f, spring(0.6f, 700f), label = "press")
    val isStop = button.index == LiveButton.STOP
    val shape = if (button.icon != null || isStop) Modifier.size(ButtonSize) else Modifier.height(36.dp).widthIn(44.dp, 84.dp)
    Box(
        Modifier
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
            .then(shape)
            .background(PhotoBackground, CircleShape)
            .clickable(interactions, indication = null, enabled = isEnabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = button.label },
        contentAlignment = Alignment.Center,
    ) {
        if (isStop) {
            Glyph(R.drawable.ic_ui_stop, 26.dp, IslandTheme.look.red)
        } else if (button.icon != null) {
            AppImage(button.icon, Modifier.size(24.dp), IslandTheme.look.primary)
        } else {
            EventLabel(button.label, IslandTheme.look.primary, Modifier.padding(horizontal = 10.dp))
        }
    }
}

/** An icon in its own colours, or in one. */
@Composable
internal fun AppImage(image: IslandImage?, modifier: Modifier, tint: Color? = null) {
    val bitmap = image?.bitmap ?: return
    val color = tint ?: IslandTheme.look.primary.takeIf { image.isGlyph }
    Image(
        bitmap = bitmap,
        contentDescription = null,
        modifier = modifier,
        colorFilter = color?.let(ColorFilter::tint),
        filterQuality = FilterQuality.Medium,
    )
}
