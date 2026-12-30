package dev.islando.app.service

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.os.Build

/** Sends an activity intent on the strength of our visible window. Call while the island is shown. */
internal fun PendingIntent.sendFromIsland(context: Context) {
    val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE
    } else {
        @Suppress("DEPRECATION")
        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
    }
    val options = ActivityOptions.makeBasic()
        .setPendingIntentBackgroundActivityStartMode(mode)
        .toBundle()
    try {
        send(context, 0, null, null, null, null, options)
    } catch (_: PendingIntent.CanceledException) {
        // The owner withdrew it; there is nothing left to open.
    }
}
