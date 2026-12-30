package dev.islando.app.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import dev.islando.app.R
import dev.islando.app.ui.family.Family
import dev.islando.app.ui.family.FamilyColors
import dev.islando.app.ui.family.FamilyType
import dev.islando.app.ui.theme.IslandTheme

/** The upper part of a phone in daily use, with the island on it. */
internal enum class GuidePicture { ROUTE, ROUTE_PLAYER, RECIPE, FILM, HOME, CALL }

/** Units of the drawing: the phone is this wide and stands in the middle of the picture. */
private const val PHONE = 200f
private const val MIDDLE = PHONE / 2

@Composable
internal fun Picture(picture: GuidePicture, modifier: Modifier) {
    val colors = Family.colors
    val measurer = rememberTextMeasurer()
    val song = stringResource(R.string.ui_guide_song)
    val caller = stringResource(R.string.ui_sample_caller)
    Canvas(modifier) {
        val unit = maxOf(size.width / 320f, size.height / 210f).coerceAtMost(size.width / 230f)
        val height = size.height / unit
        withTransform({
            translate(size.width / 2 - MIDDLE * unit, 0f)
            scale(unit, unit, Offset.Zero)
        }) {
            val body = Path().apply {
                addRoundRect(RoundRect(0f, 0f, PHONE, height + 60f, CornerRadius(26f)))
            }
            clipPath(body) {
                with(Sketch(this, colors, measurer)) {
                    when (picture) {
                        GuidePicture.ROUTE -> route(height).also { songPill() }
                        GuidePicture.ROUTE_PLAYER -> route(height).also { player(song) }
                        GuidePicture.RECIPE -> recipe(height).also { timerAndSong() }
                        GuidePicture.FILM -> film(height).also { box(MIDDLE - 11, 9f, 22f, 22f, 11f, Color.Black) }
                        GuidePicture.HOME -> home(height).also { songPill() }
                        GuidePicture.CALL -> page(height).also { call(caller) }
                    }
                }
            }
        }
    }
}

private class Sketch(private val scope: DrawScope, private val c: FamilyColors, private val measurer: TextMeasurer) {
    private val screen = lerp(c.pattern[3], c.backdrop, 0.55f)
    private val part = lerp(c.pattern[3], c.backdrop, 0.15f)
    private val look = IslandTheme.look

    fun box(x: Float, y: Float, width: Float, height: Float, radius: Float, color: Color) =
        scope.drawRoundRect(color, Offset(x, y), Size(width, height), CornerRadius(radius))

    private fun dot(x: Float, y: Float, radius: Float, color: Color) = scope.drawCircle(color, radius, Offset(x, y))

    private fun line(color: Color, width: Float, vararg points: Float) {
        val path = Path().apply {
            moveTo(points[0], points[1])
            for (i in 2 until points.size step 2) lineTo(points[i], points[i + 1])
        }
        scope.drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }

    private fun shape(color: Color, vararg points: Float) {
        val path = Path().apply {
            moveTo(points[0], points[1])
            for (i in 2 until points.size step 2) lineTo(points[i], points[i + 1])
            close()
        }
        scope.drawPath(path, color)
    }

    /** [size] is in units of the drawing, whatever size the user chose for text. */
    private fun word(text: String, x: Float, centerY: Float, size: Float, color: Color) = with(scope) {
        val style = FamilyType.numbers.copy(
            fontSize = (size / density / fontScale).sp,
            lineHeight = (size * 1.3f / density / fontScale).sp,
            fontWeight = FontWeight.SemiBold,
            color = color,
        )
        val layout = measurer.measure(text, style, maxLines = 1)
        drawText(layout, topLeft = Offset(x, centerY - layout.size.height / 2f))
    }

    private fun lines(from: Float, to: Float) {
        val widths = floatArrayOf(150f, 164f, 120f, 158f, 140f, 164f, 96f)
        var y = from
        var i = 0
        while (y < to) {
            box(18f, y, widths[i++ % widths.size], 7f, 3.5f, part)
            y += 17f
        }
    }

    fun route(height: Float) {
        box(0f, 0f, PHONE, height, 0f, screen)
        line(part, 15f, -10f, 126f, 80f, 98f, 128f, 172f, 210f, 118f)
        line(part, 15f, 48f, 40f, 48f, height + 20f)
        line(part, 15f, 128f, 172f, 150f, height + 20f)
        line(lerp(c.pattern[0], c.icon.takeIf { c.isDark } ?: c.pattern[0], 0.4f), 7f, 30f, height + 20f, 80f, 98f, 146f, 60f)
        dot(66f, 136f, 9f, c.backdrop.copy(alpha = 0.4f))
        dot(66f, 136f, 7f, c.onStage)
    }

    fun recipe(height: Float) {
        box(0f, 0f, PHONE, height, 0f, screen)
        box(18f, 48f, 164f, 64f, 12f, c.pattern[4])
        scope.drawOval(c.pattern[5], Offset(56f, 66f), Size(88f, 34f))
        scope.drawOval(lerp(c.pattern[4], c.onButton, 0.5f), Offset(66f, 69f), Size(68f, 22f))
        lines(128f, height)
    }

    fun film(height: Float) {
        box(0f, 0f, PHONE, height, 0f, c.backdrop)
        box(0f, 42f, PHONE, 112f, 0f, c.pattern[1])
        dot(162f, 70f, 12f, lerp(c.pattern[0], c.onStage, 0.5f))
        shape(c.pattern[2], 0f, 154f, 58f, 96f, 98f, 136f, 128f, 110f, 200f, 154f)
        box(14f, 170f, 172f, 4f, 2f, part)
        box(14f, 170f, 70f, 4f, 2f, c.onStage)
    }

    fun home(height: Float) {
        box(0f, 0f, PHONE, height, 0f, screen)
        box(18f, 50f, 164f, 58f, 14f, part)
        for (row in 0..2) for (column in 0..3) box(18f + column * 43.5f, 122f + row * 46f, 34f, 34f, 10f, part)
    }

    fun page(height: Float) {
        box(0f, 0f, PHONE, height, 0f, screen)
        lines(68f, height)
    }

    fun songPill() {
        box(MIDDLE - 46, 9f, 92f, 22f, 11f, look.fill)
        box(MIDDLE - 42, 12f, 16f, 16f, 5f, c.pattern[4])
        for ((i, h) in floatArrayOf(5f, 9f, 12f, 7f).withIndex()) {
            box(MIDDLE + 25 + i * 3.5f, 20 - h / 2, 2f, h, 1f, c.pattern[0])
        }
    }

    fun timerAndSong() {
        val left = MIDDLE - 57
        box(left, 9f, 92f, 22f, 11f, look.fill)
        scope.drawCircle(look.time, 5.5f, Offset(left + 13, 20f), style = Stroke(1.6f))
        word("8:20", left + 62, 20f, 10f, look.time)
        dot(left + 107, 20f, 11f, look.fill)
        box(left + 99, 12f, 16f, 16f, 5f, c.pattern[4])
    }

    fun player(song: String) {
        box(12f, 9f, 176f, 78f, 20f, look.fill)
        box(23f, 19f, 26f, 26f, 6f, c.pattern[4])
        word(song, 57f, 32f, 11f, look.primary)
        box(23f, 55f, 154f, 3f, 1.5f, look.track)
        box(23f, 55f, 60f, 3f, 1.5f, look.progress)
        for (x in floatArrayOf(66f, 57f)) shape(look.primary, x + 9, 66f, x, 72f, x + 9, 78f)
        for (x in floatArrayOf(96f, 102f)) box(x, 66f, 3f, 12f, 0.5f, look.primary)
        for (x in floatArrayOf(125f, 134f)) shape(look.primary, x, 66f, x + 9, 72f, x, 78f)
    }

    fun call(name: String) {
        box(12f, 9f, 176f, 44f, 22f, look.fill)
        dot(34f, 31f, 11f, look.disabled)
        word(name, 52f, 31f, 11f, look.primary)
        dot(136f, 31f, 11f, look.red)
        dot(166f, 31f, 11f, look.green)
    }
}
