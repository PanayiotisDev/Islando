package dev.islando.app.ui.island

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.islando.app.R
import dev.islando.app.core.IslandAction
import dev.islando.app.core.IslandGeometry
import dev.islando.app.core.MessageSnapshot
import dev.islando.app.core.ReplyForm
import dev.islando.app.ui.theme.IslandTheme
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first

private val FieldHeight = 38.dp
private val FieldStyle get() = BodyStyle.copy(color = IslandTheme.look.primary, fontSize = 15.sp, lineHeight = 19.sp)

/** What was typed outlives the form, which a touch beside it closes. One message at a time. */
internal class ReplyDraft {
    private var key by mutableStateOf<String?>(null)
    private var text = TextFieldState()
    private var sent = ""

    fun textFor(messageKey: String): TextFieldState {
        if (key != messageKey) {
            key = messageKey
            text = TextFieldState()
        }
        return text
    }

    /** Empties the field, so that the next reply to the same person does not begin with this one. */
    fun take(): String {
        sent = text.text.trim().toString()
        text.clearText()
        return sent
    }

    fun giveBack() {
        if (text.text.isEmpty()) text.setTextAndPlaceCursorAtEnd(sent)
    }
}

internal val LocalReplyDraft = compositionLocalOf { ReplyDraft() }

/** The held message, with a text field below it while the user replies. */
@Composable
internal fun MessageCard(
    message: MessageSnapshot,
    reply: ReplyForm?,
    isCurrent: Boolean,
    onAction: (IslandAction) -> Unit,
) {
    val latest = message.latest
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).opens(latest.key, isCurrent, onAction)) {
                BannerContent(latest, isNew = false, hasLongBody = message.hasLongBody)
            }
            if (latest.canReply) {
                Box(Modifier.padding(end = 16.dp).ridesOnEnd().revealed(1)) {
                    RoundButton(
                        if (reply == null) R.drawable.ic_ui_reply else R.drawable.ic_ui_close,
                        if (reply == null) R.string.ui_reply else R.string.ui_cancel,
                        PhotoBackground,
                        enabled = isCurrent,
                        size = 38.dp,
                    ) { onAction(if (reply == null) IslandAction.StartReply else IslandAction.StopReply) }
                }
            }
        }
        if (reply != null) ReplyField(message, reply, isCurrent, onAction)
    }
}

@Composable
private fun ReplyField(
    message: MessageSnapshot,
    reply: ReplyForm,
    isCurrent: Boolean,
    onAction: (IslandAction) -> Unit,
) {
    val key = message.latest.key
    val draft = LocalReplyDraft.current
    val text = draft.textFor(key)
    val act by rememberUpdatedState(onAction)
    val send = {
        if (text.text.isNotBlank()) act(IslandAction.SendReply(key, draft.take()))
    }
    val focus = remember { FocusRequester() }
    val window = LocalWindowInfo.current
    LaunchedEffect(Unit) {
        // The window has only just been allowed to have it.
        snapshotFlow { window.isWindowFocused }.first { it }
        focus.requestFocus()
    }
    LaunchedEffect(reply.failures) {
        if (reply.failures > 0) draft.giveBack()
    }
    LaunchedEffect(text) {
        snapshotFlow { text.text.toString() }.drop(1).collect { act(IslandAction.Interacted) }
    }
    val hasFailed = reply.failures > 0
    val hint = if (hasFailed) {
        stringResource(R.string.ui_not_sent)
    } else {
        stringResource(R.string.ui_reply_to, message.latest.title)
    }
    Box(Modifier.fillMaxWidth().height(IslandGeometry.REPLY_ROW_DP.dp), contentAlignment = Alignment.TopCenter) {
        Row(
            Modifier
                .padding(horizontal = 14.dp)
                .revealed(0)
                .fillMaxWidth()
                .height(FieldHeight)
                .background(IslandTheme.look.field, CircleShape),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicTextField(
                state = text,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 16.dp, end = 8.dp)
                    .focusRequester(focus)
                    .semantics { contentDescription = hint },
                enabled = isCurrent,
                textStyle = FieldStyle,
                cursorBrush = SolidColor(IslandTheme.look.accent),
                lineLimits = TextFieldLineLimits.SingleLine,
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
                onKeyboardAction = { send() },
                decorator = { field ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (text.text.isEmpty()) {
                            Line(hint, BodyStyle.copy(color = if (hasFailed) IslandTheme.look.red else IslandTheme.look.secondary))
                        }
                        field()
                    }
                },
            )
            val isReady = text.text.isNotBlank()
            Box(Modifier.padding(end = 4.dp)) {
                RoundButton(
                    R.drawable.ic_ui_send,
                    R.string.ui_send,
                    when {
                        hasFailed -> IslandTheme.look.redFill
                        isReady -> IslandTheme.look.send
                        else -> IslandTheme.look.track
                    },
                    if (isReady) IslandTheme.look.onFill else IslandTheme.look.secondary,
                    enabled = isCurrent && isReady,
                    size = 30.dp,
                ) { send() }
            }
        }
    }
}
