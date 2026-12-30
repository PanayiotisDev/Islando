package dev.islando.app.service

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import dev.islando.app.core.IslandEvent
import dev.islando.app.core.OverlayHostKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Opt-in window host. Lends its window token and tells the controller which app is open; it cannot
 * read any window content.
 */
class IslandAccessibilityHost : AccessibilityService(), OverlayWindowHost {

    override val kind = OverlayHostKind.ACCESSIBILITY_OVERLAY
    override val windowType = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
    override val context: Context get() = this

    private val controller get() = islandGraph.controller
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onServiceConnected() {
        _connected.value = this
        islandGraph.permissions.refresh()
        scope.launch { IslandServiceLauncher.syncFromSettings(this@IslandAccessibilityHost) }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        disconnect()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        disconnect()
        scope.cancel()
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val app = event.packageName?.toString() ?: return
        if (isActivity(app, event.className?.toString().orEmpty())) {
            controller.dispatch(IslandEvent.ForegroundChanged(app))
        }
    }

    /** Dialogs, keyboards and panels report themselves in the same way as whole apps. */
    private fun isActivity(app: String, className: String): Boolean {
        if (app == SYSTEM_UI || className.startsWith("android.") || className.startsWith("androidx.")) {
            return false
        }
        return try {
            packageManager.getActivityInfo(ComponentName(app, className), 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            !isVisible(app)
        }
    }

    /** Of an app that Android hides from us, nothing can be checked. */
    private fun isVisible(app: String) = try {
        packageManager.getApplicationInfo(app, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    override fun onInterrupt() = Unit

    private fun disconnect() {
        if (_connected.compareAndSet(this, null)) {
            controller.dispatch(IslandEvent.ForegroundChanged(null))
            islandGraph.permissions.refresh()
        }
    }

    companion object {
        private const val SYSTEM_UI = "com.android.systemui"
        private val _connected = MutableStateFlow<IslandAccessibilityHost?>(null)

        /** The bound instance; the framework offers no other way to reach it. */
        val connected: StateFlow<IslandAccessibilityHost?> = _connected.asStateFlow()
    }
}
