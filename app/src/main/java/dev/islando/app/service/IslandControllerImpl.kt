package dev.islando.app.service

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.RectF
import android.os.SystemClock
import android.view.WindowInsets
import android.view.WindowManager
import dev.islando.app.IslandApp
import dev.islando.app.core.CutoutCalibration
import dev.islando.app.core.IslandAction
import dev.islando.app.core.IslandController
import dev.islando.app.core.IslandEnvironment
import dev.islando.app.core.IslandEvent
import dev.islando.app.core.IslandGeometry
import dev.islando.app.core.IslandModel
import dev.islando.app.core.IslandUiState
import dev.islando.app.core.LiveButton
import dev.islando.app.core.LiveCommand
import dev.islando.app.core.MotionStyle
import dev.islando.app.core.OverlayHostKind
import dev.islando.app.core.PermissionRepository
import dev.islando.app.core.Practice
import dev.islando.app.core.PracticeStep
import dev.islando.app.core.PxRect
import dev.islando.app.core.SettingsRepository
import dev.islando.app.core.holds
import dev.islando.app.core.needsUser
import dev.islando.app.core.holeOf
import dev.islando.app.core.nextDeadlineMs
import dev.islando.app.core.on
import dev.islando.app.core.reduce
import dev.islando.app.core.uiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

internal val Context.islandGraph: IslandApp.Graph
    get() = (applicationContext as IslandApp).graph

internal interface NotificationOpener {
    fun open(key: String)
    fun command(key: String, command: LiveCommand)
    fun press(key: String, button: LiveButton)
    fun answer(questionId: Long, isYes: Boolean)

    /** Whether the app took it. */
    fun reply(key: String, text: String): Boolean
}

/** Lives as long as the process. The services feed it while they are connected. Main thread only. */
class IslandControllerImpl(
    private val context: Context,
    settings: SettingsRepository,
    permissions: PermissionRepository,
    private val scope: CoroutineScope,
) : IslandController {

    private data class DisplayInfo(
        val widthPx: Int,
        val statusBarHeightPx: Int,
        val density: Float,
        val cutout: PxRect?,
    )

    private var model = IslandModel()
    private var timeout: Job? = null

    private val _uiState = MutableStateFlow(model.uiState())
    override val uiState: StateFlow<IslandUiState> = _uiState.asStateFlow()

    private val _practice = MutableStateFlow<Practice?>(null)
    override val practice: StateFlow<Practice?> = _practice.asStateFlow()

    private var sample: IslandUiState? = null

    private val _activeHost = MutableStateFlow<OverlayHostKind?>(null)
    override val activeHost: StateFlow<OverlayHostKind?> = _activeHost.asStateFlow()

    internal val applicationHost = ApplicationOverlayHost(context)
    private val display = MutableStateFlow<DisplayInfo?>(null)

    override val geometry: StateFlow<IslandGeometry?> = combine(
        display,
        settings.settings.map { it.calibration }.distinctUntilChanged(),
        activeHost,
        permissions.status.map { it.host }.distinctUntilChanged(),
    ) { display, calibration, active, expected ->
        display?.toGeometry(calibration, active ?: expected ?: OverlayHostKind.APPLICATION_OVERLAY)
    }.stateIn(scope, SharingStarted.Eagerly, null)

    override val motionStyle: StateFlow<MotionStyle> = settings.settings.map { it.motionStyle }
        .stateIn(scope, SharingStarted.Eagerly, MotionStyle.ORIGINAL)

    /** Set by the notification listener while it is connected. */
    internal var notificationOpener: NotificationOpener? = null
    internal var mediaSessions: MediaSessionObserver? = null

    init {
        measureDisplay()
    }

    override fun onAction(action: IslandAction) {
        // Examples must never reach an app.
        if (practice.value == null && uiState.value == sample) return
        if (practice.value == null) perform(action)
        dispatch(IslandEvent.UserAction(action))
    }

    internal fun dispatch(event: IslandEvent) {
        val now = SystemClock.elapsedRealtime()
        val practising = _practice.value
        // What the user does to an example is not about the real activities.
        if (practising == null || event !is IslandEvent.UserAction) model = reduce(model, event, now)
        _practice.value = practising?.on(event, now)?.takeUnless { model.uiState().needsUser }
        publish()
        scheduleTimeout(now)
    }

    override fun practise(from: PracticeStep?) {
        val now = SystemClock.elapsedRealtime()
        _practice.value = from?.takeUnless { model.uiState().needsUser }
            ?.let { Practice.start(practiceSamples(context), it, model.environment, now) }
        publish()
        scheduleTimeout(now)
    }

    override fun showSample(isShown: Boolean) {
        val now = SystemClock.elapsedRealtime()
        sample = if (isShown) {
            Practice.start(practiceSamples(context), PracticeStep.NEXT, IslandEnvironment(), now).uiState()
        } else {
            null
        }
        publish()
    }

    internal fun holds(key: String) = practice.value == null && model.holds(key)

    internal fun updateEnvironment(change: IslandEnvironment.() -> IslandEnvironment) {
        val environment = model.environment.change()
        if (environment != model.environment) dispatch(IslandEvent.EnvironmentChanged(environment))
    }

    internal fun onRunning(host: OverlayHostKind) {
        _activeHost.value = host
    }

    internal fun onStopped() {
        timeout?.cancel()
        _activeHost.value = null
        model = IslandModel(foregroundApp = model.foregroundApp)
        publish()
    }

    /** Keeps the previous result in landscape, where the cutout is not at the top. */
    internal fun measureDisplay() {
        val metrics = applicationHost.context.getSystemService(WindowManager::class.java)
            .maximumWindowMetrics
        if (metrics.bounds.width() > metrics.bounds.height()) return
        val insets = metrics.windowInsets
        val cutout = insets.displayCutout?.boundingRectTop?.takeUnless { it.isEmpty }
        display.value = DisplayInfo(
            widthPx = metrics.bounds.width(),
            statusBarHeightPx =
                insets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top,
            // The window context may still hold the old configuration during onConfigurationChanged.
            density = context.resources.displayMetrics.density,
            cutout = cutout?.let {
                val outline = RectF().also { bounds -> insets.displayCutout?.cutoutPath?.computeBounds(bounds, true) }
                holeOf(RectF(it).toPx(), outline.toPx())
            },
        )
    }

    private fun RectF.toPx() = PxRect(left, top, right, bottom)

    private fun publish() {
        val real = model.uiState()
        val isFree = real == IslandUiState.Idle || real == IslandUiState.Recallable
        _uiState.value = practice.value?.uiState() ?: sample.takeIf { isFree } ?: real
    }

    private fun scheduleTimeout(now: Long) {
        timeout?.cancel()
        // Nothing can expire visibly while hidden; the next event applies overdue timers anyway.
        val deadlines = listOfNotNull(model.nextDeadlineMs(), practice.value?.nextDeadlineMs())
        val deadline = deadlines.minOrNull().takeIf { model.environment.allowsIsland }
        timeout = deadline?.let {
            scope.launch {
                delay(it - now)
                dispatch(IslandEvent.Timeout)
            }
        }
    }

    private fun perform(action: IslandAction) {
        val media = model.media
        val controls = media?.let { mediaSessions?.controls(it.sessionId) }
        when (action) {
            IslandAction.TogglePlayPause ->
                if (media?.isPlaying == true) controls?.pause() else controls?.play()
            IslandAction.SkipPrevious -> controls?.skipToPrevious()
            IslandAction.SkipNext -> controls?.skipToNext()
            is IslandAction.SeekTo -> controls?.seekTo(action.positionMs)
            IslandAction.OpenMediaApp -> media?.let { mediaSessions?.openApp(it.sessionId) }
            is IslandAction.OpenLive -> notificationOpener?.open(action.key)
            is IslandAction.Command -> notificationOpener?.command(action.key, action.command)
            is IslandAction.AnswerQuestion -> notificationOpener?.answer(action.questionId, action.isYes)
            is IslandAction.PressButton -> notificationOpener?.press(action.key, action.button)
            is IslandAction.SendReply -> {
                val isTaken = notificationOpener?.reply(action.key, action.text) == true
                dispatch(IslandEvent.ReplyHandled(action.key, isTaken))
            }
            IslandAction.OpenShade -> IslandAccessibilityHost.connected.value
                ?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
            IslandAction.OpenPeek ->
                (uiState.value as? IslandUiState.NotificationPeek)
                    ?.let { notificationOpener?.open(it.notification.key) }
            else -> Unit
        }
    }

    private fun DisplayInfo.toGeometry(calibration: CutoutCalibration, host: OverlayHostKind) =
        IslandGeometry(
            screenWidthPx = widthPx,
            statusBarHeightPx = statusBarHeightPx,
            density = density,
            cutout = cutout,
            calibration = calibration,
            host = host,
        )
}
