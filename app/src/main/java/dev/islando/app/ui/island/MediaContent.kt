package dev.islando.app.ui.island

import android.os.SystemClock
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.islando.app.R
import dev.islando.app.core.IslandAction
import dev.islando.app.core.IslandImage
import dev.islando.app.core.MediaSnapshot
import dev.islando.app.ui.theme.IslandTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val ART_FADE_MS = 250
private const val ART_GLYPH_SHARE = 0.45f

private const val BAR_COUNT = 6
private const val BAR_WIDTH_SHARE = 0.115f
private const val BAR_MIN_LEVEL = 0.2f

/**
 * Pauses a little shorter than a multiple of the frame time, for 30 updates per second in the player
 * and 15 in the pill. The pill may stay for hours, and its bars are too small to show a difference.
 */
private const val BAR_PAUSE_MS = 28L
private const val SMALL_BAR_PAUSE_MS = 60L
private const val BAR_MAX_STEP_MS = 100L
private const val BAR_SETTLE_MS = 250f

private const val TICK_MS = 250L
private const val SEEK_HOLD_MS = 1_000L
private const val NOT_SCRUBBING = -1L

private const val PRESS_IN_MS = 90
private const val PRESSED_SCALE = 0.85f
private const val DISC_ALPHA = 0.08f
private const val SWAP_MS = 180
private const val SWAP_SCALE = 0.6f
private const val NUDGE_DP = 4f

// Positions on the card, from its top left corner.
private val HeaderTop = 18.dp
private val HeaderHeight = 56.dp
private val HeaderTextStart = 87.dp
private val HeaderTextEnd = 54.dp
private val TimeRowTop = 80.dp
private val TimeRowHeight = 36.dp

/** The touch areas start where the one of the time row ends, so the glyphs sit above their middle. */
private val ControlsTop = 116.dp
private val ControlHeight = 48.dp
private val ControlWidth = 70.dp
private val ControlCenterY = 19.dp
private val GlyphSize = 34.dp
private val DiscRadius = 22.dp

private val BarHeight = 6.dp
private val TouchedBarHeight = 11.dp

private val PlayerTitleStyle get() = TitleStyle.copy(fontSize = 15.5.sp)
private val PlayerArtistStyle get() = BodyStyle.copy(fontSize = 15.sp, lineHeight = TitleStyle.lineHeight)

/** Fills its bounds; the caller clips. */
@Composable
internal fun ArtworkImage(art: IslandImage?, modifier: Modifier) {
    Crossfade(
        targetState = art,
        modifier = modifier.background(IslandTheme.look.art),
        animationSpec = tween(ART_FADE_MS),
        label = "artwork",
    ) { shown ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val bitmap = shown?.bitmap
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    filterQuality = FilterQuality.Medium,
                )
            } else {
                Image(
                    painter = painterResource(IslandTheme.look.icon(R.drawable.ic_ui_music)),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(ART_GLYPH_SHARE),
                    colorFilter = ColorFilter.tint(IslandTheme.look.secondary),
                )
            }
        }
    }
}

/** Decorative; the bars do not follow the sound. They settle to dots when nothing plays. */
@Composable
internal fun Waveform(isPlaying: Boolean, isLarge: Boolean, accentArgb: Int?, modifier: Modifier) {
    val color = accentArgb?.let { Color(it) } ?: IslandTheme.look.primary
    var clockMs by remember { mutableLongStateOf(0L) }
    var amplitude by remember { mutableFloatStateOf(if (isPlaying) 1f else 0f) }
    LaunchedEffect(isPlaying, isLarge) {
        var lastNanos = 0L
        while (isPlaying || amplitude > 0f) {
            // Waiting for a frame also stops the loop while the window is not shown.
            withFrameNanos { now ->
                val stepMs = if (lastNanos == 0L) {
                    0L
                } else {
                    ((now - lastNanos) / 1_000_000).coerceAtMost(BAR_MAX_STEP_MS)
                }
                lastNanos = now
                // The same everywhere, so that one layer can take over from another.
                clockMs = now / 1_000_000
                val change = stepMs / BAR_SETTLE_MS
                amplitude = (amplitude + if (isPlaying) change else -change).coerceIn(0f, 1f)
            }
            delay(if (isLarge) BAR_PAUSE_MS else SMALL_BAR_PAUSE_MS)
        }
    }
    Spacer(
        modifier
            .graphicsLayer {}
            .drawBehind {
                val barWidth = size.width * BAR_WIDTH_SHARE
                val pitch = (size.width - barWidth) / (BAR_COUNT - 1)
                for (i in 0 until BAR_COUNT) {
                    val full = size.height * barLevel(i, clockMs)
                    val height = barWidth + (full - barWidth) * amplitude
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(pitch * i, (size.height - height) / 2f),
                        size = Size(barWidth, height),
                        cornerRadius = CornerRadius(barWidth / 2f),
                    )
                }
            },
    )
}

/** Glides from one random target to the next; each bar has its own pace. */
private fun barLevel(index: Int, clockMs: Long): Float {
    val periodMs = 230L + index * 3 % 7 * 25L
    val step = (clockMs / periodMs).toInt()
    val t = (clockMs % periodMs).toFloat() / periodMs
    val from = barTarget(index, step)
    val to = barTarget(index, step + 1)
    return from + (to - from) * t * t * (3f - 2f * t)
}

private fun barTarget(index: Int, step: Int): Float {
    var hash = index * 374761393 + step * 668265263
    hash = (hash xor (hash ushr 13)) * 1274126177
    val random = ((hash ushr 16) and 0xFF) / 255f
    val reach = when (index) {
        0, BAR_COUNT - 1 -> 0.6f
        1, BAR_COUNT - 2 -> 0.85f
        else -> 1f
    }
    return BAR_MIN_LEVEL + (1f - BAR_MIN_LEVEL) * reach * random
}

/**
 * Leaves the places of the art and the sound bars empty; the container draws both. [isCurrent] is
 * false while the card fades out; it must not open the media app then.
 */
@Composable
internal fun ExpandedMediaContent(
    media: MediaSnapshot,
    isCurrent: Boolean,
    onAction: (IslandAction) -> Unit,
) {
    val act by rememberUpdatedState(onAction)
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .padding(top = HeaderTop)
                .fillMaxWidth()
                .height(HeaderHeight)
                .clickable(
                    interactionSource = null,
                    indication = null,
                    enabled = isCurrent,
                    onClickLabel = stringResource(R.string.ui_open_player),
                ) { act(IslandAction.OpenMediaApp) },
            contentAlignment = Alignment.CenterStart,
        ) {
            Column(Modifier.padding(start = HeaderTextStart, end = HeaderTextEnd).ridesOnStart().revealed(0)) {
                Line(media.title, PlayerTitleStyle, isScrolling = isCurrent)
                if (media.artist.isNotEmpty()) Line(media.artist, PlayerArtistStyle)
            }
        }
        if (media.durationMs > 0) {
            // A new track must not inherit a scrub position.
            key(media.sessionId, media.title, media.durationMs, media.canSeek) {
                TimeRow(
                    media,
                    Modifier
                        .padding(start = 20.dp, top = TimeRowTop, end = 20.dp)
                        .fillMaxWidth()
                        .height(TimeRowHeight)
                        .revealed(0),
                    onAction,
                )
            }
        }
        Row(Modifier.align(Alignment.TopCenter).padding(top = ControlsTop).revealed(1)) {
            Control(
                R.string.ui_previous, media.canSkipPrevious,
                onClick = { act(IslandAction.SkipPrevious) },
                nudgeDp = -NUDGE_DP,
            ) { tint -> Glyph(R.drawable.ic_ui_previous, GlyphSize, tint) }
            Control(
                if (media.isPlaying) R.string.ui_pause else R.string.ui_play,
                media.canPlayPause,
                onClick = { act(IslandAction.TogglePlayPause) },
            ) { tint -> PlayPauseGlyph(media.isPlaying, tint) }
            Control(
                R.string.ui_next, media.canSkipNext,
                onClick = { act(IslandAction.SkipNext) },
                nudgeDp = NUDGE_DP,
            ) { tint -> Glyph(R.drawable.ic_ui_next, GlyphSize, tint) }
        }
    }
}

/** [nudgeDp] is how far the glyph hops sideways on a click. */
@Composable
private fun Control(
    label: Int,
    enabled: Boolean,
    onClick: () -> Unit,
    nudgeDp: Float = 0f,
    glyph: @Composable (tint: Color) -> Unit,
) {
    val description = stringResource(label)
    val interactions = remember { MutableInteractionSource() }
    val press = remember { Animatable(0f) }
    val nudge = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(interactions) {
        interactions.interactions.filterIsInstance<PressInteraction>().collectLatest {
            // Also finished after the release, otherwise a quick tap would show nothing.
            if (press.value < 1f) press.animateTo(1f, tween(PRESS_IN_MS))
            if (it !is PressInteraction.Press) {
                press.animateTo(0f, spring(dampingRatio = 0.6f, stiffness = 500f))
            }
        }
    }
    Box(
        Modifier
            .size(ControlWidth, ControlHeight)
            .clickable(
                interactionSource = interactions,
                indication = null,
                enabled = enabled,
                role = Role.Button,
            ) {
                onClick()
                if (nudgeDp != 0f) {
                    scope.launch {
                        nudge.animateTo(nudgeDp, tween(PRESS_IN_MS))
                        nudge.animateTo(0f, spring(dampingRatio = 0.6f, stiffness = 400f))
                    }
                }
            }
            .semantics { contentDescription = description }
            .drawBehind {
                val shown = press.value.coerceIn(0f, 1f)
                if (shown > 0f) {
                    drawCircle(
                        color = IslandTheme.look.primary,
                        radius = DiscRadius.toPx() * (0.8f + 0.2f * shown),
                        center = Offset(size.width / 2f, ControlCenterY.toPx()),
                        alpha = DISC_ALPHA * shown,
                    )
                }
            },
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(
            Modifier
                .padding(top = ControlCenterY - GlyphSize / 2)
                .graphicsLayer {
                    val scale = 1f - (1f - PRESSED_SCALE) * press.value
                    scaleX = scale
                    scaleY = scale
                    translationX = nudge.value.dp.toPx()
                },
        ) {
            glyph(if (enabled) IslandTheme.look.primary else IslandTheme.look.disabled)
        }
    }
}

@Composable
private fun PlayPauseGlyph(isPlaying: Boolean, tint: Color) {
    val playing = animateFloatAsState(
        if (isPlaying) 1f else 0f, tween(SWAP_MS), label = "play pause",
    )
    Box {
        Glyph(R.drawable.ic_ui_play, GlyphSize, tint, modifier = Modifier.swapped { 1f - playing.value })
        Glyph(R.drawable.ic_ui_pause, GlyphSize, tint, modifier = Modifier.swapped { playing.value })
    }
}

private fun Modifier.swapped(presence: () -> Float) = graphicsLayer {
    val shown = presence()
    alpha = shown
    val scale = SWAP_SCALE + (1f - SWAP_SCALE) * shown
    scaleX = scale
    scaleY = scale
}

@Composable
private fun TimeRow(media: MediaSnapshot, modifier: Modifier, onAction: (IslandAction) -> Unit) {
    val act by rememberUpdatedState(onAction)
    val playback by rememberUpdatedState(media.playback)
    val duration = media.durationMs
    var nowMs by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var isPressed by remember { mutableStateOf(false) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubMs by remember { mutableLongStateOf(NOT_SCRUBBING) }
    var seeks by remember { mutableIntStateOf(0) }

    fun positionMs() = if (scrubMs != NOT_SCRUBBING) scrubMs else playback.at(nowMs, duration)
    fun seekTo(targetMs: Long) {
        scrubMs = targetMs
        seeks++
        act(IslandAction.SeekTo(targetMs))
    }

    LaunchedEffect(media.playback) {
        while (true) {
            // Waiting for a frame also stops the loop while the window is not shown.
            withFrameNanos { nowMs = SystemClock.elapsedRealtime() }
            if (media.playback.speed == 0f) break
            delay(TICK_MS)
        }
    }
    LaunchedEffect(seeks, isScrubbing) {
        // Hold the target until the player reports its new position, so the bar does not jump back.
        if (isScrubbing || scrubMs == NOT_SCRUBBING) return@LaunchedEffect
        withTimeoutOrNull(SEEK_HOLD_MS) { snapshotFlow { playback }.drop(1).first() }
        scrubMs = NOT_SCRUBBING
    }

    val touched = animateFloatAsState(
        if (isPressed || isScrubbing) 1f else 0f,
        spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow),
        label = "scrubbing",
    )
    val seconds by remember { derivedStateOf { positionMs() / 1000 } }
    val timeColor = remember {
        ColorProducer {
            lerp(IslandTheme.look.secondary, IslandTheme.look.primary, touched.value.coerceIn(0f, 1f))
        }
    }
    val label = stringResource(R.string.ui_position)
    val total = formatTime(duration / 1000)
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TimeText(widest = total, TextAlign.Start, timeColor) { formatTime(seconds) }
        Spacer(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .semantics {
                    contentDescription = label
                    progressBarRangeInfo = ProgressBarRangeInfo(
                        (seconds * 1000f / duration).coerceIn(0f, 1f), 0f..1f,
                    )
                    if (media.canSeek) {
                        setProgress { fraction ->
                            seekTo((fraction.coerceIn(0f, 1f) * duration).toLong())
                            true
                        }
                    }
                }
                .then(
                    if (!media.canSeek) Modifier else Modifier
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onPress = {
                                    isPressed = true
                                    tryAwaitRelease()
                                    isPressed = false
                                },
                            ) { seekTo(timeAt(it.x, size.width, duration)) }
                        }
                        .pointerInput(Unit) {
                            detectHorizontalDragGestures(
                                onDragStart = {
                                    isScrubbing = true
                                    scrubMs = timeAt(it.x, size.width, duration)
                                    act(IslandAction.Interacted)
                                },
                                onDragEnd = {
                                    isScrubbing = false
                                    act(IslandAction.Interacted)
                                    seekTo(scrubMs)
                                },
                                onDragCancel = {
                                    isScrubbing = false
                                    scrubMs = NOT_SCRUBBING
                                    act(IslandAction.Interacted)
                                },
                            ) { change, _ ->
                                scrubMs = timeAt(change.position.x, size.width, duration)
                            }
                        },
                )
                .graphicsLayer {}
                .drawBehind {
                    val grown = touched.value
                    val height = (BarHeight + (TouchedBarHeight - BarHeight) * grown).toPx() * IslandTheme.look.lineShare
                    val topLeft = Offset(0f, (size.height - height) / 2f)
                    val bar = Size(size.width, height)
                    val corner = CornerRadius(height / 2f)
                    drawRoundRect(IslandTheme.look.track, topLeft, bar, corner)
                    clipRect(right = size.width * positionMs() / duration) {
                        drawRoundRect(
                            lerp(IslandTheme.look.progress, IslandTheme.look.primary, grown.coerceIn(0f, 1f)),
                            topLeft, bar, corner,
                        )
                    }
                },
        )
        TimeText(widest = "-$total", TextAlign.End, timeColor) {
            "-" + formatTime(duration / 1000 - seconds)
        }
    }
}

/** As wide as [widest], so that the bar keeps its length while the time runs. */
@Composable
private fun TimeText(widest: String, align: TextAlign, color: ColorProducer, text: () -> String) {
    val measurer = rememberTextMeasurer()
    val style = TimeStyle
    val widthPx = remember(measurer, widest, style) { measurer.measure(widest, style).size.width }
    BasicText(
        text = text(),
        modifier = Modifier.width(with(LocalDensity.current) { widthPx.toDp() }),
        style = style.copy(textAlign = align),
        softWrap = false,
        maxLines = 1,
        color = color,
    )
}

private fun timeAt(x: Float, width: Int, durationMs: Long): Long =
    ((x / width).coerceIn(0f, 1f) * durationMs).toLong()

internal fun formatTime(totalSeconds: Long): String {
    val hours = totalSeconds / 3600
    val minutes = totalSeconds / 60 % 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}
