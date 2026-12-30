package dev.islando.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChosenActivityTest {
    private val chosen = setOf("run.app")
    private val workout = PostedNotification("k", "run.app", "Running", "2.31 km", "workout", isOngoing = true)

    @Test fun `only a lasting notification of a chosen app`() {
        assertTrue(workout.isChosenActivity(chosen))
        assertTrue(workout.copy(category = null).isChosenActivity(chosen))
        assertTrue(workout.copy(category = "service").isChosenActivity(chosen))
        assertTrue(workout.copy(isSilent = true, isBlockedByDnd = true).isChosenActivity(chosen))
        assertTrue(workout.copy(title = null).isChosenActivity(chosen))
        assertFalse(workout.isChosenActivity(emptySet()))
        assertFalse(workout.copy(isOngoing = false).isChosenActivity(chosen))
    }

    @Test fun `not what has its own content, no text or no icon in the status bar`() {
        assertFalse(workout.copy(category = "call").isChosenActivity(chosen))
        assertFalse(workout.copy(category = "transport").isChosenActivity(chosen))
        assertFalse(workout.copy(isGroupSummary = true).isChosenActivity(chosen))
        assertFalse(workout.copy(isHidden = true).isChosenActivity(chosen))
        assertFalse(workout.copy(title = " ", body = null).isChosenActivity(chosen))
    }

    @Test fun `finds the value for the pill`() {
        fun value(title: String, text: String = "") = shortValue(title, text, 9)
        assertEquals("2.31 km", value("Running", "2.31 km · 14:05"))
        assertEquals("8 min", value("Arriving in 8 min", "Your driver is on the way"))
        assertEquals("64%", value("Charging", "64% · 11 kW · 25 min left"))
        assertEquals("2–1", value("Arsenal 2–1 Chelsea", "Second half"))
        assertEquals("14:30", value("Parking", "Until 14:30"))
        assertEquals("1:04:26", value("Walk", "1:04:26"))
        assertEquals("350 m", value("Turn left in 350 m"))
    }

    @Test fun `finds nothing in names, dates, numbers and speeds`() {
        fun value(text: String) = shortValue("", text, 9)
        for (text in listOf(
            "Your order is being prepared", "Order 48213", "Room 5 menu", "2026-12-27", "27.12.2026", "+357 99-123456",
            "12 km/h", "192.168.1.10", "", "Bus 14 mins",
        )) assertEquals(text, "", value(text))
        assertEquals("", shortValue("", "1234.56 kWh", 9))
    }
}
