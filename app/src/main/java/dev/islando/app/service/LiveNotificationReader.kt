package dev.islando.app.service

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.app.Person
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.os.Bundle
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import android.util.LruCache
import android.view.View
import android.view.ViewGroup
import android.widget.Chronometer
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import dev.islando.app.R
import dev.islando.app.core.AssistantPhase
import dev.islando.app.core.CallSnapshot
import dev.islando.app.core.IslandImage
import dev.islando.app.core.LiveActivity
import dev.islando.app.core.LiveButton
import dev.islando.app.core.LiveCommand
import dev.islando.app.core.OngoingKind
import dev.islando.app.core.OngoingSnapshot
import dev.islando.app.core.TimerSnapshot
import dev.islando.app.data.PhoneState
import dev.islando.app.data.isHangUpLabel
import dev.islando.app.data.isPlainCall
import dev.islando.app.data.isTorch
import dev.islando.app.data.loadAppIcon
import dev.islando.app.data.phoneState
import dev.islando.app.data.shortValue
import kotlin.math.abs

/** "4:26" or "1:04:26" in milliseconds, in any digits; null if it is something else. */
internal fun parseClock(text: CharSequence): Long? {
    val parts = text.trim().split(':').map { it.toIntOrNull() ?: return null }
    if (parts.size !in 2..3) return null
    return parts.fold(0L) { total, part -> total * 60 + part } * 1000
}

/** Since Android 14 the user can swipe away what a running app shows, and some then leave out the first sign. */
internal val StatusBarNotification.isLasting: Boolean
    get() = isOngoing || notification.flags and Notification.FLAG_FOREGROUND_SERVICE != 0

/** Recognises calls, timers and other lasting activities among the notifications. Main thread only. */
internal class LiveNotificationReader(private val context: Context) {

    private val audio = context.getSystemService(AudioManager::class.java)
    private val telephony = context.getSystemService(TelephonyManager::class.java)
    private val telecom = context.getSystemService(TelecomManager::class.java)
    private val icons = LruCache<String, IslandImage>(ICON_CACHE_SIZE)

    /**
     * [previous] is what the same notification meant before; small clock differences keep its times.
     * [isChosen]: the user wants it on the island although nothing marks it as an activity.
     */
    fun read(sbn: StatusBarNotification, previous: LiveActivity?, isChosen: Boolean): LiveActivity? =
        readCall(sbn, previous as? CallSnapshot) ?: readPlainCall(sbn, previous as? CallSnapshot)
            ?: readLasting(sbn, previous, isChosen)

    private fun readLasting(sbn: StatusBarNotification, previous: LiveActivity?, isChosen: Boolean): LiveActivity? {
        val notification = sbn.notification
        val isSummary = notification.flags and Notification.FLAG_GROUP_SUMMARY != 0
        val isPlayer = notification.extras.containsKey(Notification.EXTRA_MEDIA_SESSION)
        if (!(if (isChosen) sbn.isLasting else sbn.isOngoing) || isSummary || isPlayer || sbn.packageName == context.packageName) return null
        val chronometer = notification.extras
            .getParcelable(SAMSUNG_CHRONOMETER, RemoteViews::class.java)?.findChronometer()
        return readTimer(sbn, chronometer, previous as? TimerSnapshot)
            ?: readOngoing(sbn, chronometer, previous as? OngoingSnapshot, isChosen)
    }

    private fun readCall(sbn: StatusBarNotification, previous: CallSnapshot?): CallSnapshot? {
        val notification = sbn.notification
        val extras = notification.extras
        if (extras.getString(Notification.EXTRA_TEMPLATE) != CALL_STYLE) {
            return null
        }
        var isIncoming = extras.getInt(Notification.EXTRA_CALL_TYPE) ==
            Notification.CallStyle.CALL_TYPE_INCOMING && extras.intent(Notification.EXTRA_ANSWER_INTENT) != null
        // Samsung's phone app marks a ringing call as an ongoing one.
        if (!isIncoming && isPhone(sbn)) {
            when (phoneState(callState(), audio.mode)) {
                PhoneState.RINGING -> if (isGranted(Manifest.permission.ANSWER_PHONE_CALLS)) isIncoming = true else return null
                PhoneState.TALKING -> Unit
                PhoneState.IDLE -> return null
            }
        }

        val person = extras.getParcelable(Notification.EXTRA_CALL_PERSON, Person::class.java)
        val name = person?.name ?: extras.getCharSequence(Notification.EXTRA_TITLE)
        return CallSnapshot(
            key = sbn.key,
            name = name?.toString()?.trim().orEmpty(),
            photo = previous?.photo?.takeIf { previous.name == name?.toString()?.trim() }
                ?: (person?.icon ?: notification.getLargeIcon())?.toImage("call:${sbn.key}:$name"),
            isIncoming = isIncoming,
            connectedAtMs = if (isIncoming || notification.`when` <= 0) {
                null
            } else {
                notification.`when`.toElapsed().near(previous?.connectedAtMs)
            },
            canHangUp = !isIncoming && (hangUpIntent(notification) != null || canEndPhoneCall(sbn)),
        )
    }

    /** Viber and others show a running call like any lasting notification. */
    private fun readPlainCall(sbn: StatusBarNotification, previous: CallSnapshot?): CallSnapshot? {
        val notification = sbn.notification
        val extras = notification.extras
        val isSummary = notification.flags and Notification.FLAG_GROUP_SUMMARY != 0
        if (!sbn.isLasting || isSummary || sbn.packageName == context.packageName || isPhone(sbn)) return null
        if (!isPlainCall(notification.category, notification.channelId, audio.mode)) return null
        val name = extras.text(Notification.EXTRA_TITLE)
        return CallSnapshot(
            key = sbn.key,
            name = name.ifEmpty { extras.text(Notification.EXTRA_TEXT) },
            photo = previous?.photo?.takeIf { previous.name == name }
                ?: notification.getLargeIcon()?.toImage("call:${sbn.key}:$name"),
            // Not told by the app: counted from when the island first saw the talk.
            connectedAtMs = if (extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER)) {
                notification.`when`.toElapsed().near(previous?.connectedAtMs)
            } else {
                previous?.connectedAtMs ?: SystemClock.elapsedRealtime()
            },
            canHangUp = hangUpIntent(notification) != null,
        )
    }

    /** Deprecated in favour of a listener per SIM; this one knows the calls of all of them. */
    @Suppress("DEPRECATION", "MissingPermission")
    private fun callState(): Int? =
        if (isGranted(Manifest.permission.READ_PHONE_STATE)) telephony.callState else null

    private fun isGranted(permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun isPhone(sbn: StatusBarNotification) =
        sbn.packageName == SAMSUNG_CALLS || sbn.packageName == telecom.defaultDialerPackage

    /** [command] is about a call that rings. */
    @Suppress("DEPRECATION", "MissingPermission")
    fun respond(sbn: StatusBarNotification, command: LiveCommand) {
        val intent = intentFor(sbn.notification, command)
        if (intent != null) {
            intent.sendFromIsland(context)
        } else if (isPhone(sbn) && phoneState(callState(), audio.mode) == PhoneState.RINGING) {
            try {
                if (command == LiveCommand.ANSWER) telecom.acceptRingingCall() else telecom.endCall()
            } catch (_: SecurityException) {
                // The permission was just revoked.
            }
        }
    }

    fun hangUp(sbn: StatusBarNotification) {
        val intent = hangUpIntent(sbn.notification)
        when {
            intent != null -> intent.sendFromIsland(context)
            canEndPhoneCall(sbn) -> endPhoneCall()
        }
    }

    /** Only for the phone app itself: ending "the" call must not hit another app's. */
    private fun canEndPhoneCall(sbn: StatusBarNotification) =
        isPhone(sbn) && isGranted(Manifest.permission.ANSWER_PHONE_CALLS)

    /** Deprecated in favour of being the phone app, which the island is not. */
    @Suppress("DEPRECATION")
    private fun endPhoneCall() {
        try {
            telecom.endCall()
        } catch (_: SecurityException) {
            // The permission was just revoked.
        }
    }

    private fun readTimer(
        sbn: StatusBarNotification,
        chronometer: Chronometer?,
        previous: TimerSnapshot?,
    ): TimerSnapshot? {
        val notification = sbn.notification
        val extras = notification.extras
        val now = SystemClock.elapsedRealtime()
        val timer = if (chronometer != null) {
            if (chronometer.tag != SAMSUNG_TIMER_TAG) return null
            // While paused it does not count down but shows a fixed text.
            val pausedMs = if (chronometer.isCountDown) null else parseClock(chronometer.text) ?: return null
            // "name / time at which it rings"
            val info = extras.getCharSequence(SAMSUNG_INFO)?.toString().orEmpty()
            val hasButtons = (notification.actions?.size ?: 0) >= 2
            TimerSnapshot(
                key = sbn.key,
                label = info.substringBeforeLast(SEPARATOR, missingDelimiterValue = ""),
                endsAtMs = chronometer.base,
                pausedRemainingMs = pausedMs,
                canToggle = hasButtons,
                canCancel = hasButtons,
            )
        } else {
            val countsDown = extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER) &&
                extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN)
            if (!countsDown) return null
            TimerSnapshot(
                key = sbn.key,
                label = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty(),
                endsAtMs = notification.`when`.toElapsed(),
            )
        }
        return timer.copy(
            endsAtMs = if (timer.isRunning) timer.endsAtMs.near(previous?.endsAtMs) else 0,
            // The full length is not told, so it is what was left when the timer was first seen.
            totalMs = maxOf(previous?.totalMs ?: 0, timer.remainingAt(now)),
        )
    }

    private fun readOngoing(
        sbn: StatusBarNotification,
        chronometer: Chronometer?,
        previous: OngoingSnapshot?,
        isChosen: Boolean,
    ): OngoingSnapshot? {
        val notification = sbn.notification
        val extras = notification.extras
        val max = extras.getInt(Notification.EXTRA_PROGRESS_MAX)
        val progress = if (max > 0 && !extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE)) {
            (extras.getInt(Notification.EXTRA_PROGRESS).toFloat() / max).coerceIn(0f, 1f)
        } else {
            null
        }
        val isPromoted = extras.getBoolean(PROMOTED) || extras.containsKey(SAMSUNG_STYLE)
        val kind = when {
            AssistantLink.isFromAssistant(sbn) -> OngoingKind.ASSISTANT
            chronometer?.tag == SAMSUNG_RECORDER_TAG -> OngoingKind.VOICE_RECORDING
            notification.channelId in SCREEN_RECORDING_CHANNELS -> OngoingKind.SCREEN_RECORDING
            chronometer?.tag == SAMSUNG_STOPWATCH_TAG ||
                notification.category == Notification.CATEGORY_STOPWATCH -> OngoingKind.STOPWATCH
            isSystemTorch(sbn) -> OngoingKind.TORCH
            isPromoted || notification.category == Notification.CATEGORY_NAVIGATION -> OngoingKind.GENERAL
            progress != null -> OngoingKind.TRANSFER
            isChosen -> OngoingKind.PLAIN
            else -> return null
        }

        val now = SystemClock.elapsedRealtime()
        val showsTime = extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER)
        val shownMs = chronometer?.let { parseClock(it.text) }
        // A stopped one keeps its fixed text, and as its base the moment of its creation just now.
        val pausedMs = shownMs?.takeIf { it > 0 && now - checkNotNull(chronometer).base < it - 1_500 }
        val startedAt = when {
            pausedMs != null -> null
            chronometer != null -> chronometer.base
            showsTime -> notification.`when`.toElapsed()
            // Samsung writes the time into the text once a second.
            kind == OngoingKind.SCREEN_RECORDING -> parseClock(extras.text(Notification.EXTRA_TEXT))
                ?.let { now - it } ?: previous?.startedAtMs ?: sbn.postTime.toElapsed()
            else -> null
        }
        val title = extras.text(Notification.EXTRA_TITLE).ifEmpty { extras.text(SAMSUNG_PRIMARY) }
        val text = extras.text(Notification.EXTRA_TEXT).ifEmpty { extras.text(SAMSUNG_INFO) }
        return OngoingSnapshot(
            key = sbn.key,
            kind = kind,
            title = title,
            text = text,
            shortText = extras.text(SHORT_TEXT).ifEmpty { extras.text(SAMSUNG_CHIP_TEXT) }
                .takeIf { it.length <= MAX_SHORT_TEXT }.orEmpty()
                .ifEmpty { if (kind == OngoingKind.PLAIN) shortValue(title, text, MAX_SHORT_TEXT) else "" },
            icon = when (kind) {
                OngoingKind.GENERAL, OngoingKind.PLAIN, OngoingKind.TRANSFER, OngoingKind.ASSISTANT -> notification.activityIcon(sbn)
                else -> null
            },
            startedAtMs = startedAt?.near(previous?.startedAtMs),
            pausedElapsedMs = pausedMs,
            progress = progress,
            question = if (kind == OngoingKind.ASSISTANT) AssistantLink.questionOf(sbn.notification) else null,
            phase = if (kind == OngoingKind.ASSISTANT) AssistantLink.phaseOf(notification) else AssistantPhase.WORKING,
            buttons = when (kind) {
                OngoingKind.TORCH -> listOf(LiveButton(LiveButton.TORCH_OFF, context.getString(R.string.ui_turn_off)))
                OngoingKind.ASSISTANT -> notification.buttons(sbn.packageName, MAX_CONTROLS)
                OngoingKind.SCREEN_RECORDING -> notification.buttons(sbn.packageName)
                    .ifEmpty { listOf(LiveButton(LiveButton.STOP, context.getString(R.string.ui_stop))) }
                else -> notification.buttons(sbn.packageName)
            },
        )
    }

    /** Only the system's own: a torch app has to know what happens to its light. */
    private fun isSystemTorch(sbn: StatusBarNotification): Boolean {
        val notification = sbn.notification
        val icon = notification.smallIcon?.takeIf { it.type == Icon.TYPE_RESOURCE }
        return isSystemApp(sbn.packageName) && isTorch(
            notification.extras.text(Notification.EXTRA_TITLE), notification.channelId, sbn.tag, icon?.name(sbn.packageName),
        )
    }

    private fun isSystemApp(packageName: String): Boolean = try {
        val info = context.packageManager.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0))
        info.flags and ApplicationInfo.FLAG_SYSTEM != 0
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    private fun Icon.name(owner: String): String? = try {
        context.packageManager.getResourcesForApplication(resPackage.ifEmpty { owner }).getResourceEntryName(resId)
    } catch (_: PackageManager.NameNotFoundException) {
        null
    } catch (_: Resources.NotFoundException) {
        null
    }

    /** The turn arrow or courier if there is one, else the icon of the app. */
    private fun Notification.activityIcon(sbn: StatusBarNotification): IslandImage? {
        getLargeIcon()?.let { return it.toImage("large:${sbn.key}:${sbn.postTime}") }
        // Parts of the system have an icon that nobody has ever seen.
        val glyph = smallIcon?.takeIf { it.type == Icon.TYPE_RESOURCE && isSystemApp(sbn.packageName) }
        if (glyph != null && context.packageManager.getLaunchIntentForPackage(sbn.packageName) == null) {
            return cached("glyph:${sbn.packageName}:${glyph.resId}") { key ->
                glyph.toImage(key)?.let { IslandImage(key, it.bitmap, isGlyph = true) }
            }
        }
        return cached("app:${sbn.packageName}") {
            context.packageManager.loadAppIcon(sbn.packageName) ?: smallIcon?.toImage(it)
        }
    }

    private fun Notification.buttons(packageName: String, max: Int = MAX_BUTTONS): List<LiveButton> =
        actions.orEmpty().withIndex()
            .filter { (_, action) -> action.actionIntent != null && action.remoteInputs.isNullOrEmpty() }
            .take(max)
            .map { (index, action) ->
                val icon = action.getIcon()?.takeIf { it.type == Icon.TYPE_RESOURCE && it.resId != 0 }
                LiveButton(
                    index = index,
                    label = action.title?.toString().orEmpty(),
                    icon = icon?.let {
                        cached("button:$packageName:${it.resId}") { key -> it.toImage(key, BUTTON_ICON_PX) }
                    },
                )
            }

    private inline fun cached(key: String, load: (String) -> IslandImage?): IslandImage? =
        icons[key] ?: load(key)?.also { icons.put(key, it) }

    private fun Bundle.text(key: String) =
        getCharSequence(key)?.toString()?.take(MAX_TEXT)?.replace('\n', ' ')?.trim().orEmpty()

    private fun RemoteViews.findChronometer(): Chronometer? = try {
        apply(context, FrameLayout(context)).findChronometer()
    } catch (_: RuntimeException) {
        null // A layout that only the system can show.
    }

    private fun View.findChronometer(): Chronometer? = when (this) {
        is Chronometer -> this
        is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).findChronometer() }
        else -> null
    }

    private fun Icon.toImage(key: String, sizePx: Int = PHOTO_PX): IslandImage? =
        loadDrawable(context)?.let {
            IslandImage(key, it.toBitmap(sizePx, sizePx).asImageBitmap())
        }

    private fun Long.toElapsed() = this - System.currentTimeMillis() + SystemClock.elapsedRealtime()

    private fun Long.near(previous: Long?) =
        if (previous != null && abs(this - previous) < CLOCK_TOLERANCE_MS) previous else this

    companion object {
        private val CALL_STYLE: String = Notification.CallStyle::class.java.name
        private const val SAMSUNG_CALLS = "com.samsung.android.incallui"
        private const val SAMSUNG_CHRONOMETER = "android.ongoingActivityNoti.chronometerRemoteView"
        private const val SAMSUNG_TIMER_TAG = "timer_ongoing_activity_chronometer"
        private const val SAMSUNG_STOPWATCH_TAG = "stopwatch_ongoing_activity_chronometer"
        private const val SAMSUNG_RECORDER_TAG = "voice_recorder_ongoing_activity_chronometer_tag"
        private const val SAMSUNG_STYLE = "android.ongoingActivityNoti.style"
        private const val SAMSUNG_PRIMARY = "android.ongoingActivityNoti.primaryInfo"
        private const val SAMSUNG_CHIP_TEXT = "android.ongoingActivityNoti.chipExpandedText"
        private const val SAMSUNG_INFO = "android.ongoingActivityNoti.secondaryInfo"

        /** Android 16: Notification.EXTRA_REQUEST_PROMOTED_ONGOING and EXTRA_SHORT_CRITICAL_TEXT. */
        private const val PROMOTED = "android.requestPromotedOngoing"
        private const val SHORT_TEXT = "android.shortCriticalText"

        /** Screen recorders of Samsung and of Android itself. */
        private val SCREEN_RECORDING_CHANNELS = setOf("CHANNEL_ID_RECORDING_SCREEN", "screen_record")
        private const val MAX_BUTTONS = 2

        /** Teaching the assistant: speak, done, cancel. */
        private const val MAX_CONTROLS = 3
        private const val MAX_TEXT = 80
        private const val MAX_SHORT_TEXT = 9
        private const val BUTTON_ICON_PX = 72
        private const val ICON_CACHE_SIZE = 24
        private const val SEPARATOR = " / "
        private const val PHOTO_PX = 132
        private const val CLOCK_TOLERANCE_MS = 700L

        fun intentFor(notification: Notification, command: LiveCommand): PendingIntent? {
            val extras = notification.extras
            return when (command) {
                LiveCommand.ANSWER -> extras.intent(Notification.EXTRA_ANSWER_INTENT)
                LiveCommand.DECLINE -> extras.intent(Notification.EXTRA_DECLINE_INTENT)
                LiveCommand.HANG_UP -> hangUpIntent(notification)
                // Samsung's order: cancel, then pause or resume.
                LiveCommand.CANCEL_TIMER -> notification.actions?.getOrNull(0)?.actionIntent
                LiveCommand.TOGGLE_TIMER -> notification.actions?.getOrNull(1)?.actionIntent
            }
        }

        /** Null for Samsung phone calls, which pass the intent that merely opens the call screen. */
        private fun hangUpIntent(notification: Notification): PendingIntent? =
            notification.extras.intent(Notification.EXTRA_HANG_UP_INTENT)
                ?.takeIf { it != notification.contentIntent }
                ?: notification.actions?.takeIf { notification.extras.getString(Notification.EXTRA_TEMPLATE) != CALL_STYLE }
                    ?.find { isHangUpLabel(it.title?.toString().orEmpty()) }?.actionIntent

        private fun Bundle.intent(key: String) = getParcelable(key, PendingIntent::class.java)
    }
}
