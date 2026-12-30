package dev.islando.app.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import dev.islando.app.R
import dev.islando.app.core.IslandSettings
import dev.islando.app.ui.family.Commissioner
import dev.islando.app.ui.family.FamilyDark
import dev.islando.app.ui.family.FamilyLight

/** Paint, font and icons of the island. Sizes, places and motion are the same in every look. */
internal data class IslandLook(
    /** The island itself. */
    val fill: Color,
    /** Keeps the island apart from something of its colour behind it. Null: black does without. */
    val rim: Color?,
    val primary: Color,
    val secondary: Color,
    val disabled: Color,
    val track: Color,
    val raised: Color,
    val field: Color,
    val art: Color,
    val message: Color,
    /** The played part of a song. */
    val progress: Color,
    val green: Color,
    val red: Color,
    /** Behind an [onFill] glyph. */
    val greenFill: Color,
    val redFill: Color,
    val onFill: Color,
    /** Timer and stopwatch. */
    val time: Color,
    val doNotDisturb: Color,
    val accent: Color,
    val send: Color,
    /** Null: the sound bars take their colour from the album art. */
    val soundBars: Color?,
    /** Thickness of rings and bars. */
    val lineShare: Float,
    private val font: FontFamily?,
    private val isTight: Boolean,
    /** For a font whose letters sit low in their line. */
    private val textLift: BaselineShift? = null,
    private val icons: Map<Int, Int> = emptyMap(),
) {
    val hasLineIcons = icons.isNotEmpty()

    fun icon(id: Int) = icons[id] ?: id

    /** Of the finger that shows a gesture. A black one on a light island would look like the camera. */
    val finger: Color get() = if (isLight(fill)) accent else primary

    /** [accent] was taken from the album art, for a black island. */
    fun soundBars(accent: Color?) = soundBars ?: accent?.let(::readable) ?: primary

    /** The same look on an island of another colour. */
    private fun on(fill: Color): IslandLook {
        val pure = if (isLight(fill)) Color.Black else Color.White
        val text = if (contrast(primary, fill) >= TEXT) primary else pure
        val look = copy(
            fill = fill,
            rim = lerp(fill, text, RIM).takeIf { fill.luminance() > DARK },
            primary = text,
        )
        return look.copy(
            secondary = lerp(text, fill, 0.26f),
            disabled = lerp(text, fill, 0.62f),
            track = lerp(fill, text, 0.24f),
            raised = lerp(fill, text, 0.16f),
            field = lerp(fill, text, 0.09f),
            art = lerp(fill, text, 0.16f),
            message = lerp(text, fill, 0.1f),
            progress = lerp(text, fill, 0.12f),
            green = look.readable(green),
            red = look.readable(red),
            greenFill = look.apart(greenFill),
            redFill = look.apart(redFill),
            time = look.readable(time),
            doNotDisturb = look.readable(doNotDisturb),
            accent = look.readable(accent),
            send = look.apart(send),
            soundBars = soundBars?.let(look::readable),
        )
    }

    /** [color], or as much of the text colour in it as it takes to be seen on the island. */
    private fun readable(color: Color): Color {
        if (fill == Color.Black) return color
        return steps(color, primary).firstOrNull { contrast(it, fill) >= READABLE } ?: primary
    }

    /** [color] for a button, darker or lighter if it would disappear on the island. */
    private fun apart(color: Color): Color {
        val options = steps(color, Color.Black) + steps(color, Color.White)
        return options.firstOrNull { contrast(it, fill) >= APART && contrast(it, onFill) >= GLYPH } ?: color
    }

    /** Centres the letters in their line, so that text lines up with the glyphs next to it. */
    private val centred = TextStyle(
        fontFamily = font,
        baselineShift = textLift,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = LineHeightStyle(
            alignment = LineHeightStyle.Alignment.Center,
            trim = LineHeightStyle.Trim.None,
        ),
    )
    val title = centred.copy(
        color = primary,
        fontSize = 15.sp,
        lineHeight = 19.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = if (isTight) (-0.2).sp else TextUnit.Unspecified,
    )
    val body = centred.copy(
        color = secondary,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Normal,
        letterSpacing = if (isTight) (-0.1).sp else TextUnit.Unspecified,
    )
    val event = centred.copy(
        color = primary,
        fontSize = 14.5.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.SemiBold,
        fontFeatureSettings = "tnum",
    )
    val caption = centred.copy(
        color = secondary,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
        fontFeatureSettings = "tnum",
    )

    companion object {
        private const val RIM = 0.16f
        private const val DARK = 0.015f
        private const val TEXT = 4.5f
        private const val READABLE = 3f
        private const val APART = 1.4f
        private const val GLYPH = 2.2f

        private fun steps(from: Color, to: Color) = (0..10).asSequence().map { lerp(from, to, it / 10f) }

        /** Dark text can be read better on it than white text. */
        private fun isLight(fill: Color) = contrast(Color.Black, fill) > contrast(Color.White, fill)

        internal fun contrast(a: Color, b: Color): Float {
            val (dark, light) = listOf(a.luminance(), b.luminance()).sorted()
            return (light + 0.05f) / (dark + 0.05f)
        }

        /** [color] is what the user chose; without it the island is black in dark mode and white in light mode. */
        fun of(usesAppLook: Boolean, isDark: Boolean, color: Color? = null): IslandLook {
            val fill = color ?: if (isDark) Color.Black else Color.White
            val onDark = if (usesAppLook) App else Plain
            val onLight = if (usesAppLook) AppLight else PlainLight
            val look = if (isLight(fill)) onLight else onDark
            return if (fill == look.fill) look else look.on(fill)
        }

        /** Bright colours, filled icons. The default. */
        val Plain = IslandLook(
            fill = Color.Black,
            rim = null,
            primary = Color.White,
            secondary = Color(0xFF8E8E93),
            disabled = Color(0xFF48484A),
            track = Color(0xFF3A3A3C),
            raised = Color(0xFF3A3A3C),
            field = Color(0xFF1F1F21),
            art = Color(0xFF2C2C2E),
            message = Color(0xFFE5E5EA),
            progress = Color(0xFFAEAEB2),
            green = Color(0xFF30D158),
            red = Color(0xFFFF453A),
            greenFill = Color(0xFF30D158),
            redFill = Color(0xFFFF453A),
            onFill = Color.White,
            time = Color(0xFFFF9F0A),
            doNotDisturb = Color(0xFF7D7AFF),
            accent = Color(0xFF0A84FF),
            send = Color(0xFF0A84FF),
            soundBars = null,
            lineShare = 1f,
            font = null,
            isTight = true,
        )

        /** On white; the darker ones where they are text. */
        private val PlainLight = Plain.copy(
            fill = Color.White,
            rim = Color(0xFFD9D9DE),
            primary = Color.Black,
            secondary = Color(0xFF6C6C70),
            disabled = Color(0xFFC7C7CC),
            track = Color(0xFFD9D9DE),
            raised = Color(0xFFE5E5EA),
            field = Color(0xFFF2F2F7),
            art = Color(0xFFE5E5EA),
            message = Color(0xFF2C2C2E),
            progress = Color(0xFF6C6C70),
            green = Color(0xFF248A3D),
            red = Color(0xFFD70015),
            greenFill = Color(0xFF34C759),
            redFill = Color(0xFFFF3B30),
            time = Color(0xFFC93400),
            doNotDisturb = Color(0xFF5856D6),
            accent = Color(0xFF007AFF),
            send = Color(0xFF007AFF),
        )

        /** Like the app's own screens: ivory, steel, thin lines. */
        val App = with(FamilyDark) {
            IslandLook(
                fill = Color.Black,
                rim = null,
                primary = text,
                secondary = textMuted,
                disabled = Color(0xFF4A4845),
                track = Color(0xFF353431),
                raised = raised,
                field = card,
                art = raised,
                message = Color(0xFFD9D6CF),
                progress = text,
                green = success,
                red = danger,
                greenFill = FamilyLight.success,
                redFill = FamilyLight.danger,
                onFill = text,
                time = icon,
                doNotDisturb = icon,
                accent = icon,
                send = buttonTop,
                soundBars = icon,
                lineShare = 0.7f,
                font = Commissioner,
                isTight = false,
                textLift = BaselineShift(0.11f),
                icons = mapOf(
                    R.drawable.ic_ui_bell to R.drawable.ic_line_bell,
                    R.drawable.ic_ui_bell_off to R.drawable.ic_line_bell_off,
                    R.drawable.ic_ui_close to R.drawable.ic_line_close,
                    R.drawable.ic_ui_hang_up to R.drawable.ic_line_hang_up,
                    R.drawable.ic_ui_headphones to R.drawable.ic_line_headphones,
                    R.drawable.ic_ui_link to R.drawable.ic_line_link,
                    R.drawable.ic_ui_moon to R.drawable.ic_line_moon,
                    R.drawable.ic_ui_music to R.drawable.ic_line_music,
                    R.drawable.ic_ui_next to R.drawable.ic_line_next,
                    R.drawable.ic_ui_pause to R.drawable.ic_line_pause,
                    R.drawable.ic_ui_person to R.drawable.ic_line_person,
                    R.drawable.ic_ui_phone to R.drawable.ic_line_phone,
                    R.drawable.ic_ui_play to R.drawable.ic_line_play,
                    R.drawable.ic_ui_previous to R.drawable.ic_line_previous,
                    R.drawable.ic_ui_reply to R.drawable.ic_line_reply,
                    R.drawable.ic_ui_send to R.drawable.ic_line_send,
                    R.drawable.ic_ui_speaker to R.drawable.ic_line_speaker,
                    R.drawable.ic_ui_stop to R.drawable.ic_line_stop,
                    R.drawable.ic_ui_stopwatch to R.drawable.ic_line_stopwatch,
                    R.drawable.ic_ui_torch to R.drawable.ic_line_torch,
                    R.drawable.ic_ui_vibrate to R.drawable.ic_line_vibrate,
                    R.drawable.ic_ui_watch to R.drawable.ic_line_watch,
                ),
            )
        }

        private val AppLight = with(FamilyLight) {
            App.copy(
                fill = Color.White,
                rim = Color(0xFFD9D6CF),
                primary = text,
                secondary = textMuted,
                disabled = Color(0xFFC9C5BC),
                track = Color(0xFFDDD9D0),
                raised = track,
                field = background,
                art = track,
                message = Color(0xFF35332F),
                progress = text,
                green = success,
                red = danger,
                time = icon,
                doNotDisturb = icon,
                accent = icon,
                soundBars = icon,
            )
        }
    }
}

internal fun islandLook(settings: IslandSettings, isDark: Boolean) =
    IslandLook.of(settings.usesAppLook, isDark, settings.islandColor?.let { Color(it) })

/**
 * The look of the one island there is. Snapshot state: whatever reads it, also while drawing, follows
 * a change at once.
 */
internal object IslandTheme {
    var look by mutableStateOf(IslandLook.Plain)
}
