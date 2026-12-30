package dev.islando.app.ui.family

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.islando.app.R

/** The look shared by the author's apps, with Islando's steel. See DESIGN.md. */
@Immutable
internal data class FamilyColors(
    val isDark: Boolean,
    val background: Color,
    val card: Color,
    val raised: Color,
    val track: Color,
    val text: Color,
    val textMuted: Color,
    val line: Color,
    val icon: Color,
    val success: Color,
    val warning: Color,
    val danger: Color,
) {
    // The same in both themes.
    val backdrop = Color(0xFF0B0B0A)
    val buttonTop = Color(0xFF7A6252)
    val buttonBottom = Color(0xFF665042)
    val onButton = Color(0xFFF6EFE8)

    /** Over the pattern, which is dark in both themes. */
    val onStage = Color(0xFFF3F1EB)

    /** Light that runs through the pattern when something worked. */
    val glow = listOf(Color(0xFF8FBF9F), Color(0xFF4C8A68))

    /** Quiet colours to choose from. */
    val choices = listOf(
        Color(0xFF546A7B), Color(0xFF1F3B5C), Color(0xFF0D1F2D),
        Color(0xFF2F6B4A), Color(0xFF7A6252), Color(0xFF7A2F35),
        Color(0xFF54406B), Color(0xFF4C4B4C), Color(0xFFE8DDCB),
    )

    /** Front to back. */
    val pattern = listOf(
        Color(0xFF546A7B), Color(0xFF384C5C), Color(0xFF0D1F2D),
        Color(0xFF4C4B4C), Color(0xFF615348), Color(0xFF38322D),
    )
}

internal val FamilyDark = FamilyColors(
    isDark = true,
    background = Color(0xFF0B0B0A),
    card = Color(0xFF161615),
    raised = Color(0xFF242422),
    track = Color(0xFF131312),
    text = Color(0xFFF3F1EB),
    textMuted = Color(0xFF9A9790),
    line = Color(0xFFF3F1EB).copy(alpha = 0.08f),
    icon = Color(0xFFA9BCCB),
    success = Color(0xFF8FBF9F),
    warning = Color(0xFFE0B56E),
    danger = Color(0xFFE08A80),
)

internal val FamilyLight = FamilyColors(
    isDark = false,
    background = Color(0xFFF6F4EF),
    card = Color.White,
    raised = Color.White,
    track = Color(0xFFE9E6DF),
    text = Color(0xFF171614),
    textMuted = Color(0xFF6B6760),
    line = Color(0xFF171614).copy(alpha = 0.10f),
    icon = Color(0xFF546A7B),
    success = Color(0xFF2F6B4A),
    warning = Color(0xFF7D5A14),
    danger = Color(0xFFA33A32),
)

internal val Commissioner = FontFamily(
    Font(R.font.commissioner_regular, FontWeight.Normal),
    Font(R.font.commissioner_medium, FontWeight.Medium),
    Font(R.font.commissioner_semibold, FontWeight.SemiBold),
)

internal object FamilyType {
    private fun style(size: Int, line: Int, weight: FontWeight, tracking: Double = 0.0) = TextStyle(
        fontFamily = Commissioner,
        fontSize = size.sp,
        lineHeight = line.sp,
        fontWeight = weight,
        letterSpacing = tracking.em,
    )

    /** Breaks into lines of similar length. */
    val title = style(28, 32, FontWeight.Medium, -0.028).copy(lineBreak = LineBreak.Heading)
    val heading = style(17, 23, FontWeight.Medium)
    val label = style(16, 22, FontWeight.Medium)
    val button = style(16, 22, FontWeight.SemiBold)
    val body = style(16, 24, FontWeight.Normal)
    val small = style(14, 19, FontWeight.Normal)
    val numbers = small.copy(fontFeatureSettings = "tnum")
}

internal object FamilySpace {
    val tileGap = 8.dp
    val control = 12.dp
    val inside = 20.dp
    val screen = 20.dp
    val section = 22.dp
}

internal object FamilyRadius {
    val tile = 22.dp
    val pattern = 72.dp
}

internal object FamilyMotion {
    /** Quick start, long soft landing, no overshoot. */
    private val easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    const val PRESS = 90
    const val RELEASE = 200
    const val SWITCH = 280
    const val SELECT = 340
    const val EXPAND = 380
    const val FADE_OUT = 120
    const val FADE_IN = 220
    const val FADE_IN_DELAY = 150
    fun <T> spec(ms: Int, delayMs: Int = 0) = tween<T>(ms, delayMs, easing)

    /**
     * For everything that opens and closes, together with the waves and the island: as fast as the island, without
     * overshoot, and when it is turned back halfway it keeps its speed. [threshold] is a step nobody sees.
     */
    fun <T> flow(threshold: T) = spring(Spring.DampingRatioNoBouncy, 210f, threshold)
}

private val LocalFamilyColors = staticCompositionLocalOf { FamilyDark }

internal object Family {
    val colors: FamilyColors
        @Composable get() = LocalFamilyColors.current
}

@Composable
internal fun FamilyTheme(isDark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val c = if (isDark) FamilyDark else FamilyLight
    val base = if (isDark) darkColorScheme() else lightColorScheme()
    val scheme = base.copy(
        primary = c.text,
        onPrimary = c.background,
        background = c.background,
        onBackground = c.text,
        surface = c.background,
        onSurface = c.text,
        onSurfaceVariant = c.textMuted,
        outline = c.textMuted,
        outlineVariant = c.line,
    )
    CompositionLocalProvider(LocalFamilyColors provides c) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
