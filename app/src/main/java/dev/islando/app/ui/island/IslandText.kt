package dev.islando.app.ui.island

import androidx.compose.foundation.Image
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import dev.islando.app.ui.theme.IslandTheme

internal val TitleStyle get() = IslandTheme.look.title
internal val BodyStyle get() = IslandTheme.look.body
internal val EventStyle get() = IslandTheme.look.event
internal val TimeStyle get() = IslandTheme.look.caption

private const val SCROLL_DELAY_MS = 1_500

@Composable
internal fun Line(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
    /** A text that does not fit passes by instead of being cut off. */
    isScrolling: Boolean = false,
) {
    if (isScrolling) {
        BasicText(
            text,
            modifier.basicMarquee(initialDelayMillis = SCROLL_DELAY_MS, repeatDelayMillis = SCROLL_DELAY_MS),
            style,
            softWrap = false,
            maxLines = 1,
        )
    } else {
        BasicText(text, modifier, style, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun Glyph(
    icon: Int,
    size: Dp,
    tint: Color,
    modifier: Modifier = Modifier,
    description: String? = null,
) {
    Image(
        painter = painterResource(IslandTheme.look.icon(icon)),
        contentDescription = description,
        modifier = modifier.size(size),
        colorFilter = ColorFilter.tint(tint),
    )
}
