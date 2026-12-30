package dev.islando.app.service

import android.annotation.SuppressLint
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.WindowManager.LayoutParams

/**
 * Reports whether the status bar is showing, which is how fullscreen apps are recognised.
 *
 * An invisible pixel in its own window, because the island cannot tell by itself: windows above the
 * status bar (accessibility host) get no insets for it, and a hidden island has no window at all.
 */
internal class StatusBarProbe(
    private val host: ApplicationOverlayHost,
    private val onVisible: (Boolean) -> Unit,
) {
    private val windowManager = host.context.getSystemService(WindowManager::class.java)
    private val view = View(host.context).apply {
        setOnApplyWindowInsetsListener { _, insets ->
            onVisible(insets.isVisible(WindowInsets.Type.statusBars()))
            insets
        }
    }

    /** Without the overlay permission there is no probe, and the island stays in fullscreen apps. */
    @SuppressLint("RtlHardcoded")
    fun attach() {
        val params = LayoutParams(
            1,
            1,
            host.windowType,
            LayoutParams.FLAG_NOT_FOCUSABLE or
                LayoutParams.FLAG_NOT_TOUCHABLE or
                LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSPARENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            fitInsetsTypes = 0
            alpha = 0f
            title = "IslandProbe"
        }
        if (!windowManager.tryAddView(view, params)) onVisible(true)
    }

    fun remove() {
        if (view.parent != null) windowManager.removeViewImmediate(view)
    }
}

/** False if the system refuses the window, for example because the permission was revoked. */
internal fun WindowManager.tryAddView(view: View, params: LayoutParams): Boolean = try {
    addView(view, params)
    true
} catch (_: WindowManager.BadTokenException) {
    false
} catch (_: SecurityException) {
    false
}
