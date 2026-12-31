package dev.islando.app.ui.island

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.preferredFrameRate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.zIndex
import dev.islando.app.R
import dev.islando.app.core.CallSnapshot
import dev.islando.app.core.IslandAction
import dev.islando.app.core.IslandGeometry
import dev.islando.app.core.IslandUiState
import dev.islando.app.core.LiveActivity
import dev.islando.app.core.MediaSnapshot
import dev.islando.app.core.MessageSnapshot
import dev.islando.app.core.MotionStyle
import dev.islando.app.core.NotifiedActivity
import dev.islando.app.core.OngoingKind
import dev.islando.app.core.OngoingSnapshot
import dev.islando.app.core.PxRect
import dev.islando.app.core.SystemPulse
import dev.islando.app.core.TimerSnapshot
import dev.islando.app.core.WindowBounds
import dev.islando.app.core.atCamera
import dev.islando.app.core.isOpened
import dev.islando.app.core.opensItself
import dev.islando.app.core.others
import dev.islando.app.core.second
import dev.islando.app.ui.theme.IslandTheme
import kotlin.math.abs
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** On cards only. The space beside the camera is fixed, so content there does not scale at all. */
private const val MAX_FONT_SCALE = 1.15f
private const val TARGET_FRAME_RATE = 120f

/**
 * Renders [state] inside the overlay window. [onSettled] is called with a state once its motion has
 * finished, and never for a state that was replaced before that.
 */
@Composable
fun IslandOverlay(
    state: IslandUiState,
    geometry: IslandGeometry,
    style: MotionStyle,
    onAction: (IslandAction) -> Unit,
    onSettled: (IslandUiState) -> Unit,
) {
    val settled by rememberUpdatedState(onSettled)
    if (state == IslandUiState.Hidden) {
        // Leaving the composition also makes the next state grow out of the camera again.
        LaunchedEffect(geometry) { settled(state) }
        return
    }

    val shape = remember { IslandShape(geometry) }
    val lowered = remember { LoweredCard() }
    val pill = state.atCamera
    val isClosing = state.loweredId == null && lowered.sheets.isNotEmpty()
    val swipe = remember { SwipeOffset() }
    val reveals = remember { RevealTracker() }
    LaunchedEffect(state, geometry, swipe.departures) {
        if (swipe.isLeaving) {
            swipe.leave()
            shape.resetToAnchor(geometry)
            swipe.reset()
        }
        coroutineScope {
            launch {
                shape.moveSecond(pill, geometry, style) {
                    if (isClosing) lowered.awaitRoomBeside(geometry.frameFor(pill).bounds, geometry)
                }
            }
            launch { lowered.moveTo(state, geometry, style, reveals) }
            shape.moveTo(pill, geometry, style, isCovered = isClosing)
        }
        reveals.awaitRest()
        settled(state)
    }
    LaunchedEffect(shape.isPressed, state.isOpened) { shape.followPress(state.isOpened) }
    LaunchedEffect(shape.isPulled, shape.releases) { shape.letGo() }
    val peekKey = (state as? IslandUiState.NotificationPeek)?.notification?.key
    LaunchedEffect(peekKey) {
        // The banner timed out or was replaced under the finger.
        if (!swipe.isLeaving) swipe.springBack()
    }

    val draft = remember { ReplyDraft() }
    val fontScale = LocalDensity.current.fontScale.coerceAtMost(MAX_FONT_SCALE)
    CompositionLocalProvider(
        LocalDensity provides Density(geometry.density, fontScale),
        // The geometry is physical, so the content must not mirror either.
        LocalLayoutDirection provides LayoutDirection.Ltr,
        LocalMotionStyle provides style,
        LocalReplyDraft provides draft,
    ) {
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().graphicsLayer { with(swipe) { applyOffset() } }) {
                // First, so that it comes out from behind the pill. On its way back it covers the pill.
                for (sheet in lowered.sheets) {
                    key(sheet) {
                        Box(Modifier.fillMaxSize().zIndex(if (sheet.foldsInto(state)) 1f else 0f)) {
                            LoweredCardLayer(sheet, state, geometry, reveals, onAction)
                        }
                    }
                }
                // Own layer: only frames that move the shape ask for the high frame rate.
                Spacer(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {}
                        .preferredFrameRate(TARGET_FRAME_RATE)
                        .drawBehind {
                            with(shape) {
                                drawShape(geometry.axisFraction)
                                drawCamera(geometry.axisFraction)
                            }
                        },
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .drawWithContent { with(shape) { drawClipped(geometry.axisFraction) } }
                        .graphicsLayer { with(shape) { applyPull(geometry.axisFraction) } },
                ) {
                    // New content waits until a dismissed banner is gone.
                    Layers(pill, geometry, shape, reveals, canShow = !swipe.isLeaving, isClosing, onAction)
                }
                SecondLayer(pill, geometry, shape, reveals, isClosing)
            }
            when (state) {
                is IslandUiState.CompactMedia,
                is IslandUiState.CompactLive,
                is IslandUiState.ExpandedMedia,
                is IslandUiState.ExpandedLive -> PillTouchAreas(state, geometry, shape, onAction)
                IslandUiState.Recallable -> RecallTouchArea(geometry, shape, onAction)
                is IslandUiState.NotificationPeek -> PeekTouchArea(state, geometry, swipe, onAction)
                is IslandUiState.EventPulse -> {
                    val pulse = state.pulse
                    if (pulse is SystemPulse.BluetoothConnected && !state.isExpanded) {
                        DeviceTouchArea(state, pulse.deviceName, geometry, shape, onAction)
                    }
                }
                IslandUiState.Hidden, IslandUiState.Idle, IslandUiState.Succeeded -> Unit
            }
        }
    }
}

/** Identifies content. While it stays the same, new data does not fade in again. */
private sealed interface LayerId {
    /** Shared by the pill and the player, between which they move. */
    data object ArtAndBars : LayerId
    data object Player : LayerId
    data class Live(
        val kind: Class<out LiveActivity>,
        val isExpanded: Boolean,
        val opensItself: Boolean = false,
        /** Tells apart activities of one kind. */
        val variant: String? = null,
    ) : LayerId
    data object Tick : LayerId

    /** Shared by the message that the light went on and the activity that stays after it. */
    data object Torch : LayerId
    data class Banner(val notificationKey: String) : LayerId
    data class Pulse(
        val kind: Class<out SystemPulse>,
        /** Tells apart pulses of one kind that must not simply replace each other. */
        val variant: String?,
        val isExpanded: Boolean,
    ) : LayerId
}

private fun IslandUiState.layerIds(style: MotionStyle): List<LayerId> = when (this) {
    IslandUiState.Hidden, IslandUiState.Idle, IslandUiState.Recallable -> emptyList()
    is IslandUiState.CompactMedia -> listOf(LayerId.ArtAndBars)
    is IslandUiState.ExpandedMedia -> listOf(LayerId.Player, LayerId.ArtAndBars)
    is IslandUiState.CompactLive -> listOf(if (light != null) LayerId.Torch else activity.layerId(isExpanded = false))
    is IslandUiState.ExpandedLive -> listOf(activity.layerId(isExpanded = true))
    is IslandUiState.NotificationPeek -> listOf(LayerId.Banner(notification.key))
    IslandUiState.Succeeded -> listOf(LayerId.Tick)
    is IslandUiState.EventPulse -> if (light != null) listOf(LayerId.Torch) else {
        // One content whose parts turn into each other, or one that replaces the other.
        val morphs = style == MotionStyle.ELASTIC
        val variant = when (val pulse = pulse) {
            is SystemPulse.BluetoothConnected -> pulse.deviceName
            is SystemPulse.BluetoothDisconnected -> pulse.deviceName
            is SystemPulse.HotspotChanged -> pulse.isOn.toString().takeUnless { morphs }
            is SystemPulse.RingerChanged -> pulse.mode.name.takeUnless { morphs }
            else -> null
        }
        listOf(LayerId.Pulse(if (morphs) pulse.layerKind else pulse.javaClass, variant, isExpanded))
    }
}

/** Whether the light is on, where the pill is about it. */
private val IslandUiState.light: Boolean?
    get() = when (this) {
        is IslandUiState.EventPulse -> (pulse as? SystemPulse.FlashlightChanged)?.isOn
        is IslandUiState.CompactLive -> true.takeIf { (activity as? OngoingSnapshot)?.kind == OngoingKind.TORCH }
        else -> null
    }

/** Everything about the ringer is one content, whose parts turn into each other. */
private val SystemPulse.layerKind: Class<out SystemPulse>
    get() = if (this is SystemPulse.RingerVolume) SystemPulse.RingerChanged::class.java else javaClass

private fun LiveActivity.layerId(isExpanded: Boolean) = LayerId.Live(
    kind = javaClass,
    isExpanded = isExpanded,
    opensItself = if (this is CallSnapshot) isIncoming else isExpanded && opensItself,
    variant = id.takeIf { this is OngoingSnapshot || this is MessageSnapshot },
)

/** The current content, and older content until it has faded out, each with its last state. */
@Stable
private class LayerStack {
    private var layers by mutableStateOf(emptyMap<LayerId, IslandUiState>())

    fun show(state: IslandUiState, style: MotionStyle): Map<LayerId, IslandUiState> {
        layers = layers + state.layerIds(style).associateWith { state }
        return layers
    }

    fun remove(id: LayerId) {
        layers = layers - id
    }
}

/** An island that is short of its new width by less than this has room for the new content. */
private const val REPLACE_GAP_DP = 16

private val IslandUiState.isSmall
    get() = this is IslandUiState.CompactMedia || this is IslandUiState.CompactLive ||
        (this is IslandUiState.EventPulse && !isExpanded)

@Composable
private fun Layers(
    state: IslandUiState,
    geometry: IslandGeometry,
    shape: IslandShape,
    reveals: RevealTracker,
    canShow: Boolean,
    isCovered: Boolean,
    onAction: (IslandAction) -> Unit,
) {
    val stack = remember { LayerStack() }
    val history = remember { arrayOf<IslandUiState>(IslandUiState.Idle, IslandUiState.Idle) }
    if (history[1] != state) {
        history[0] = history[1]
        history[1] = state
    }
    val previous = history[0]
    val style = LocalMotionStyle.current
    val current = state.layerIds(style)
    for ((id, shown) in stack.show(state, style)) {
        key(id) {
            val isCurrent = id in current
            val bounds = geometry.frameFor(shown).bounds
            val entry = remember {
                val isAlike = (previous.isSmall && shown.isSmall) ||
                    (previous.loweredId != null && shown.loweredId != null)
                val isInPlace = isAlike &&
                    abs(shape.endGapTo(bounds)) < REPLACE_GAP_DP * geometry.density
                when {
                    isCovered -> Entry.COVERED
                    previous.loweredId != null && shown.loweredId == null -> Entry.FOLDING
                    !isInPlace -> Entry.GROWING
                    style == MotionStyle.ELASTIC && previous.pillId != null && shown.pillId != null ->
                        Entry.SWITCHING
                    else -> Entry.REPLACING
                }
            }
            val reveal = remember(isCurrent && canShow, reveals, bounds) {
                Reveal(
                    isShown = isCurrent && canShow,
                    tracker = reveals,
                    entry = entry,
                    startGap = { shape.startGapTo(bounds) },
                    endGap = { shape.endGapTo(bounds) - shape.endPull },
                )
            }
            CompositionLocalProvider(LocalReveal provides reveal) {
                if (id == LayerId.ArtAndBars) {
                    ArtAndBars(shown, geometry, shape)
                } else {
                    ContentLayer(shown, isCurrent, geometry, shape, onAction)
                }
            }
            if (!isCurrent) {
                LaunchedEffect(Unit) {
                    reveals.awaitRest()
                    stack.remove(id)
                }
            }
        }
    }
}

/** Content of one state, laid out at its final size and place. */
@Composable
private fun ContentLayer(
    state: IslandUiState,
    isCurrent: Boolean,
    geometry: IslandGeometry,
    shape: IslandShape,
    onAction: (IslandAction) -> Unit,
) {
    val act by rememberUpdatedState(onAction)
    var modifier = Modifier.placeAt(geometry.contentFor(state), geometry)
    if (isCurrent && state.isOpened) {
        modifier = modifier.pointerInput(Unit) {
            detectUpwardSwipe(shape) { act(IslandAction.Collapse) }
        }
    }
    // A banner is read out by the touch area on top of it.
    if (!isCurrent || state is IslandUiState.NotificationPeek) {
        modifier = modifier.clearAndSetSemantics {}
    }
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides if (state.isCard) density else Density(density.density, 1f),
    ) {
        Box(modifier) {
            // One place for both, or the content would fade in again when the message turns into the activity.
            val light = state.light
            if (light != null) TorchRow(light) else when (state) {
                is IslandUiState.ExpandedMedia ->
                    ExpandedMediaContent(state.media, isCurrent, onAction)
                is IslandUiState.CompactLive -> CompactLiveContent(state.activity)
                is IslandUiState.ExpandedLive ->
                    ExpandedLiveContent(state.activity, state.reply, isCurrent, onAction)
                is IslandUiState.NotificationPeek -> BannerContent(state.notification)
                IslandUiState.Succeeded -> SucceededContent()
                is IslandUiState.EventPulse ->
                    if (state.isExpanded) {
                        ExpandedEventContent(state.pulse)
                    } else {
                        EventContent(state.pulse)
                    }
                else -> Unit
            }
        }
    }
}

@Composable
private fun LoweredCardLayer(
    sheet: Sheet,
    state: IslandUiState,
    geometry: IslandGeometry,
    reveals: RevealTracker,
    onAction: (IslandAction) -> Unit,
) {
    val shape = sheet.shape
    LaunchedEffect(shape.isPulled, shape.releases) { shape.letGo() }
    Spacer(
        Modifier
            .fillMaxSize()
            .graphicsLayer {}
            .preferredFrameRate(TARGET_FRAME_RATE)
            .drawBehind { with(shape) { drawShape(geometry.axisFraction) } },
    )
    Box(
        Modifier
            .fillMaxSize()
            .drawWithContent { with(shape) { drawClipped(geometry.axisFraction) } }
            .graphicsLayer { with(shape) { applyPull(geometry.axisFraction) } },
    ) {
        val isOpen = state.loweredId == sheet.id ||
            // Its sheet stays when the card changes, and is about to be told so.
            (state.loweredId != null && LocalMotionStyle.current == MotionStyle.ORIGINAL)
        val shown = when {
            isOpen -> state
            sheet.foldsInto(state) -> state
            else -> IslandUiState.Idle
        }
        Layers(shown, geometry, shape, reveals, canShow = true, isCovered = false, onAction)
    }
}

/** Content of the small circle, which it follows out of the pill and back. */
@Composable
private fun SecondLayer(
    state: IslandUiState,
    geometry: IslandGeometry,
    shape: IslandShape,
    reveals: RevealTracker,
    isClosing: Boolean,
) {
    // The current one, and older ones until they have faded out.
    var shown by remember { mutableStateOf(emptyMap<String, IslandUiState>()) }
    val current = state.second?.id?.takeIf { it == shape.circleId }
    val buds = isClosing || LocalMotionStyle.current == MotionStyle.ELASTIC
    val entry = if (buds) Entry.BUDDING else Entry.GROWING
    val all = if (current == null) shown else shown + (current to state)
    SideEffect { shown = all }
    for ((id, host) in all) {
        key(id) {
            // Only states with a circle get here.
            val activity = checkNotNull(host.second)
            val bounds = checkNotNull(geometry.secondFor(host))
            val reveal = remember(id == current, reveals) { Reveal(id == current, reveals, entry) }
            CompositionLocalProvider(LocalReveal provides reveal) {
                Box(
                    Modifier
                        .placeAt(bounds, geometry)
                        .graphicsLayer {
                            translationX = shape.centerX + shape.secondCenterX - (bounds.centerX - geometry.anchor.centerX)
                            alpha = shape.secondAlpha
                        }
                        .clearAndSetSemantics {},
                    contentAlignment = Alignment.Center,
                ) { SecondContent(activity) }
            }
            if (id != current) {
                LaunchedEffect(Unit) {
                    reveals.awaitRest()
                    shown = shown - id
                }
            }
        }
    }
}

@Composable
private fun ArtAndBars(state: IslandUiState, geometry: IslandGeometry, shape: IslandShape) {
    val media = when (state) {
        is IslandUiState.CompactMedia -> state.media
        is IslandUiState.ExpandedMedia -> state.media
        else -> return
    }
    val motion = remember { MediaMotion(state, geometry) }
    // Until they first move by themselves, art and bars come in with the ends of the pill.
    val wasOpened = remember { state.isOpened }
    var rides by remember { mutableStateOf(true) }
    if (state.isOpened != wasOpened) rides = false
    val reveal = LocalReveal.current
    val rideStart = { if (rides) reveal.startGap() else 0f }
    val rideEnd = { if (rides) reveal.endGap() else -shape.endPull }
    LaunchedEffect(state.isOpened, geometry) { motion.moveTo(state, geometry) }

    // Laid out as in the player and only scaled from there, so that nothing is measured on the way.
    val player = IslandUiState.ExpandedMedia(media)
    geometry.artworkFor(player)?.let { MovingArt(media, it.bounds, geometry, shape, motion, rideStart) }
    geometry.waveformFor(player)?.let { MovingBars(media, state.isOpened, it, geometry, shape, motion, rideEnd) }
}

@Composable
private fun MovingArt(
    media: MediaSnapshot,
    full: PxRect,
    geometry: IslandGeometry,
    shape: IslandShape,
    motion: MediaMotion,
    ride: () -> Float,
) {
    val clip = remember { RoundClip() }
    ArtworkImage(
        media.art,
        Modifier
            .placeAt(full, geometry)
            .graphicsLayer {
                // Under the finger the art grows half as much as the pill and stays centred in it.
                val swell = shape.swellPx
                val scale = (motion.artSize + swell / 2f) / full.width
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = scale
                scaleY = scale
                translationX = motion.artLeft - full.left - swell * 0.75f + ride()
                translationY = motion.artTop - full.top + swell / 4f
            }
            .revealed()
            .drawWithContent {
                val radius = motion.artRadius * size.width / motion.artSize
                with(clip) { drawInside(0f, 0f, size.width, size.height, radius) }
            },
    )
}

@Composable
private fun MovingBars(
    media: MediaSnapshot,
    isLarge: Boolean,
    full: PxRect,
    geometry: IslandGeometry,
    shape: IslandShape,
    motion: MediaMotion,
    ride: () -> Float,
) {
    Waveform(
        media.isPlaying,
        isLarge,
        IslandTheme.look.soundBars(media.accentArgb?.let { Color(it) }).toArgb(),
        Modifier
            .placeAt(full, geometry)
            .graphicsLayer {
                val swell = shape.swellPx
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = motion.barsWidth / full.width
                scaleY = motion.barsHeight / full.height
                translationX = motion.barsLeft - full.left + swell * 0.75f - ride()
                translationY = motion.barsTop - full.top + swell / 2f
            }
            .revealed(order = 1),
    )
}

/** The pill and its circle, also above an open card. */
@Composable
private fun PillTouchAreas(
    state: IslandUiState,
    geometry: IslandGeometry,
    shape: IslandShape,
    onAction: (IslandAction) -> Unit,
) {
    val isAboveCard = state.others.isNotEmpty()
    val pill = state.atCamera
    val first = when (pill) {
        is IslandUiState.CompactMedia -> pill.media
        is IslandUiState.CompactLive -> pill.activity
        else -> return
    }
    ActivityPressArea(
        activity = first,
        area = geometry.pillWindow(pill).toRect(),
        geometry = geometry,
        isAboveCard = isAboveCard,
        shape = shape,
        onPressedChange = { shape.isPressed = it },
        onPull = { shape.pullEnd(it, gives = first !is CallSnapshot) },
        onExpand = { onAction(if (isAboveCard) IslandAction.SwitchTo(first.id) else IslandAction.Expand) },
        onSwipeLeft = {
            when (first) {
                is CallSnapshot -> Unit
                is MediaSnapshot -> onAction(IslandAction.DismissMedia)
                is NotifiedActivity -> onAction(IslandAction.DismissLive(first.key))
            }
        },
        onAction = onAction,
    )
    val second = pill.second ?: return
    ActivityPressArea(
        activity = second,
        area = geometry.secondTouchArea(pill) ?: return,
        geometry = geometry,
        isAboveCard = isAboveCard,
        shape = shape,
        onPressedChange = {},
        onPull = {
            shape.pullCircle(-it.coerceAtMost(0f))
            shape.pullEnd(it.coerceAtLeast(0f), gives = false)
        },
        onExpand = { onAction(if (isAboveCard) IslandAction.SwitchTo(second.id) else IslandAction.ExpandSecond) },
        onSwipeLeft = { onAction(IslandAction.Cycle) },
        onAction = onAction,
    )
}

/** Nothing to see here. Pulling the shade down from the middle of the status bar has to keep working. */
@Composable
private fun RecallTouchArea(geometry: IslandGeometry, shape: IslandShape, onAction: (IslandAction) -> Unit) {
    val act by rememberUpdatedState(onAction)
    Box(
        Modifier.placeAt(geometry.recallArea, geometry).pointerInput(Unit) {
            detectPress(
                shape = shape,
                onPull = { shape.pullEnd(it.coerceAtLeast(0f), gives = false) },
                onPressedChange = {},
                onTap = {},
                onHold = {},
                onSwipe = {
                    when (it) {
                        Swipe.RIGHT -> act(IslandAction.Restore)
                        Swipe.DOWN -> act(IslandAction.OpenShade)
                        Swipe.LEFT -> Unit
                    }
                },
            )
        },
    )
}

/** Tap opens the app, hold opens the card. While another card is open, both change to this one. */
@Composable
private fun ActivityPressArea(
    activity: LiveActivity,
    area: PxRect,
    geometry: IslandGeometry,
    isAboveCard: Boolean,
    shape: IslandShape,
    onPressedChange: (Boolean) -> Unit,
    onPull: (Float) -> Unit,
    onExpand: () -> Unit,
    onSwipeLeft: () -> Unit,
    onAction: (IslandAction) -> Unit,
) {
    val description = when (activity) {
        is CallSnapshot -> stringResource(R.string.ui_call_with, activity.name)
        is MediaSnapshot -> stringResource(R.string.ui_now_playing, activity.title)
        is TimerSnapshot -> stringResource(R.string.ui_timer)
        is OngoingSnapshot -> activity.title.ifEmpty { stringResource(activity.kind.label) }
        is MessageSnapshot -> activity.latest.title
    }
    val open = {
        if (isAboveCard || (activity is OngoingSnapshot && !activity.opensApp)) {
            onExpand()
        } else {
            onAction(
                when (activity) {
                    is MediaSnapshot -> IslandAction.OpenMediaApp
                    is NotifiedActivity -> IslandAction.OpenLive(activity.key)
                },
            )
        }
    }
    val onSwipe = { swipe: Swipe ->
        when (swipe) {
            Swipe.LEFT -> onSwipeLeft()
            Swipe.RIGHT -> onAction(IslandAction.Restore)
            Swipe.DOWN -> Unit
        }
    }
    val openLabel = stringResource(R.string.ui_open)
    val expandLabel = stringResource(R.string.ui_expand)
    PressArea(
        area, geometry, shape, onPressedChange, onTap = open, onHold = onExpand, onPull = onPull, onSwipe = onSwipe,
    ) {
        contentDescription = description
        onClick(openLabel) {
            open()
            true
        }
        onLongClick(expandLabel) {
            onExpand()
            true
        }
        dismiss {
            onSwipeLeft()
            true
        }
    }
}

@Composable
private fun DeviceTouchArea(
    state: IslandUiState.EventPulse,
    deviceName: String,
    geometry: IslandGeometry,
    shape: IslandShape,
    onAction: (IslandAction) -> Unit,
) {
    val description = stringResource(R.string.ui_device_connected, deviceName)
    val expandLabel = stringResource(R.string.ui_expand)
    PressArea(
        area = geometry.pillWindow(state).toRect(),
        geometry = geometry,
        shape = shape,
        onPressedChange = { shape.isPressed = it },
        onPull = { shape.pullEnd(it, gives = false) },
        onTap = { onAction(IslandAction.Expand) },
        onHold = { onAction(IslandAction.Expand) },
        onSwipe = {},
    ) {
        contentDescription = description
        onClick(expandLabel) {
            onAction(IslandAction.Expand)
            true
        }
    }
}

/** Its area includes the invisible strip below the pill. */
@Composable
private fun PressArea(
    area: PxRect,
    geometry: IslandGeometry,
    shape: IslandShape,
    onPressedChange: (Boolean) -> Unit,
    onTap: () -> Unit,
    onHold: () -> Unit,
    onPull: (Float) -> Unit,
    onSwipe: (Swipe) -> Unit,
    properties: SemanticsPropertyReceiver.() -> Unit,
) {
    val tap by rememberUpdatedState(onTap)
    val hold by rememberUpdatedState(onHold)
    val pull by rememberUpdatedState(onPull)
    val swipe by rememberUpdatedState(onSwipe)
    val haptics by rememberUpdatedState(LocalHapticFeedback.current)
    val pressedChange by rememberUpdatedState(onPressedChange)
    Box(
        Modifier
            .placeAt(area, geometry)
            .pointerInput(Unit) {
                detectPress(
                    shape = shape,
                    onPull = { pull(it) },
                    onPressedChange = { pressedChange(it) },
                    onTap = { tap() },
                    onHold = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        hold()
                    },
                    onSwipe = { swipe(it) },
                )
            }
            .semantics(properties = properties),
    )
}

private fun WindowBounds.toRect() =
    PxRect(x.toFloat(), 0f, (x + width).toFloat(), height.toFloat())

@Composable
private fun PeekTouchArea(
    state: IslandUiState.NotificationPeek,
    geometry: IslandGeometry,
    swipe: SwipeOffset,
    onAction: (IslandAction) -> Unit,
) {
    val act by rememberUpdatedState(onAction)
    val scope = rememberCoroutineScope()
    val notification = state.notification
    Box(
        Modifier
            .placeAt(geometry.frameFor(state).bounds, geometry)
            .swipeAway(
                swipe = swipe,
                key = notification.key,
                onRelease = { scope.launch { swipe.springBack() } },
                onDismiss = { act(IslandAction.DismissPeek) },
            )
            .combinedClickable(
                interactionSource = null,
                indication = null,
                onClickLabel = stringResource(R.string.ui_open),
                onLongClickLabel = stringResource(R.string.ui_expand),
                onLongClick = { act(IslandAction.Expand) },
            ) { act(IslandAction.OpenPeek) }
            .semantics {
                contentDescription = listOf(notification.title, notification.body)
                    .filter { it.isNotEmpty() }
                    .joinToString()
                dismiss {
                    act(IslandAction.DismissPeek)
                    true
                }
            },
    )
}
