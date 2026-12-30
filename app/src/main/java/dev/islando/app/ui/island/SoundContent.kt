package dev.islando.app.ui.island

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.preferredFrameRate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import dev.islando.app.R
import dev.islando.app.core.RingerMode
import dev.islando.app.core.SystemPulse
import dev.islando.app.ui.theme.IslandTheme
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.delay

private val GlyphSize = 20.dp
private val CapsuleWidth = 30.dp

/** Size of the bell in the red capsule, as a share of [GlyphSize]. */
private const val BELL_IN_CAPSULE = 0.7f
private val MORPH_BLUR = 5.dp
private val ROLL_DISTANCE = 11.dp
private const val MIN_BLUR_PX = 0.5f

/** A push of the bell in degrees per second; the first swing reaches about 11 degrees. */
private const val PUSH = 350f
private const val FIRST_PUSH_DELAY_MS = 220
private const val PUSH_DELAY_MS = 90

/** From loud to quiet, in the order in which they roll past. */
private enum class Sound { VOLUME, RING, VIBRATE, SILENT }

/**
 * Ringer mode and ringer volume in the elastic style. Always the same content, so that one turns into the other: the red
 * capsule grows around the bell, the slash is drawn, and the words roll like a wheel.
 */
@Composable
internal fun SoundRow(pulse: SystemPulse) {
    val level = (pulse as? SystemPulse.RingerVolume)?.level
    val sound = when ((pulse as? SystemPulse.RingerChanged)?.mode) {
        RingerMode.RING -> Sound.RING
        RingerMode.VIBRATE -> Sound.VIBRATE
        RingerMode.SILENT -> Sound.SILENT
        null -> Sound.VOLUME
    }
    // Still needed while the slider rolls away.
    var lastLevel by remember { mutableStateOf(level ?: 0f) }
    SideEffect { if (level != null) lastLevel = level }
    EventRow(
        left = { SoundGlyph(sound) },
        right = {
            RollingStack(sound, { it.ordinal }) {
                when (it) {
                    Sound.VOLUME -> VolumeBar(level ?: lastLevel)
                    Sound.RING -> EventLabel(stringResource(R.string.ui_ring), IslandTheme.look.primary)
                    Sound.VIBRATE -> EventLabel(stringResource(R.string.ui_vibrate), IslandTheme.look.primary)
                    Sound.SILENT -> EventLabel(stringResource(R.string.ui_silent), IslandTheme.look.red)
                }
            }
        },
    )
}

@Composable
private fun SoundGlyph(sound: Sound) {
    val silent by animateFloatAsState(if (sound == Sound.SILENT) 1f else 0f, Motion.Morph)
    val vibrate by animateFloatAsState(if (sound == Sound.VIBRATE) 1f else 0f, Motion.Morph)
    val swing = remember { Animatable(0f) }
    val isFirst = remember { booleanArrayOf(true) }
    LaunchedEffect(sound) {
        val wait = if (isFirst[0]) FIRST_PUSH_DELAY_MS else PUSH_DELAY_MS
        isFirst[0] = false
        if (sound == Sound.RING || sound == Sound.SILENT) {
            delay((wait * motionScale()).toLong())
            swing.animateTo(0f, spring(0.2f, 630f), initialVelocity = PUSH)
        } else {
            swing.animateTo(0f, Motion.Morph)
        }
    }
    val description = if (sound == Sound.VOLUME) stringResource(R.string.ui_ringer_volume) else null
    Box(
        Modifier
            .size(CapsuleWidth, GlyphSize)
            .preferredFrameRate(120f)
            .semantics { if (description != null) contentDescription = description }
            .drawBehind {
                // Starts as a dot behind the bell.
                val shown = silent.coerceIn(0f, 1f)
                if (shown == 0f) return@drawBehind
                val height = size.height * lerp(0.5f, 1f, silent)
                val width = lerp(height, size.width, silent)
                val centerX = bellCenter(silent)
                drawRoundRect(
                    IslandTheme.look.redFill,
                    Offset(centerX - width / 2f, (size.height - height) / 2f),
                    Size(width, height),
                    CornerRadius(height / 2f),
                    alpha = (shown * 2f).coerceAtMost(1f),
                )
            },
    ) {
        Glyph(
            R.drawable.ic_ui_bell, GlyphSize,
            lerp(IslandTheme.look.primary, IslandTheme.look.onFill, silent.coerceIn(0f, 1f)),
            Modifier
                .graphicsLayer {
                    translationX = bellCenter(silent) - size.width / 2f
                    val scale = lerp(1f, BELL_IN_CAPSULE, silent)
                    morph(1f - vibrate, scale)
                    // Lets the slash cut its gap out of the bell alone.
                    compositingStrategy = CompositingStrategy.Offscreen
                    transformOrigin = TransformOrigin(0.5f, 0.1f)
                    // The scale must not lift the bell out of the middle.
                    translationY = size.height * 0.4f * (1f - scaleY)
                    rotationZ = swing.value + 24f * vibrate
                }
                .drawWithContent {
                    drawContent()
                    drawSlash(silent.coerceIn(0f, 1f))
                },
        )
        Glyph(
            R.drawable.ic_ui_vibrate, GlyphSize, IslandTheme.look.primary,
            Modifier.graphicsLayer {
                morph(vibrate, 1f)
                rotationZ = -24f * (1f - vibrate)
            },
        )
    }
}

/** In a box as wide as the capsule: alone the bell stands at its start, like every other glyph. */
private fun Density.bellCenter(silent: Float) =
    lerp(GlyphSize.toPx() / 2f, CapsuleWidth.toPx() / 2f, silent)

/** Comes and goes small and blurred. */
private fun GraphicsLayerScope.morph(shown: Float, fullScale: Float) {
    val visible = shown.coerceIn(0f, 1f)
    val blur = MORPH_BLUR.toPx() * (1f - visible)
    alpha = visible
    scaleX = fullScale * lerp(0.6f, 1f, shown)
    scaleY = scaleX
    renderEffect = if (blur < MIN_BLUR_PX) null else BlurEffect(blur, blur, TileMode.Decal)
}

/** In the units of ic_ui_bell. One line cuts a gap beside the visible one. */
private fun ContentDrawScope.drawSlash(progress: Float) {
    if (progress <= 0.02f) return
    val shown = (progress * 2.5f).coerceAtMost(1f)
    val unit = size.width / 24f
    val start = Offset(3.5f, 3.5f) * unit
    val end = lerp(start, Offset(20.5f, 20.5f) * unit, progress)
    val aside = Offset(1.35f, -1.35f) * unit
    drawLine(
        Color.Black, start + aside, end + aside, 2.1f * unit, StrokeCap.Butt,
        alpha = shown, blendMode = BlendMode.DstOut,
    )
    drawLine(IslandTheme.look.onFill, start, end, 1.9f * unit, StrokeCap.Round, alpha = shown)
}

/**
 * Shows [current] and rolls it in from the side on which it lies by [rank]: a higher one comes from
 * below. Can be turned around at any moment, because every item simply heads for its place.
 */
@Composable
internal fun <T : Any> RollingStack(current: T, rank: (T) -> Int, content: @Composable (T) -> Unit) {
    var shown by remember { mutableStateOf(listOf(current)) }
    val last = remember { arrayOf<Any>(current) }
    @Suppress("UNCHECKED_CAST")
    val previous = last[0] as T
    val all = if (current in shown) shown else shown + current
    SideEffect {
        shown = all
        last[0] = current
    }
    Box(contentAlignment = Alignment.CenterEnd) {
        for (item in all) {
            key(item) {
                val place = remember { Animatable((rank(item) - rank(previous)).toFloat().sign) }
                val target = (rank(item) - rank(current)).toFloat().sign
                LaunchedEffect(target) {
                    place.animateTo(target, Motion.Morph)
                    if (target != 0f) shown = shown - item
                }
                Box(
                    Modifier.preferredFrameRate(120f).graphicsLayer {
                        val away = abs(place.value).coerceAtMost(1f)
                        val blur = MORPH_BLUR.toPx() * away
                        alpha = (1f - 1.25f * away).coerceAtLeast(0f)
                        translationY = ROLL_DISTANCE.toPx() * place.value
                        renderEffect = if (blur < MIN_BLUR_PX) null else BlurEffect(blur, blur, TileMode.Decal)
                    },
                ) { content(item) }
            }
        }
    }
}
