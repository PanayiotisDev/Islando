package dev.islando.app.data

import android.app.Notification

/**
 * Whether a lasting notification without any sign of a live activity is shown, because the user chose
 * its app. Calls and players have their own content.
 */
internal fun PostedNotification.isChosenActivity(chosen: Set<String>): Boolean =
    packageName in chosen && isOngoing && !isGroupSummary && !isHidden &&
        category != Notification.CATEGORY_CALL && category != Notification.CATEGORY_TRANSPORT &&
        !(title.isNullOrBlank() && body.isNullOrBlank())

private const val NUMBER = """\d{1,4}(?:[.,]\d{1,2})?"""

/** In this order: what is left or done says more than the time of day. */
private val SHORT_VALUES = listOf(
    Regex("""\d{1,3} ?%"""),
    Regex("""(?<![\d.,:])$NUMBER ?(?:km|mi|m|min|kWh|kcal)(?![\p{L}\d/])"""),
    Regex("""(?<![\d:.,-])\d{1,2}:\d{2}(?::\d{2})?(?![\d:])"""),
    Regex("""(?<![\d:.,–-])\d{1,3} ?[–-] ?\d{1,3}(?![\d:.,–-])"""),
)

/** The few characters for the pill that such a notification does not name itself: "8 min", "64%", "2–1". */
internal fun shortValue(title: String, text: String, maxLength: Int): String =
    SHORT_VALUES.firstNotNullOfOrNull { value ->
        (value.findAll(title) + value.findAll(text)).map { it.value }.firstOrNull { it.length <= maxLength }
    }.orEmpty()
