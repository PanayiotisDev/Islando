package dev.islando.app.ui.island

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.islando.app.R
import dev.islando.app.core.RingerMode
import dev.islando.app.core.SystemPulse
import dev.islando.app.ui.theme.IslandTheme
import kotlin.math.PI
import kotlin.math.sin

private const val SWING_MS = 500
private const val SWING_COUNT = 2f

/** The first swing reaches about 14 degrees of it. */
private const val SWING_DEGREES = 16f

/** Ringer mode and ringer volume in the original style, where one simply replaces the other. */
@Composable
internal fun RingerRow(pulse: SystemPulse) {
    when (pulse) {
        is SystemPulse.RingerChanged -> ModeRow(pulse.mode)
        is SystemPulse.RingerVolume -> EventRow(
            left = {
                Glyph(
                    R.drawable.ic_ui_bell, EventGlyphSize, IslandTheme.look.primary,
                    description = stringResource(R.string.ui_ringer_volume),
                )
            },
            right = { VolumeBar(pulse.level) },
        )
        else -> Unit
    }
}

@Composable
private fun ModeRow(mode: RingerMode) {
    val color = if (mode == RingerMode.SILENT) IslandTheme.look.red else IslandTheme.look.primary
    val label = when (mode) {
        RingerMode.RING -> R.string.ui_ring
        RingerMode.VIBRATE -> R.string.ui_vibrate
        RingerMode.SILENT -> R.string.ui_silent
    }
    EventRow(
        left = {
            val motion = if (mode == RingerMode.VIBRATE) Modifier else Modifier.swinging()
            if (mode == RingerMode.SILENT) {
                Box(
                    Modifier.size(width = 30.dp, height = 20.dp).background(IslandTheme.look.redFill, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Glyph(mode.icon, 14.dp, IslandTheme.look.onFill, modifier = motion) }
            } else {
                Glyph(mode.icon, EventGlyphSize, color, modifier = motion)
            }
        },
        right = { EventLabel(stringResource(label), color) },
    )
}

/** Hangs from its top and swings out once after appearing. */
@Composable
private fun Modifier.swinging(): Modifier {
    val time = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        time.animateTo(1f, tween(SWING_MS, START_DELAY_MS, LinearEasing))
    }
    return graphicsLayer {
        val t = time.value
        transformOrigin = TransformOrigin(0.5f, 0.1f)
        rotationZ = SWING_DEGREES * (1f - t) * sin(t * SWING_COUNT * 2f * PI.toFloat())
    }
}

private val RingerMode.icon: Int
    get() = when (this) {
        RingerMode.RING -> R.drawable.ic_ui_bell
        RingerMode.VIBRATE -> R.drawable.ic_ui_vibrate
        RingerMode.SILENT -> R.drawable.ic_ui_bell_off
    }
