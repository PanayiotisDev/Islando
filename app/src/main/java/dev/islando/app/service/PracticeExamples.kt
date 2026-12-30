package dev.islando.app.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.createBitmap
import dev.islando.app.R
import dev.islando.app.core.CallSnapshot
import dev.islando.app.core.IslandImage
import dev.islando.app.core.MediaSnapshot
import dev.islando.app.core.PracticeSamples
import dev.islando.app.core.TimerSnapshot

/** No app has this name, so none is ever hidden or opened because of an example. */
private const val NOBODY = "practice"
private const val STEEL = 0xFFA9BCCB.toInt()

internal fun practiceSamples(context: Context) = PracticeSamples(
    song = MediaSnapshot(
        sessionId = NOBODY,
        packageName = NOBODY,
        title = context.getString(R.string.ui_sample_song),
        artist = context.getString(R.string.ui_sample_artist),
        art = IslandImage(NOBODY, sampleArt().asImageBitmap()),
        durationMs = 192_000,
        canSkipPrevious = true,
        canSkipNext = true,
        accentArgb = STEEL,
    ),
    timer = TimerSnapshot(key = "0|$NOBODY|timer", totalMs = 25 * 60_000L, canToggle = true, canCancel = true),
    call = CallSnapshot(key = "0|$NOBODY|call", name = context.getString(R.string.ui_sample_caller), isIncoming = true),
)

/** The waves of the app, as the cover of the example song. */
private fun sampleArt(): Bitmap {
    val size = 192
    val bitmap = createBitmap(size, size)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val rings = listOf(0xFF38322D, 0xFF615348, 0xFF4C4B4C, 0xFF0D1F2D, 0xFF384C5C, 0xFF546A7B)
    rings.forEachIndexed { i, color ->
        paint.color = color.toInt()
        if (i == 0) canvas.drawPaint(paint) else canvas.drawCircle(size / 2f, 0f, size * (1.12f - i * 0.17f), paint)
    }
    return bitmap
}
