package dev.islando.app.service

import android.annotation.SuppressLint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Region
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.widget.FrameLayout
import android.window.OnBackInvokedDispatcher
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import dev.islando.app.core.IslandAction
import dev.islando.app.core.IslandGeometry
import dev.islando.app.core.IslandUiState
import dev.islando.app.core.MotionStyle
import dev.islando.app.core.OverlayHostKind
import dev.islando.app.core.Practice
import dev.islando.app.core.PxRect
import dev.islando.app.core.WindowBounds
import dev.islando.app.core.closesOnOutsideTouch
import dev.islando.app.core.isReplying
import dev.islando.app.core.isTouchable
import dev.islando.app.ui.island.GestureHint
import dev.islando.app.ui.island.IslandOverlay
import dev.islando.app.ui.theme.IslandTheme
import kotlinx.coroutines.flow.StateFlow

/**
 * The island window on one host. It is resized twice per transition, before and after, and never
 * during one.
 *
 * The system moves a window and shows its new picture in different frames, so a change of x makes the
 * island jump sideways for a moment on a busy device (seen on the emulator). An accessibility window
 * therefore keeps x and width and only limits its touchable region. An application overlay cannot do
 * that: apps drop touches that pass through its bounds, whatever its region.
 */
internal class OverlayWindow(
    private val host: OverlayWindowHost,
    initialGeometry: IslandGeometry,
    private val motionStyle: StateFlow<MotionStyle>,
    private val practice: StateFlow<Practice?>,
    private val onAction: (IslandAction) -> Unit,
) {
    private data class Spec(
        val bounds: WindowBounds,
        val touchAreas: List<PxRect>?,
        val flags: Int,
        val refreshRate: Float,
    )

    private val windowManager = host.context.getSystemService(WindowManager::class.java)
    private val owner = OverlayViewOwner()

    private var state by mutableStateOf<IslandUiState>(IslandUiState.Hidden)
    private var geometry by mutableStateOf(initialGeometry)

    private var bounds = initialGeometry.settledWindow(IslandUiState.Hidden)
    private var isMoving = false
    private var applied: Spec? = null

    @SuppressLint("RtlHardcoded") // Screen coordinates, also in right-to-left locales.
    private val params = LayoutParams().apply {
        type = host.windowType
        format = PixelFormat.TRANSLUCENT
        gravity = Gravity.TOP or Gravity.LEFT
        windowAnimations = 0
        softInputMode = LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        fitInsetsTypes = 0
        setCanPlayMoveAnimation(false)
        title = "Island"
    }

    @SuppressLint("ClickableViewAccessibility") // Only observes touches outside the window.
    private val root = object : FrameLayout(host.context) {
        /** Android 15 and older; newer ones call back below. */
        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (super.dispatchKeyEvent(event)) return true
            val isBack = event.keyCode == KeyEvent.KEYCODE_BACK
            if (isBack && event.action == KeyEvent.ACTION_UP) onAction(IslandAction.StopReply)
            return isBack
        }
    }.apply {
        setViewTreeLifecycleOwner(owner)
        setViewTreeSavedStateRegistryOwner(owner)
        setViewTreeViewModelStoreOwner(owner)
        setOnTouchListener { _, event ->
            // With the keyboard, the window gets every touch that nothing else takes.
            val isBeside = state.isReplying && event.actionMasked == MotionEvent.ACTION_DOWN
            val isOutside = isBeside || event.actionMasked == MotionEvent.ACTION_OUTSIDE
            if (isOutside) onAction(IslandAction.Collapse)
            isOutside
        }
        addOnAttachStateChangeListener(
            object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(view: View) {
                    applyTouchArea()
                    // Only a window with the keyboard is asked.
                    view.findOnBackInvokedDispatcher()?.registerOnBackInvokedCallback(
                        OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                    ) { onAction(IslandAction.StopReply) }
                }

                override fun onViewDetachedFromWindow(view: View) = Unit
            },
        )
        addView(
            ComposeView(host.context).apply {
                setContent {
                    val style by motionStyle.collectAsState()
                    IslandOverlay(state, geometry, style, onAction, ::onSettled)
                    val lesson by practice.collectAsState()
                    // Only this window is as wide as the finger needs.
                    lesson?.takeIf { hasFixedWidth }?.let {
                        val look = IslandTheme.look
                        GestureHint(it, geometry, isOnIsland = true, look.finger, edge = look.fill)
                    }
                }
            },
        )
    }

    /**
     * Compose reports nothing if a state is replaced and restored within one frame. Without this the
     * window would then keep its transition size and refresh rate until the next change.
     */
    private val settleWatchdog = Runnable { settle() }

    /**
     * The system forces untouchable application overlays down to 80 % opacity, which turns the black
     * grey. The idle pill lies in the strip whose touches the status bar takes anyway, and events reach
     * only a few dp below it for two seconds, so there it costs little to stay touchable.
     * Accessibility windows are trusted and exempt.
     */
    private val canBeOpaqueUntouchable = host.kind == OverlayHostKind.ACCESSIBILITY_OVERLAY
    private val hasFixedWidth = host.kind == OverlayHostKind.ACCESSIBILITY_OVERLAY

    /** Set and cleared synchronously, unlike `isAttachedToWindow`. */
    private val isAdded: Boolean get() = root.parent != null

    fun remove() {
        hide()
        owner.destroy()
    }

    /** False if the system refuses the window. */
    fun render(target: IslandUiState, newGeometry: IslandGeometry): Boolean {
        if (target == IslandUiState.Hidden) {
            hide()
            return true
        }
        val isAppearing = !isAdded
        val previous = if (isAppearing) IslandUiState.Hidden else state
        val shapeChanges = !newGeometry.looksSame(target, previous)

        if (isAppearing || newGeometry != geometry) bounds = newGeometry.settledWindow(target)
        isMoving = shapeChanges || (isMoving && !isAppearing)
        bounds = if (isMoving) {
            newGeometry.transitionWindow(bounds, target)
        } else {
            newGeometry.settledWindow(target)
        }
        geometry = newGeometry
        state = target
        applySpec()
        root.removeCallbacks(settleWatchdog)
        if (isMoving) root.postDelayed(settleWatchdog, SETTLE_TIMEOUT_MS)

        if (isAppearing) {
            owner.moveTo(Lifecycle.State.RESUMED)
            return windowManager.tryAddView(root, params)
        }
        return true
    }

    /**
     * Takes the window away at once. Merely hiding the view would wait for a frame, and none comes
     * while the screen is off: above the lock screen the old picture would then greet the user.
     * It also ends the composition, so the next appearance grows out of the camera again.
     */
    private fun hide() {
        root.removeCallbacks(settleWatchdog)
        if (isAdded) windowManager.removeViewImmediate(root)
        owner.moveTo(Lifecycle.State.CREATED)
    }

    private fun onSettled(settled: IslandUiState) {
        if (geometry.looksSame(settled, state)) settle()
    }

    private fun settle() {
        root.removeCallbacks(settleWatchdog)
        if (!isMoving) return
        isMoving = false
        bounds = geometry.settledWindow(state)
        applySpec()
    }

    private fun applySpec() {
        val spec = Spec(
            bounds = if (hasFixedWidth) geometry.fullWidth(bounds) else bounds,
            touchAreas = if (hasFixedWidth && !state.isReplying) geometry.touchAreas(state) else null,
            flags = flagsFor(state),
            refreshRate = if (isMoving) TRANSITION_REFRESH_RATE else 0f,
        )
        if (spec == applied) return
        applied = spec
        params.x = spec.bounds.x
        params.width = spec.bounds.width
        params.height = spec.bounds.height
        params.flags = spec.flags
        params.preferredRefreshRate = spec.refreshRate
        if (isAdded) windowManager.updateViewLayout(root, params)
        applyTouchArea()
    }

    /** Has no effect before the view is attached, which is when it is called again. */
    private fun applyTouchArea() {
        val spec = applied ?: return
        val areas = spec.touchAreas
        if (areas == null) {
            root.rootSurfaceControl?.setTouchableRegion(null)
            return
        }
        val x = spec.bounds.x
        val region = Region()
        areas.forEach {
            region.union(Rect(it.left.toInt() - x, it.top.toInt(), it.right.toInt() - x, it.bottom.toInt()))
        }
        root.rootSurfaceControl?.setTouchableRegion(region)
    }

    private fun flagsFor(state: IslandUiState): Int {
        if (state.isReplying) return BASE_FLAGS and LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        var flags = BASE_FLAGS
        if (!state.isTouchable && canBeOpaqueUntouchable) {
            flags = flags or LayoutParams.FLAG_NOT_TOUCHABLE
        }
        if (state.closesOnOutsideTouch) {
            flags = flags or LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        }
        return flags
    }

    private companion object {
        const val TRANSITION_REFRESH_RATE = 120f

        /** Well above the longest spring. */
        const val SETTLE_TIMEOUT_MS = 1_500L

        const val BASE_FLAGS = LayoutParams.FLAG_NOT_FOCUSABLE or
            LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            LayoutParams.FLAG_HARDWARE_ACCELERATED
    }
}

/** Stands in for the activity that Compose expects around its view. */
private class OverlayViewOwner : SavedStateRegistryOwner, ViewModelStoreOwner {
    private val registry = LifecycleRegistry(this)
    private val savedState = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry
    override val viewModelStore = ViewModelStore()

    init {
        savedState.performRestore(null)
        registry.currentState = Lifecycle.State.CREATED
    }

    fun moveTo(state: Lifecycle.State) {
        registry.currentState = state
    }

    fun destroy() {
        registry.currentState = Lifecycle.State.DESTROYED
        viewModelStore.clear()
    }
}
