package dev.islando.app.service

import android.app.Notification
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle

/** The action behind the text field that the shade offers for this notification. */
internal fun Notification.replyAction(): Notification.Action? {
    val candidates = actions.orEmpty().filter { action ->
        action.textInput() != null && action.actionIntent?.isImmutable == false
    }
    return candidates.find { it.semanticAction == Notification.Action.SEMANTIC_ACTION_REPLY }
        ?: candidates.firstOrNull()
}

private fun Notification.Action.textInput(): RemoteInput? =
    remoteInputs?.firstOrNull { it.allowFreeFormInput }

/** Hands [text] to the app in the same way as the shade does. False if the app has withdrawn the action. */
internal fun Notification.Action.sendReply(context: Context, text: String): Boolean {
    val input = textInput() ?: return false
    val answer = Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
    RemoteInput.addResultsToIntent(
        remoteInputs, answer, Bundle().apply { putCharSequence(input.resultKey, text) },
    )
    RemoteInput.setResultsSource(answer, RemoteInput.SOURCE_FREE_FORM_INPUT)
    return try {
        actionIntent.send(context, 0, answer)
        true
    } catch (_: PendingIntent.CanceledException) {
        false
    }
}

/** In a conversation, the user's own messages have the user as their sender, or none. */
internal fun Notification.endsWithOwnMessage(): Boolean {
    val messages = extras.getParcelableArray(Notification.EXTRA_MESSAGES, Bundle::class.java) ?: return false
    val last = Notification.MessagingStyle.Message.getMessagesFromBundleArray(messages).lastOrNull()
    val user = extras.getParcelable(Notification.EXTRA_MESSAGING_PERSON, Person::class.java)
    return last != null && (last.senderPerson == null || last.senderPerson == user)
}
