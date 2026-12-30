package dev.islando.app.ui.family

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp

internal fun Modifier.softShadow(elevation: Dp, shape: Shape) =
    shadow(elevation, shape, clip = false, ambientColor = Color.Black, spotColor = Color.Black)

/** What is pressed gives way a little. Stands before shadow and background. */
@Composable
internal fun Modifier.givesWay(source: MutableInteractionSource, to: Float = 0.985f): Modifier {
    val isPressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (isPressed) to else 1f,
        FamilyMotion.spec(if (isPressed) FamilyMotion.PRESS else FamilyMotion.RELEASE),
        label = "gives way",
    )
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/** The main button: deep sand, slightly raised. One per screen. */
@Composable
internal fun FamilyButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = Family.colors
    val haptics = LocalHapticFeedback.current
    val shape = RoundedCornerShape(FamilyRadius.tile)
    val source = remember { MutableInteractionSource() }
    val isPressed by source.collectIsPressedAsState()
    val press by animateFloatAsState(
        if (isPressed) 1f else 0f,
        FamilyMotion.spec(if (isPressed) FamilyMotion.PRESS else FamilyMotion.RELEASE),
        label = "press",
    )
    Box(
        modifier
            .graphicsLayer {
                translationY = 1.dp.toPx() * press
                scaleX = 1f - 0.02f * press
                scaleY = scaleX
                shadowElevation = 9.dp.toPx() * (1f - 0.7f * press)
                ambientShadowColor = Color.Black
                spotShadowColor = Color.Black
                this.shape = shape
            }
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(c.buttonTop, c.buttonBottom).map { lerp(it, Color.Black, 0.06f * press) },
                ),
            )
            .border(
                1.dp,
                Brush.verticalGradient(0f to Color.White.copy(alpha = 0.07f), 0.3f to Color.Transparent),
                shape,
            )
            // The movement is the feedback.
            .clickable(source, indication = null, role = Role.Button) {
                haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                onClick()
            }
            .defaultMinSize(minHeight = 58.dp)
            .padding(horizontal = 22.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = FamilyType.button, color = c.onButton, textAlign = TextAlign.Center)
    }
}

/** An action beside or below a text: no fill, no outline. [description] is what a screen reader says. */
@Composable
internal fun QuietAction(text: String, description: String = text, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier
            // The text ends where the texts around it end; only the touch area reaches further.
            .offset(x = 12.dp)
            .givesWay(source, SMALL)
            .clickable(source, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = FamilyType.label, color = Family.colors.text)
    }
}

/** A bare icon that does something. */
@Composable
internal fun FamilyIconButton(icon: Int, description: String, iconSize: Dp, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier
            .size(48.dp)
            .givesWay(source, SMALL)
            .clickable(source, indication = null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(painterResource(icon), description, Modifier.size(iconSize), tint = Family.colors.text) }
}

/** Little things have to move more to be noticed. */
private const val SMALL = 0.92f

/** Two to four short options with one thumb that slides. */
@Composable
internal fun FamilySelector(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val c = Family.colors
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    // Large system text gets a second line instead of being cut off.
    val lines = if (density.fontScale > 1.3f) 2 else 1
    val height = with(density) { FamilyType.label.lineHeight.toDp() * lines + 12.dp }.coerceAtLeast(42.dp)
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .background(c.track, CircleShape)
            .border(1.dp, c.line, CircleShape)
            .padding(4.dp),
    ) {
        val segment = maxWidth / options.size
        val x by animateDpAsState(segment * selected, FamilyMotion.spec(FamilyMotion.SELECT), label = "thumb")
        Box(
            Modifier
                .offset { IntOffset(x.roundToPx(), 0) }
                .size(segment, height)
                .softShadow(5.dp, CircleShape)
                .background(c.raised, CircleShape),
        )
        Row(Modifier.selectableGroup()) {
            options.forEachIndexed { i, option ->
                val color by animateColorAsState(
                    if (i == selected) c.text else c.textMuted,
                    FamilyMotion.spec(FamilyMotion.SELECT),
                    label = "option",
                )
                Box(
                    Modifier
                        .width(segment)
                        .height(height)
                        .clip(CircleShape)
                        .selectable(i == selected, remember { MutableInteractionSource() }, null, role = Role.RadioButton) {
                            if (i != selected) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            onSelect(i)
                        }
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        option,
                        style = FamilyType.label,
                        color = color,
                        textAlign = TextAlign.Center,
                        maxLines = lines,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** On is bright, off is grey; never coloured. */
@Composable
internal fun FamilySwitch(isOn: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier.size(48.dp).familyToggle(isOn, onChange),
        contentAlignment = Alignment.Center,
    ) { SwitchTrack(isOn) }
}

/** Turns on and off with a light tick. The moving switch is the feedback. */
@Composable
internal fun Modifier.familyToggle(
    isOn: Boolean,
    onChange: (Boolean) -> Unit,
    source: MutableInteractionSource = remember { MutableInteractionSource() },
): Modifier {
    val haptics = LocalHapticFeedback.current
    return toggleable(isOn, source, null, role = Role.Switch) {
        haptics.performHapticFeedback(if (it) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
        onChange(it)
    }
}

@Composable
internal fun SwitchTrack(isOn: Boolean) {
    val c = Family.colors
    val x by animateDpAsState(if (isOn) 19.dp else 0.dp, FamilyMotion.spec(FamilyMotion.SWITCH), label = "switch")
    val track by animateColorAsState(
        if (isOn) c.text else lerp(c.card, c.textMuted, 0.38f),
        FamilyMotion.spec(FamilyMotion.SWITCH),
        label = "track",
    )
    Box(Modifier.size(width = 48.dp, height = 29.dp).background(track, CircleShape).padding(3.dp)) {
        Box(
            Modifier
                .offset { IntOffset(x.roundToPx(), 0) }
                .size(23.dp)
                .background(c.background, CircleShape),
        )
    }
}
