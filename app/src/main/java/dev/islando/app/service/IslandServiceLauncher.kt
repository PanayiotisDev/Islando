package dev.islando.app.service

import android.app.BackgroundServiceStartNotAllowedException
import android.app.ForegroundServiceStartNotAllowedException
import android.content.Context
import android.content.Intent
import dev.islando.app.core.PermissionStatus
import kotlinx.coroutines.flow.first

object IslandServiceLauncher {

    /**
     * Starts the service if the island is enabled and has a host. There is no explicit stop: the
     * running service watches the same two inputs and stops itself, whereas `stopService` would crash
     * the app if it overtook a pending foreground start.
     */
    fun sync(context: Context, enabled: Boolean, status: PermissionStatus) {
        if (!enabled || !status.canRun) return
        val intent = Intent(context, IslandOverlayService::class.java)
        try {
            context.startForegroundService(intent)
        } catch (_: ForegroundServiceStartNotAllowedException) {
            // Start plainly; the service goes to the foreground once its window is visible.
            try {
                context.startService(intent)
            } catch (_: BackgroundServiceStartNotAllowedException) {
                // Not possible from here. Opening the app syncs again.
            }
        }
    }

    /** For callers without a UI. Does nothing if the island is already running. */
    internal suspend fun syncFromSettings(context: Context) {
        val graph = context.islandGraph
        val enabled = graph.settings.settings.first().enabled
        graph.permissions.refresh()
        if (graph.controller.activeHost.value == null) {
            sync(context, enabled, graph.permissions.status.value)
        }
    }
}
