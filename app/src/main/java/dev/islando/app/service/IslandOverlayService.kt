package dev.islando.app.service

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.IBinder
import dev.islando.app.MainActivity
import dev.islando.app.R
import dev.islando.app.core.IslandUiState
import dev.islando.app.ui.theme.islandLook
import dev.islando.app.ui.theme.IslandTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Keeps the island on screen while it is enabled and some host can carry it. */
class IslandOverlayService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val controller by lazy { islandGraph.controller }
    private val systemEvents by lazy { SystemEventReceiver(this, controller, scope) }

    private val isDark by lazy { MutableStateFlow(resources.configuration.isNightModeActive) }

    private var island: Job? = null
    private var isForeground = false
    private var lastStartId = 0

    override fun onCreate() {
        super.onCreate()
        createChannel()
        islandGraph.permissions.refresh()
        systemEvents.register()
        // Before anything is shown: hosts() reads the same settings later.
        scope.launch {
            combine(islandGraph.settings.settings, isDark, ::islandLook).distinctUntilChanged().collect {
                IslandTheme.look = it
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        if (!goForeground()) scope.launch { retryForegroundOnceVisible() }
        if (island?.isActive != true) {
            systemEvents.sync()
            onConfigurationChanged(resources.configuration)
            // Lazy, so that stop() finds the job even if it is reached without suspending.
            island = scope.launch(start = CoroutineStart.LAZY) { hosts().collectLatest(::runOn) }
                .also { it.start() }
        }
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        isDark.value = newConfig.isNightModeActive
        val landscape = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
        if (!landscape) controller.measureDisplay()
        controller.updateEnvironment { copy(landscape = landscape) }
    }

    override fun onDestroy() {
        scope.cancel() // Removes the window.
        systemEvents.unregister()
        controller.onStopped()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** Compares instances, not kinds: a reconnected accessibility service has a new window token. */
    private fun hosts(): Flow<OverlayWindowHost?> = combine(
        islandGraph.settings.settings.map { it.enabled },
        IslandAccessibilityHost.connected,
        islandGraph.permissions.status,
    ) { enabled, accessibility, status ->
        when {
            !enabled -> null
            accessibility != null -> accessibility
            status.overlay -> controller.applicationHost
            else -> null
        }
    }.distinctUntilChanged()

    /** Suspends while [host] carries the island. Cancellation removes the window. */
    private suspend fun runOn(host: OverlayWindowHost?) {
        if (host == null) return stop()
        controller.onRunning(host.kind)
        val geometry = controller.geometry.filterNotNull().first { it.host == host.kind }
        val window = OverlayWindow(host, geometry, controller.motionStyle, controller.practice, controller::onAction)
        val probe = StatusBarProbe(controller.applicationHost) { visible ->
            controller.updateEnvironment { copy(immersive = !visible) }
        }
        try {
            probe.attach()
            combine(controller.uiState, controller.geometry.filterNotNull(), ::Pair)
                .first { (state, geometry) -> !window.render(state, geometry) }
            islandGraph.permissions.refresh()
            // A refused accessibility window means that service is going away; hosts() will tell.
            if (host === controller.applicationHost) stop()
        } finally {
            probe.remove()
            window.remove()
        }
    }

    /** Leaves the service alive if another start is already on its way; that one begins anew. */
    private fun stop() {
        controller.onStopped()
        stopSelf(lastStartId)
        island?.cancel()
    }

    private fun goForeground(): Boolean {
        try {
            startForeground(
                NOTIFICATION_ID,
                buildNotification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
            isForeground = true
        } catch (_: ForegroundServiceStartNotAllowedException) {
            // Possible after a background start; a visible overlay window lifts the restriction.
        }
        return isForeground
    }

    private suspend fun retryForegroundOnceVisible() {
        controller.activeHost.filterNotNull().first()
        controller.uiState.first { it != IslandUiState.Hidden }
        delay(WINDOW_VISIBLE_MS)
        if (!goForeground()) stop()
    }

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.service_channel),
            NotificationManager.IMPORTANCE_LOW,
        )
        channel.setShowBadge(false)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification = Notification.Builder(this, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_stat_island)
        .setColor(getColor(R.color.notification_accent))
        .setContentTitle(getString(R.string.service_title))
        .setContentText(getString(R.string.service_text))
        .setOngoing(true)
        .setContentIntent(
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE,
            ),
        )
        .build()

    private companion object {
        const val CHANNEL_ID = "service"
        const val NOTIFICATION_ID = 1

        /** Time for a freshly added window to be drawn and count as visible. */
        const val WINDOW_VISIBLE_MS = 500L
    }
}
