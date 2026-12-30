package dev.islando.app.ui.settings

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.islando.app.R
import dev.islando.app.core.IslandController
import dev.islando.app.core.IslandGeometry
import dev.islando.app.core.OverlayHostKind
import dev.islando.app.core.Practice
import dev.islando.app.core.PracticeStep
import dev.islando.app.ui.family.Family
import dev.islando.app.ui.family.FamilyButton
import dev.islando.app.ui.family.FamilyIconButton
import dev.islando.app.ui.family.FamilyMotion
import dev.islando.app.ui.family.FamilyRadius
import dev.islando.app.ui.family.FamilySpace
import dev.islando.app.ui.family.FamilyType
import dev.islando.app.ui.family.softShadow
import dev.islando.app.ui.island.GestureHint
import dev.islando.app.ui.island.IslandOverlay
import dev.islando.app.ui.island.SUCCESS_AT_MS
import dev.islando.app.ui.island.motionScale
import dev.islando.app.ui.theme.IslandTheme
import kotlin.math.floor
import kotlinx.coroutines.delay

/** What a step says before the gesture and after it, and when in daily life it is of use. */
private enum class Lesson(
    val step: PracticeStep,
    val title: Int,
    val text: Int,
    val done: Int,
    val use: Int,
    val picture: GuidePicture,
) {
    HOLD(
        PracticeStep.HOLD, R.string.ui_guide_hold, R.string.ui_guide_where, R.string.ui_guide_hold_done,
        R.string.ui_guide_hold_use, GuidePicture.ROUTE_PLAYER,
    ),
    NEXT(
        PracticeStep.NEXT, R.string.ui_guide_next, R.string.ui_guide_next_text, R.string.ui_guide_next_done,
        R.string.ui_guide_next_use, GuidePicture.RECIPE,
    ),
    REMOVE(
        PracticeStep.REMOVE, R.string.ui_guide_remove, R.string.ui_guide_remove_text, R.string.ui_guide_remove_done,
        R.string.ui_guide_remove_use, GuidePicture.FILM,
    ),
    RESTORE(
        PracticeStep.RESTORE, R.string.ui_guide_restore, R.string.ui_guide_restore_text, R.string.ui_guide_restore_done,
        R.string.ui_guide_restore_use, GuidePicture.HOME,
    ),
    CALL(
        PracticeStep.CALL, R.string.ui_guide_call, R.string.ui_guide_call_text, R.string.ui_guide_call_done,
        R.string.ui_guide_call_use, GuidePicture.CALL,
    ),
}

/** The island with examples on it. The user does each gesture once; nothing has to be allowed for it. */
@Composable
internal fun GuideScreen(controller: IslandController, isOpen: Boolean, isFirstRun: Boolean, onClose: () -> Unit) {
    val current by controller.practice.collectAsStateWithLifecycle()
    // On its way out it keeps its last look, while the island is free again at once.
    val last = remember { arrayOfNulls<Practice>(1) }
    if (isOpen) last[0] = current
    val practice = last[0]
    val host by controller.activeHost.collectAsStateWithLifecycle()
    var step by rememberSaveable { mutableStateOf(if (isFirstRun) PracticeStep.WELCOME else PracticeStep.HOLD) }
    val close by rememberUpdatedState(onClose)
    val isWanted = remember { booleanArrayOf(false) }
    // Another app in front must not find examples on the island.
    LifecycleStartEffect(controller, isOpen) {
        if (!isOpen) return@LifecycleStartEffect onStopOrDispose {}
        controller.practise(step)
        isWanted[0] = true
        if (controller.practice.value == null) close()
        onStopOrDispose {
            isWanted[0] = false
            controller.practise(null)
        }
    }
    LaunchedEffect(controller) {
        controller.practice.collect {
            // A real call took the island.
            if (it != null) step = it.step else if (isWanted[0]) close()
        }
    }
    val geometry by controller.geometry.collectAsStateWithLifecycle()
    val showsTick = practice?.showsTick == true
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(showsTick) {
        if (showsTick) {
            delay((SUCCESS_AT_MS * motionScale()).toLong())
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        }
    }
    if (!isFirstRun) BackHandler(enabled = isOpen, onBack = onClose)

    val isDone = practice?.isDone == true
    val lessonsDone = (step.ordinal - PracticeStep.HOLD.ordinal).coerceAtLeast(0) + if (isDone) 1 else 0
    Column(
        Modifier
            .fillMaxSize()
            .padding(top = stageHeight(StageSize.GUIDE))
            .besideCutouts()
            .navigationBarsPadding(),
    ) {
        Row(
            // The cross itself, not its touch area, stands above the text.
            Modifier.padding(start = 7.dp, top = FamilySpace.tileGap, end = FamilySpace.screen),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val leave = if (isFirstRun) R.string.ui_guide_skip else R.string.ui_guide_close
            FamilyIconButton(R.drawable.ic_line_close, stringResource(leave), 22.dp, onClose)
            Progress(lessonsDone, Lesson.entries.size, Modifier.weight(1f).padding(start = 5.dp))
        }
        AnimatedContent(
            step,
            Modifier.weight(1f),
            transitionSpec = {
                fadeIn(FamilyMotion.spec(FamilyMotion.FADE_IN, FamilyMotion.FADE_OUT)) togetherWith
                    fadeOut(FamilyMotion.spec(FamilyMotion.FADE_OUT)) using null
            },
            label = "lesson",
        ) { shown ->
            // On its way out a lesson keeps its last words.
            LessonPage(
                shown,
                isFirstRun,
                isDone = isDone || shown != step,
                hasTapped = practice?.hasTapped == true,
                hasFullTouch = host != OverlayHostKind.APPLICATION_OVERLAY,
                warning = geometry?.cameraFit?.warning,
            )
        }
        if (step == PracticeStep.WELCOME) {
            MainAction(R.string.ui_guide_try) { controller.practise(PracticeStep.HOLD) }
        } else if (step == PracticeStep.END) {
            MainAction(if (isFirstRun) R.string.ui_guide_set_up else R.string.ui_guide_done, onClose)
        }
    }
}

@Composable
private fun MainAction(label: Int, onClick: () -> Unit) = FamilyButton(
    stringResource(label),
    Modifier.fillMaxWidth().padding(start = FamilySpace.screen, end = FamilySpace.screen, bottom = FamilySpace.screen),
    onClick,
)

/** One bar per lesson; it fills when the gesture worked. */
@Composable
private fun Progress(done: Int, all: Int, modifier: Modifier) {
    val c = Family.colors
    val description = stringResource(R.string.ui_guide_count, done, all)
    Row(
        modifier.semantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        repeat(all) { i ->
            val filled by animateFloatAsState(
                if (i < done) 1f else 0f, FamilyMotion.spec(FamilyMotion.EXPAND), label = "progress",
            )
            Canvas(Modifier.weight(1f).height(6.dp)) {
                val round = CornerRadius(size.height / 2)
                drawRoundRect(c.textMuted, cornerRadius = round, alpha = 0.25f)
                if (filled > 0f) {
                    // Never narrower than its round ends.
                    val width = size.height + (size.width - size.height) * filled
                    drawRoundRect(c.success, size = Size(width, size.height), cornerRadius = round)
                }
            }
        }
    }
}

/** Fills the screen; with large text it scrolls. */
@Composable
private fun LessonPage(
    step: PracticeStep,
    isFirstRun: Boolean,
    isDone: Boolean,
    hasTapped: Boolean,
    hasFullTouch: Boolean,
    warning: Int?,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val screen = maxHeight
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Column(
                Modifier
                    .heightIn(min = screen)
                    .height(IntrinsicSize.Min)
                    .padding(start = FamilySpace.screen, end = FamilySpace.screen, bottom = FamilySpace.screen),
            ) {
                val rest = Modifier.padding(top = FamilySpace.inside).weight(1f)
                val lesson = Lesson.entries.find { it.step == step }
                if (lesson != null) {
                    Title(stringResource(lesson.title))
                    Note(
                        stringResource(
                            when {
                                isDone -> lesson.done
                                lesson == Lesson.HOLD && hasTapped -> R.string.ui_guide_hold_tapped
                                lesson == Lesson.HOLD && hasFullTouch -> R.string.ui_guide_where_full
                                else -> lesson.text
                            },
                        ),
                    )
                    UseCard(stringResource(lesson.use), lesson.picture, rest)
                } else if (step == PracticeStep.WELCOME) {
                    Title(stringResource(R.string.ui_guide_welcome))
                    Note(stringResource(warning ?: R.string.ui_guide_welcome_text))
                    UseCard(null, GuidePicture.ROUTE, rest)
                } else {
                    Title(stringResource(R.string.ui_guide_end))
                    Note(stringResource(if (isFirstRun) R.string.ui_guide_end_first else R.string.ui_guide_end_text))
                    Gestures(rest)
                }
            }
        }
    }
}

@Composable
private fun UseCard(use: String?, picture: GuidePicture, modifier: Modifier) {
    val shape = RoundedCornerShape(FamilyRadius.tile)
    Column(modifier.fillMaxWidth().softShadow(5.dp, shape).background(Family.colors.card, shape).clip(shape)) {
        if (use != null) {
            Column(Modifier.padding(start = FamilySpace.inside, top = FamilySpace.inside, end = FamilySpace.inside)) {
                Text(stringResource(R.string.ui_guide_use), style = FamilyType.small, color = Family.colors.textMuted)
                Text(use, style = FamilyType.heading, color = Family.colors.text)
            }
        }
        Picture(picture, Modifier.padding(top = FamilySpace.inside).fillMaxWidth().heightIn(min = 150.dp).weight(1f))
    }
}

private val gestures = listOf(
    R.string.ui_gesture_hold to R.string.ui_gesture_hold_does,
    R.string.ui_gesture_next to R.string.ui_gesture_next_does,
    R.string.ui_gesture_remove to R.string.ui_gesture_remove_does,
    R.string.ui_gesture_restore to R.string.ui_gesture_restore_does,
    R.string.ui_gesture_tap to R.string.ui_gesture_tap_does,
)

/** All of it once more, to remember. */
@Composable
private fun Gestures(modifier: Modifier) {
    val shape = RoundedCornerShape(FamilyRadius.tile)
    Column(
        modifier
            .fillMaxWidth()
            .softShadow(5.dp, shape)
            .background(Family.colors.card, shape)
            .padding(horizontal = FamilySpace.inside, vertical = FamilySpace.control),
        verticalArrangement = Arrangement.SpaceEvenly,
    ) {
        for ((gesture, effect) in gestures) {
            Row(
                Modifier.padding(vertical = FamilySpace.tileGap).semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.spacedBy(FamilySpace.control),
            ) {
                Text(stringResource(gesture), Modifier.weight(1f), style = FamilyType.label, color = Family.colors.text)
                Text(
                    stringResource(effect),
                    Modifier.weight(1f),
                    style = FamilyType.body,
                    color = Family.colors.textMuted,
                    textAlign = TextAlign.End,
                )
            }
        }
    }
}

@Composable
private fun Title(text: String) = Text(
    text,
    Modifier.semantics {
        heading()
        liveRegion = LiveRegionMode.Polite
    },
    style = FamilyType.title,
    color = Family.colors.text,
)

@Composable
private fun Note(text: String) = Text(
    text,
    Modifier.padding(top = FamilySpace.tileGap).semantics { liveRegion = LiveRegionMode.Polite },
    style = FamilyType.body,
    color = Family.colors.textMuted,
)

/** The gesture to make, below the status bar: a real island without full touch reacts nowhere else. */
@Composable
internal fun GuideHint(controller: IslandController) {
    val practice by controller.practice.collectAsStateWithLifecycle()
    val geometry by controller.geometry.collectAsStateWithLifecycle()
    val host by controller.activeHost.collectAsStateWithLifecycle()
    val place = geometry ?: return
    val shown = practice ?: return
    if (host != OverlayHostKind.APPLICATION_OVERLAY) return
    GestureHint(shown, place, isOnIsland = false, Family.colors.onStage, edge = Color.Transparent)
}

/**
 * The island itself as long as its own window is not there, such as before anything is allowed. It leaves once it has
 * gone back into the camera. The status bar takes every touch on it, even those meant for the island below, so it
 * hides while there is something to try.
 */
@Composable
internal fun StageIsland(controller: IslandController, isWanted: Boolean) {
    var isShown by remember { mutableStateOf(isWanted) }
    if (isWanted) isShown = true
    if (!isShown) return
    val host by controller.activeHost.collectAsStateWithLifecycle()
    val state by controller.uiState.collectAsStateWithLifecycle()
    val geometry by controller.geometry.collectAsStateWithLifecycle()
    val style by controller.motionStyle.collectAsStateWithLifecycle()
    val practice by controller.practice.collectAsStateWithLifecycle()
    val place = remember(geometry) { geometry?.onStage() } ?: return
    if (host != null) return
    if (isWanted && practice != null) WithoutStatusBar()
    val look = IslandTheme.look
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (constraints.maxWidth != place.screenWidthPx) return@BoxWithConstraints
        // It draws around the middle of its width, and the camera is not always in the middle of the screen.
        val shift = floor(place.anchor.centerX).toInt() - constraints.maxWidth / 2
        Box(Modifier.fillMaxSize().offset { IntOffset(shift, 0) }) {
            IslandOverlay(state, place, style, controller::onAction, onSettled = { if (!isWanted) isShown = false })
            practice?.let { GestureHint(it, place, isOnIsland = true, look.finger, edge = look.fill) }
        }
    }
}

@Composable
private fun WithoutStatusBar() {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(WindowInsetsCompat.Type.statusBars())
        onDispose { bars.show(WindowInsetsCompat.Type.statusBars()) }
    }
}
