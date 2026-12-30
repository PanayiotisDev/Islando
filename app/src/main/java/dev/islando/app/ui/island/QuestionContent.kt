package dev.islando.app.ui.island

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.islando.app.R
import dev.islando.app.core.IslandAction
import dev.islando.app.core.LiveQuestion
import dev.islando.app.core.OngoingSnapshot
import dev.islando.app.ui.theme.IslandTheme
import kotlinx.coroutines.delay

/** The card opens by itself: a finger already on its way down must not send or pay anything. */
private const val READY_MS = 700L

/** The assistant asks before it sends, pays or deletes. */
@Composable
internal fun QuestionCard(
    activity: OngoingSnapshot,
    question: LiveQuestion,
    isCurrent: Boolean,
    onAction: (IslandAction) -> Unit,
) {
    var isReady by remember(question.id) { mutableStateOf(false) }
    LaunchedEffect(question.id) {
        delay(READY_MS)
        isReady = true
    }
    fun answer(isYes: Boolean) = onAction(IslandAction.AnswerQuestion(activity.key, question.id, isYes))
    Column(
        Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            // Starts below the camera.
            Modifier.padding(top = 24.dp, start = 2.dp).height(40.dp).revealed(0),
            horizontalArrangement = Arrangement.spacedBy(13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OngoingMark(activity, isSmall = false)
            Line(question.text, TitleStyle, Modifier.weight(1f), maxLines = 2)
        }
        Row(Modifier.revealed(1), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val button = Modifier.weight(1f)
            // Stopping is always safe.
            AnswerButton(stringResource(R.string.ui_stop), PhotoBackground, button, isCurrent) { answer(isYes = false) }
            AnswerButton(stringResource(R.string.ui_go_ahead), IslandTheme.look.send, button, isCurrent && isReady, IslandTheme.look.onFill) {
                answer(isYes = true)
            }
        }
    }
}

/** Teaching the assistant, or testing step by step: what it saw last, and its buttons. */
@Composable
internal fun ControlsCard(activity: OngoingSnapshot, isCurrent: Boolean, onAction: (IslandAction) -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            // Starts below the camera.
            Modifier.padding(top = 24.dp, start = 2.dp).height(40.dp).revealed(0),
            horizontalArrangement = Arrangement.spacedBy(13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OngoingMark(activity, isSmall = false)
            Column(Modifier.weight(1f)) {
                Line(activity.title, TitleStyle, isScrolling = isCurrent)
                if (activity.text.isNotEmpty()) Line(activity.text, BodyStyle)
            }
            activity.progress?.let { ProgressRing(it, 34.dp, 4.dp) }
        }
        Row(Modifier.revealed(1), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (button in activity.buttons) {
                AnswerButton(button.label, PhotoBackground, Modifier.weight(1f), isCurrent) {
                    onAction(IslandAction.PressButton(activity.key, button))
                }
            }
        }
    }
}

/** What the assistant found out, while it says it. */
@Composable
internal fun NoticeCard(
    activity: OngoingSnapshot,
    notice: LiveQuestion,
    isCurrent: Boolean,
    onAction: (IslandAction) -> Unit,
) {
    Row(
        Modifier.fillMaxSize().padding(start = 18.dp, end = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.revealed(0)) { OngoingMark(activity, isSmall = false) }
        Line(
            notice.text,
            BodyStyle.copy(color = IslandTheme.look.primary),
            Modifier.align(Alignment.Top).weight(1f).centredBelowCamera().revealed(0),
            maxLines = if (notice.isLong) 5 else 3,
        )
        activity.buttons.firstOrNull()?.let { button ->
            Box(Modifier.revealed(1)) {
                NotificationButton(button, isCurrent) { onAction(IslandAction.PressButton(activity.key, button)) }
            }
        }
    }
}

/** In the middle of the card, or lower if a long text would touch the camera. */
private fun Modifier.centredBelowCamera() = layout { measurable, constraints ->
    val text = measurable.measure(constraints.copy(minHeight = 0))
    val top = ((constraints.maxHeight - text.height) / 2).coerceAtLeast(25.dp.roundToPx())
    layout(text.width, constraints.maxHeight) { text.placeRelative(0, top) }
}

@Composable
private fun AnswerButton(
    label: String,
    background: Color,
    modifier: Modifier,
    isEnabled: Boolean,
    color: Color = IslandTheme.look.primary,
    onClick: () -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val isPressed by interactions.collectIsPressedAsState()
    val scale = animateFloatAsState(if (isPressed) 0.95f else 1f, spring(0.6f, 700f), label = "press")
    Box(
        modifier
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
            .height(40.dp)
            .background(background, CircleShape)
            .clickable(interactions, indication = null, enabled = isEnabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Line(label, TitleStyle.copy(color = color)) }
}
