package dev.islando.app.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import dev.islando.app.R
import dev.islando.app.core.IslandController
import dev.islando.app.core.IslandSettings
import dev.islando.app.ui.family.Family
import dev.islando.app.ui.family.FamilyMotion
import dev.islando.app.ui.family.FamilySpace
import dev.islando.app.ui.family.FamilySwitchTile
import dev.islando.app.ui.family.FamilyType
import dev.islando.app.ui.family.QuietAction
import dev.islando.app.ui.family.fold
import dev.islando.app.ui.family.softShadow
import dev.islando.app.ui.family.tileSurface
import dev.islando.app.ui.family.unfold
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.drop

/** The island follows the saved value, so this is also the frame time of the live preview. */
private const val SAVE_INTERVAL_MS = 80L

/** An example on the island to look at, unless something real is going on. */
@Composable
internal fun SampleIsland(controller: IslandController) {
    LifecycleStartEffect(controller) {
        controller.showSample(true)
        onStopOrDispose { controller.showSample(false) }
    }
}

/** How the island looks. */
@Composable
internal fun StyleScreen(
    isOpen: Boolean,
    settings: IslandSettings,
    onLook: (Boolean) -> Unit,
    onColor: suspend (Int?) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(enabled = isOpen, onBack = onBack)
    Column(Modifier.fillMaxSize().padding(top = stageHeight(StageSize.HOME)).besideCutouts()) {
        PageTitle(R.string.ui_style_title, onBack)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = FamilySpace.screen, vertical = FamilySpace.control)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(FamilySpace.tileGap),
        ) {
            FamilySwitchTile(
                icon = R.drawable.ic_line_island,
                title = stringResource(R.string.ui_look_title),
                detail = stringResource(if (settings.usesAppLook) R.string.ui_look_on else R.string.ui_look_off),
                isOn = settings.usesAppLook,
                onChange = onLook,
            )
            ColorTile(settings.islandColor, onColor)
        }
    }
}

@Composable
private fun ColorTile(saved: Int?, onSave: suspend (Int?) -> Unit) {
    val c = Family.colors
    // The controls own the value while they are open; the store only receives it.
    var own by rememberSaveable(stateSaver = TintSaver) { mutableStateOf(saved?.let(Tint::of)) }
    val save by rememberUpdatedState(onSave)
    LaunchedEffect(Unit) {
        // Conflated: intermediate positions are skipped, the last one is always written.
        snapshotFlow { own?.color?.toArgb() }.drop(1).conflate().collect {
            save(it)
            delay(SAVE_INTERVAL_MS)
        }
    }
    val shown = own ?: Tint.of((if (c.isDark) Color.Black else Color.White).toArgb())

    Column(Modifier.tileSurface().padding(horizontal = FamilySpace.inside, vertical = FamilySpace.inside)) {
        Text(
            stringResource(R.string.ui_color_title),
            Modifier.semantics { heading() },
            style = FamilyType.label,
            color = c.text,
        )
        Text(
            stringResource(if (own == null) R.string.ui_color_original else R.string.ui_color_own),
            style = FamilyType.small,
            color = c.textMuted,
        )
        Choices(own) { own = it }
        TintSlider(
            R.string.ui_color_hue, shown.hue / 360f, "${shown.hue.roundToInt()}°", shown.color,
            List(7) { Color.hsv(it * 60f % 360f, 0.6f, 0.75f) },
        ) { own = shown.withHue(it * 360f) }
        TintSlider(
            R.string.ui_color_strength, shown.strength, percent(shown.strength), shown.color,
            listOf(0f, 1f).map { shown.copy(strength = it, brightness = shown.brightness.coerceAtLeast(0.3f)).color },
        ) { own = shown.withStrength(it) }
        TintSlider(
            R.string.ui_color_brightness, shown.brightness, percent(shown.brightness), shown.color,
            listOf(Color.Black, shown.copy(brightness = 1f).color),
        ) { own = shown.copy(brightness = it) }
        AnimatedVisibility(
            own != null,
            Modifier.align(Alignment.End),
            enter = FamilyMotion.unfold,
            exit = FamilyMotion.fold,
        ) { QuietAction(stringResource(R.string.ui_color_reset)) { own = null } }
    }
}

@Composable
private fun Choices(own: Tint?, onChoose: (Tint?) -> Unit) {
    val chosen = own?.color?.toArgb()
    FlowRow(
        Modifier.fillMaxWidth().padding(vertical = FamilySpace.tileGap).selectableGroup(),
        horizontalArrangement = Arrangement.SpaceBetween,
        maxItemsInEachRow = 5,
    ) {
        val original = Brush.linearGradient(0.5f to Color.White, 0.5f to Color.Black)
        Choice(original, stringResource(R.string.ui_color_original_choice), own == null) { onChoose(null) }
        Family.colors.choices.forEachIndexed { i, color ->
            // Compared as they are stored, because hue and strength round a little.
            val tint = Tint.of(color.toArgb())
            Choice(Brush.linearGradient(listOf(color, color)), stringResource(R.string.ui_color_choice, i + 1), chosen == tint.color.toArgb()) {
                onChoose(tint)
            }
        }
    }
}

@Composable
private fun Choice(fill: Brush, name: String, isChosen: Boolean, onChoose: () -> Unit) {
    val c = Family.colors
    val haptics = LocalHapticFeedback.current
    Box(
        Modifier
            .size(48.dp)
            .selectable(isChosen, remember { MutableInteractionSource() }, null, role = Role.RadioButton) {
                if (!isChosen) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                onChoose()
            }
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        if (isChosen) Spacer(Modifier.size(42.dp).border(2.dp, c.text, CircleShape))
        Spacer(Modifier.size(32.dp).background(fill, CircleShape).border(1.dp, c.line, CircleShape))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TintSlider(
    label: Int,
    value: Float,
    amount: String,
    color: Color,
    track: List<Color>,
    onChange: (Float) -> Unit,
) {
    val c = Family.colors
    val name = stringResource(label)
    Column(Modifier.padding(top = 8.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text(name, Modifier.weight(1f), style = FamilyType.small, color = c.text)
            Text(amount, style = FamilyType.numbers, color = c.textMuted)
        }
        Slider(
            value = value,
            onValueChange = onChange,
            modifier = Modifier.semantics {
                contentDescription = name
                stateDescription = amount
            },
            thumb = {
                Spacer(
                    Modifier
                        .size(26.dp)
                        .softShadow(3.dp, CircleShape)
                        .background(color, CircleShape)
                        .border(3.dp, Color.White, CircleShape),
                )
            },
            track = {
                Spacer(
                    Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .background(Brush.horizontalGradient(track), CircleShape)
                        .border(1.dp, c.line, CircleShape),
                )
            },
        )
    }
}

@Composable
private fun percent(share: Float) = stringResource(R.string.ui_color_percent, (share * 100).roundToInt())

/** A colour as the sliders see it. Keeps the hue of a grey, which a plain colour would forget. */
internal data class Tint(val hue: Float, val strength: Float, val brightness: Float) {
    val color: Color get() = Color.hsv(hue.coerceIn(0f, 360f), strength, brightness)

    /** White, grey and black have no hue to change, so they get some colour first. */
    fun withHue(hue: Float): Tint {
        val isColored = strength > 0.05f && brightness > 0.05f
        return if (isColored) copy(hue = hue) else Tint(hue, 0.5f, 0.5f)
    }

    /** Black stays black at any strength, so it gets lighter first. */
    fun withStrength(strength: Float) =
        copy(strength = strength, brightness = if (brightness > 0.05f) brightness else 0.5f)

    companion object {
        fun of(argb: Int): Tint {
            val (r, g, b) = listOf(16, 8, 0).map { (argb shr it and 0xFF) / 255f }
            val max = maxOf(r, g, b)
            val range = max - minOf(r, g, b)
            val sector = when {
                range == 0f -> 0f
                max == r -> ((g - b) / range + 6f) % 6f
                max == g -> (b - r) / range + 2f
                else -> (r - g) / range + 4f
            }
            return Tint(sector * 60f, if (max == 0f) 0f else range / max, max)
        }
    }
}

private val TintSaver = listSaver<Tint?, Float>(
    save = { if (it == null) emptyList() else listOf(it.hue, it.strength, it.brightness) },
    restore = { if (it.isEmpty()) null else Tint(it[0], it[1], it[2]) },
)
