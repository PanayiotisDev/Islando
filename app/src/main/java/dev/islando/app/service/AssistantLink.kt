package dev.islando.app.service

import android.app.BroadcastOptions
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.notification.StatusBarNotification
import dev.islando.app.core.AssistantPhase
import dev.islando.app.core.LiveQuestion

/**
 * Tells Mimic whether the island shows its running task. Meanwhile Mimic hides its own card, which would
 * lie over the island. Mimic puts one intent for each answer into its notification. Main thread only.
 */
internal class AssistantLink(private val isShown: (key: String) -> Boolean) {
    private var key: String? = null
    private var shown: PendingIntent? = null
    private var hidden: PendingIntent? = null
    private var told: Boolean? = null

    /** Every update is answered, so that Mimic notices if the island is gone. */
    fun onPosted(sbn: StatusBarNotification) {
        if (!isFromAssistant(sbn)) return
        key = sbn.key
        shown = sbn.notification.extras.intent(SHOWN)
        hidden = sbn.notification.extras.intent(HIDDEN)
        tell(isShown(sbn.key))
    }

    fun onRemoved(key: String) {
        if (key == this.key) forget()
    }

    fun onIslandChanged() {
        val isShown = isShown(key ?: return)
        if (isShown != told) tell(isShown)
    }

    fun onIslandOff() {
        if (key != null) tell(false)
        forget()
    }

    private fun tell(isShown: Boolean) {
        told = isShown
        try {
            (if (isShown) shown else hidden)?.send()
        } catch (_: PendingIntent.CanceledException) {
            // The task has just ended.
        }
    }

    private fun forget() {
        key = null
        shown = null
        hidden = null
        told = null
    }

    private fun Bundle.intent(name: String) = getParcelable(name, PendingIntent::class.java)

    companion object {
        private const val MIMIC = "com.pp.mimic"

        // The same names as in Mimic, service/IslandLink.kt.
        private const val SHOWN = "com.pp.mimic.island.SHOWN"
        private const val HIDDEN = "com.pp.mimic.island.HIDDEN"
        private const val PHASE = "com.pp.mimic.island.PHASE"
        private const val NOTICE = "com.pp.mimic.island.NOTICE"
        private const val QUESTION = "com.pp.mimic.island.QUESTION"
        private const val QUESTION_ID = "com.pp.mimic.island.QUESTION_ID"
        private const val ANSWER = "com.pp.mimic.island.ANSWER"
        private const val YES = "yes"
        private const val RECEIVER = "com.pp.mimic.service.IslandAnswerReceiver"
        private const val MAX_QUESTION = 160

        fun isFromAssistant(sbn: StatusBarNotification) =
            sbn.packageName == MIMIC && sbn.notification.extras.containsKey(SHOWN)

        fun phaseOf(notification: Notification): AssistantPhase {
            val name = notification.extras.getString(PHASE)
            return AssistantPhase.entries.find { it.name == name } ?: AssistantPhase.WORKING
        }

        fun questionOf(notification: Notification): LiveQuestion? =
            notification.read(QUESTION, needsAnswer = true) ?: notification.read(NOTICE, needsAnswer = false)

        private fun Notification.read(name: String, needsAnswer: Boolean): LiveQuestion? =
            extras.getCharSequence(name)?.toString()?.take(MAX_QUESTION)
                ?.let { LiveQuestion(extras.getLong(QUESTION_ID), it, needsAnswer) }

        /**
         * Not a button of the notification: any app that may read those could press it. Android tells
         * Mimic who sent this, and Mimic takes a yes only from the island.
         */
        fun answer(context: Context, questionId: Long, isYes: Boolean) {
            val intent = Intent(ANSWER).setClassName(MIMIC, RECEIVER)
                .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                .putExtra(QUESTION_ID, questionId)
                .putExtra(YES, isYes)
            val options = BroadcastOptions.makeBasic().setShareIdentityEnabled(true)
            context.sendBroadcast(intent, null, options.toBundle())
        }
    }
}
