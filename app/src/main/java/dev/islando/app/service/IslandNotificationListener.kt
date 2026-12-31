package dev.islando.app.service

import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.media.AudioManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import dev.islando.app.core.CallSnapshot
import dev.islando.app.core.IslandEvent
import dev.islando.app.core.LiveActivity
import dev.islando.app.core.LiveButton
import dev.islando.app.core.LiveCommand
import dev.islando.app.core.NotificationSnapshot
import dev.islando.app.core.OngoingKind
import dev.islando.app.core.OngoingSnapshot
import dev.islando.app.core.SystemPulse
import dev.islando.app.core.TimerSnapshot
import dev.islando.app.data.NotificationGate
import dev.islando.app.data.PostedNotification
import dev.islando.app.data.isChosenActivity
import dev.islando.app.data.loadAppIcon
import dev.islando.app.data.turnTorchOff
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Source of notifications, and the key to the media sessions. Idle while the island is off. */
class IslandNotificationListener : NotificationListenerService(), NotificationOpener {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val controller by lazy { islandGraph.controller }
    private val gate by lazy { NotificationGate(packageName) }
    private val reader by lazy { LiveNotificationReader(this) }

    private val assistant by lazy { AssistantLink(controller::holds) }

    private var connection: Job? = null
    private var allowlist = emptySet<String>()
    private var activityApps = emptySet<String>()

    /** Accepted, in order of arrival, waiting for their icon. */
    private val waiting = LinkedHashMap<String, NotificationSnapshot>()
    private var delivery: Job? = null

    /** Calls and timers by notification key. */
    private val live = LinkedHashMap<String, LiveActivity>()

    override fun onListenerConnected() {
        islandGraph.permissions.refresh()
        controller.notificationOpener = this
        connection?.cancel()
        connection = scope.launch {
            launch {
                islandGraph.settings.settings.collect {
                    allowlist = it.peekAllowlist
                    if (activityApps != it.activityApps) {
                        activityApps = it.activityApps
                        if (controller.activeHost.value != null) refreshLive()
                    }
                }
            }
            controller.activeHost.map { it != null }.distinctUntilChanged().collectLatest { running ->
                if (running) {
                    coroutineScope {
                        launch { observeLive() }
                        launch { observePhone() }
                        launch { observeAssistant() }
                        observeMedia()
                    }
                }
            }
        }
    }

    override fun onListenerDisconnected() {
        connection?.cancel()
        delivery?.cancel()
        waiting.clear()
        if (controller.notificationOpener === this) controller.notificationOpener = null
        islandGraph.permissions.refresh()
    }

    override fun onDestroy() {
        super.onDestroy()
        onListenerDisconnected()
        scope.cancel()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification, rankings: RankingMap) {
        if (controller.activeHost.value == null) return
        if (updateLive(sbn, rankings)) {
            assistant.onPosted(sbn)
            return
        }
        val posted = sbn.toPosted(rankings)
        if (!gate.accept(posted, allowlist)) return
        waiting[posted.key] = NotificationSnapshot(
            key = posted.key,
            packageName = posted.packageName,
            title = posted.title.orEmpty(),
            body = posted.body.orEmpty(),
            canReply = sbn.notification.replyAction() != null,
        )
        if (delivery?.isActive != true) delivery = scope.launch { deliverWaiting() }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        gate.onRemoved(sbn.key)
        waiting.remove(sbn.key)
        assistant.onRemoved(sbn.key)
        live.remove(sbn.key)?.let {
            publishLive()
            onEnded(it)
        }
        val isPlayer = sbn.notification.extras.containsKey(Notification.EXTRA_MEDIA_SESSION)
        controller.dispatch(IslandEvent.NotificationRemoved(sbn.key, isPlayer))
    }

    override fun open(key: String) {
        val notification = active(key)
        val intent = notification?.contentIntent ?: return
        intent.sendFromIsland(this)
        // The system does this itself only for taps in the shade.
        if (notification.flags and Notification.FLAG_AUTO_CANCEL != 0) cancelNotification(key)
    }

    override fun command(key: String, command: LiveCommand) {
        val sbn = activeSbn(key) ?: return
        when (command) {
            LiveCommand.HANG_UP -> reader.hangUp(sbn)
            LiveCommand.ANSWER, LiveCommand.DECLINE -> reader.respond(sbn, command)
            else -> LiveNotificationReader.intentFor(sbn.notification, command)?.sendFromIsland(this)
        }
    }

    override fun press(key: String, button: LiveButton) {
        if (button.index == LiveButton.STOP) {
            open(key)
            return
        }
        if (button.index == LiveButton.TORCH_OFF) {
            // On a Galaxy S24 nothing happened when the island pressed the button of the system.
            if (!turnTorchOff(this)) active(key)?.actions?.firstOrNull()?.actionIntent?.sendFromIsland(this)
            return
        }
        val action = active(key)?.actions?.getOrNull(button.index) ?: return
        // The buttons may have changed since they were drawn.
        if (action.title?.toString().orEmpty() == button.label) action.actionIntent?.sendFromIsland(this)
    }

    override fun answer(questionId: Long, isYes: Boolean) = AssistantLink.answer(this, questionId, isYes)

    override fun reply(key: String, text: String): Boolean =
        active(key)?.replyAction()?.sendReply(this, text) ?: false

    private fun active(key: String): Notification? = activeSbn(key)?.notification

    private fun activeSbn(key: String): StatusBarNotification? = try {
        getActiveNotifications(arrayOf(key))?.firstOrNull()
    } catch (_: SecurityException) {
        null // Access was revoked while the island was showing it.
    }

    /** Returns whether [sbn] is a lasting activity rather than a message. */
    private fun updateLive(sbn: StatusBarNotification, rankings: RankingMap): Boolean {
        val old = live[sbn.key]
        val isChosen = sbn.packageName in activityApps &&
            sbn.toPosted(rankings).copy(isOngoing = sbn.isLasting).isChosenActivity(activityApps)
        val new = reader.read(sbn, old, isChosen)
        if (new == null) live.remove(sbn.key) else live[sbn.key] = new
        if (new != old) publishLive()
        if (new == null && old != null) onEnded(old)
        return new != null
    }

    private fun onEnded(activity: LiveActivity) {
        if (activity !is OngoingSnapshot) return
        // It says itself whether it worked.
        if (activity.kind == OngoingKind.ASSISTANT && activity.progress != 1f) return
        if (activity.isRecording || (activity.progress ?: 0f) >= DONE_PROGRESS) {
            controller.dispatch(IslandEvent.PulseRaised(SystemPulse.TransferDone(activity.icon)))
        }
    }

    private fun publishLive() {
        val calls = live.values.filterIsInstance<CallSnapshot>()
        val timers = live.values.filterIsInstance<TimerSnapshot>()
        val call = calls.firstOrNull { it.isIncoming } ?: calls.firstOrNull()
        val timer = timers.filter { it.isRunning }.minByOrNull { it.endsAtMs } ?: timers.firstOrNull()
        // One of each kind per app is enough to turn through.
        val ongoing = live.values.filterIsInstance<OngoingSnapshot>()
            .distinctBy { it.packageName to it.kind }
            .let { all -> all.filter { it.kind != OngoingKind.PLAIN || all.none { other -> other.isBetterThan(it) } } }
        controller.dispatch(IslandEvent.LiveChanged(listOfNotNull(call, timer) + ongoing))
    }

    /** An app that marks one of its notifications as live needs no plain one beside it. */
    private fun OngoingSnapshot.isBetterThan(plain: OngoingSnapshot) =
        packageName == plain.packageName && kind != OngoingKind.PLAIN

    private fun refreshLive() {
        try {
            val rankings = currentRanking ?: return
            activeNotifications?.forEach { if (updateLive(it, rankings)) assistant.onPosted(it) }
        } catch (_: SecurityException) {
            // Access was just revoked; the disconnect follows.
        }
    }

    /** A Samsung call only turns from ringing to talking in the audio mode, not in its notification. */
    private suspend fun observeLive() {
        val audio = getSystemService(AudioManager::class.java)
        val modes = AudioManager.OnModeChangedListener { refreshLive() }
        audio.addOnModeChangedListener(mainExecutor, modes)
        try {
            refreshLive()
            awaitCancellation()
        } finally {
            audio.removeOnModeChangedListener(modes)
            live.clear()
            controller.dispatch(IslandEvent.NotificationsLost)
        }
    }

    /** A ring without sound does not change the audio mode. */
    private suspend fun observePhone() {
        val telephony = getSystemService(TelephonyManager::class.java)
        islandGraph.permissions.status.map { it.endCalls }.distinctUntilChanged().collectLatest { isAllowed ->
            if (!isAllowed) return@collectLatest
            val calls = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                override fun onCallStateChanged(state: Int) = refreshLive()
            }
            try {
                telephony.registerTelephonyCallback(mainExecutor, calls)
                awaitCancellation()
            } catch (_: SecurityException) {
                // Just revoked.
            } finally {
                telephony.unregisterTelephonyCallback(calls)
            }
        }
    }

    private suspend fun observeAssistant() {
        try {
            controller.uiState.collect { assistant.onIslandChanged() }
        } finally {
            assistant.onIslandOff()
        }
    }

    private suspend fun observeMedia() {
        val component = ComponentName(this, IslandNotificationListener::class.java)
        val sessions = MediaSessionObserver(this, component)
        controller.mediaSessions = sessions
        try {
            sessions.run { controller.dispatch(IslandEvent.MediaChanged(it)) }
        } finally {
            controller.mediaSessions = null
            controller.dispatch(IslandEvent.MediaChanged(null))
        }
    }

    private suspend fun deliverWaiting() {
        while (true) {
            val (key, next) = waiting.entries.firstOrNull() ?: return
            val icon = withContext(Dispatchers.IO) { packageManager.loadAppIcon(next.packageName) }
            // Removed or updated at the source while the icon was loading.
            val latest = waiting.remove(key) ?: continue
            controller.dispatch(IslandEvent.NotificationPosted(latest.copy(icon = icon)))
        }
    }

    private fun StatusBarNotification.toPosted(rankings: RankingMap): PostedNotification {
        val ranking = Ranking()
        val isRanked = rankings.getRanking(key, ranking)
        val extras = notification.extras
        return PostedNotification(
            key = key,
            packageName = packageName,
            title = extras.getCharSequence(Notification.EXTRA_TITLE).toLine(),
            body = extras.getCharSequence(Notification.EXTRA_TEXT).toLine(),
            category = notification.category,
            isOngoing = isOngoing,
            isGroupSummary = notification.flags and Notification.FLAG_GROUP_SUMMARY != 0,
            isSilent = isRanked && ranking.importance < NotificationManager.IMPORTANCE_DEFAULT,
            isHidden = isRanked && ranking.importance <= NotificationManager.IMPORTANCE_MIN,
            isBlockedByDnd = isRanked && !ranking.matchesInterruptionFilter(),
            isOwnMessage = notification.endsWithOwnMessage(),
        )
    }

    private fun CharSequence?.toLine(): String? =
        this?.toString()?.take(MAX_TEXT_LENGTH)?.replace('\n', ' ')?.trim()

    private companion object {
        /** More than one line can show; keeps text layout cheap. */
        const val MAX_TEXT_LENGTH = 200

        /** Progress is often not reported to the very end. */
        const val DONE_PROGRESS = 0.9f
    }
}
