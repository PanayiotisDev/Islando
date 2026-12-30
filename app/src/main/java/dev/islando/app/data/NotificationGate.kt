package dev.islando.app.data

import android.app.Notification

data class PostedNotification(
    val key: String,
    val packageName: String,
    val title: String?,
    val body: String?,
    val category: String?,
    val isOngoing: Boolean = false,
    val isGroupSummary: Boolean = false,
    val isSilent: Boolean = false,
    val isBlockedByDnd: Boolean = false,
    /** Without an icon in the status bar, as "Checking for messages". */
    val isHidden: Boolean = false,
    /** After a reply, apps post the conversation again with the answer at its end. */
    val isOwnMessage: Boolean = false,
)

/** Decides which notifications are worth a peek. Keeps hashes only, never the text. */
class NotificationGate(private val ownPackage: String, private val maxRemembered: Int = 64) {

    private val accepted = object : LinkedHashMap<String, Long>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>) =
            size > maxRemembered
    }

    /** Applies the filter rules and remembers what was accepted. */
    fun accept(posted: PostedNotification, allowlist: Set<String>): Boolean {
        if (posted.isNoise(allowlist)) return false
        val content = posted.contentHash()
        return accepted.put(posted.key, content) != content
    }

    /** Forgets [key], so that a new notification reusing it peeks again. */
    fun onRemoved(key: String) {
        accepted.remove(key)
    }

    private fun PostedNotification.isNoise(allowlist: Set<String>) =
        packageName == ownPackage ||
            packageName !in allowlist ||
            isOngoing || isGroupSummary || isSilent || isBlockedByDnd || isOwnMessage ||
            category in NOISY_CATEGORIES ||
            title.isNullOrBlank()

    private fun PostedNotification.contentHash(): Long =
        (title.hashCode().toLong() shl 32) or (body.orEmpty().hashCode().toLong() and 0xFFFF_FFFFL)

    private companion object {
        val NOISY_CATEGORIES = setOf(
            Notification.CATEGORY_TRANSPORT,
            Notification.CATEGORY_PROGRESS,
            Notification.CATEGORY_SERVICE,
            Notification.CATEGORY_SYSTEM,
        )
    }
}
