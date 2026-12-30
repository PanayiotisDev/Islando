package dev.islando.app.ui.island

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import dev.islando.app.R
import dev.islando.app.core.NotificationSnapshot
import dev.islando.app.ui.theme.IslandTheme

private val MessageStyle get() = BodyStyle.copy(color = IslandTheme.look.message)

/** Its text is read out by the touch area on top of it. */
@Composable
internal fun BannerContent(
    notification: NotificationSnapshot,
    isNew: Boolean = true,
    hasLongBody: Boolean = notification.hasLongBody,
) {
    Row(
        Modifier.fillMaxSize().padding(start = 16.dp, end = 20.dp).clearAndSetSemantics {},
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        notification.icon?.bitmap?.let {
            Image(it, null, Modifier.ridesOnStart().revealed(0).size(40.dp), filterQuality = FilterQuality.Medium)
        }
        val hasBody = notification.body.isNotEmpty()
        // Two lines or more would reach up to the camera if they were centred.
        val position = if (hasBody) {
            Modifier.align(Alignment.Top).padding(top = 23.dp)
        } else {
            Modifier
        }
        Column(position.weight(1f).ridesOnStart().revealed(1)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Line(notification.title, TitleStyle, Modifier.weight(1f).alignByBaseline())
                if (isNew) Line(stringResource(R.string.ui_now), TimeStyle, Modifier.alignByBaseline())
            }
            if (hasBody) {
                Line(
                    notification.body,
                    MessageStyle,
                    maxLines = if (hasLongBody) 2 else 1,
                )
            }
        }
    }
}
