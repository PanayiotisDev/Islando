package dev.islando.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationGateTest {
    private val own = "dev.islando.app"
    private val allowed = setOf("chat.app")
    private val gate = NotificationGate(own)

    private fun posted(
        key: String = "k1",
        packageName: String = "chat.app",
        title: String? = "Alex",
        body: String? = "Hello",
        category: String? = "msg",
    ) = PostedNotification(key, packageName, title, body, category)

    @Test fun `accepts an ordinary allowlisted notification`() {
        assertTrue(gate.accept(posted(), allowed))
        assertTrue(gate.accept(posted("k2", category = null), allowed))
        assertTrue(gate.accept(posted("k3", body = null), allowed))
    }

    @Test fun `requires the allowlist`() {
        assertFalse(gate.accept(posted(), emptySet()))
        assertFalse(gate.accept(posted(packageName = "other.app"), allowed))
    }

    @Test fun `never accepts our own even if allowlisted`() {
        assertFalse(gate.accept(posted(packageName = own), allowed + own))
    }

    @Test fun `rejects noise`() {
        val noise = listOf(
            posted().copy(isOngoing = true), posted().copy(isGroupSummary = true),
            posted().copy(isSilent = true), posted().copy(isOwnMessage = true), posted().copy(isBlockedByDnd = true),
            posted(title = null), posted(title = ""), posted(title = "  "),
            // Values of Notification.CATEGORY_TRANSPORT, _PROGRESS, _SERVICE and _SYSTEM.
            posted(category = "transport"), posted(category = "progress"),
            posted(category = "service"), posted(category = "sys"),
        )
        noise.forEach { assertFalse("$it", gate.accept(it, allowed)) }
    }

    @Test fun `unchanged repeat is skipped and changed text is accepted`() {
        assertTrue(gate.accept(posted(), allowed))
        assertFalse(gate.accept(posted(), allowed))
        assertTrue(gate.accept(posted(body = "More"), allowed))
        assertFalse(gate.accept(posted(body = "More"), allowed))
        assertTrue(gate.accept(posted(title = "Sam", body = "More"), allowed))
        assertTrue("another key is another notification", gate.accept(posted("k2"), allowed))
    }

    @Test fun `title and body are compared separately`() {
        assertTrue(gate.accept(posted(title = "ab", body = "c"), allowed))
        assertTrue(gate.accept(posted(title = "a", body = "bc"), allowed))
    }

    @Test fun `removal forgets only that key`() {
        gate.accept(posted("k1"), allowed)
        gate.accept(posted("k2"), allowed)
        gate.onRemoved("k1")
        gate.onRemoved("unknown")
        assertTrue(gate.accept(posted("k1"), allowed))
        assertFalse(gate.accept(posted("k2"), allowed))
    }

    @Test fun `rejected notifications are not remembered`() {
        assertFalse(gate.accept(posted(), emptySet()))
        assertFalse(gate.accept(posted().copy(isBlockedByDnd = true), allowed))
        assertTrue(gate.accept(posted(), allowed))
    }

    @Test fun `memory is bounded and keeps the newest`() {
        val small = NotificationGate(own, maxRemembered = 4)
        (1..10).forEach { assertTrue(small.accept(posted("k$it"), allowed)) }
        (7..10).forEach { assertFalse("k$it remembered", small.accept(posted("k$it"), allowed)) }
        assertTrue("k1 forgotten", small.accept(posted("k1"), allowed))
    }

    @Test fun `memory does not grow in a long run`() {
        val small = NotificationGate(own, maxRemembered = 8)
        repeat(10_000) { small.accept(posted("k$it"), allowed) }
        val forgotten = (0 until 9_992).count { small.accept(posted("k$it"), allowed) }
        assertEquals(9_992, forgotten)
    }
}
