package dev.islando.app.data

import androidx.datastore.preferences.core.preferencesOf
import dev.islando.app.core.MotionStyle
import org.junit.Assert.assertEquals
import org.junit.Test

class MotionStyleTest {
    @Test fun `the original style is the default, also for an unknown one`() {
        assertEquals(MotionStyle.ORIGINAL, preferencesOf().motionStyle())
        assertEquals(MotionStyle.ORIGINAL, preferencesOf(MOTION_STYLE to "LATER").motionStyle())
    }

    @Test fun `every style is found again`() {
        for (style in MotionStyle.entries) {
            assertEquals(style, preferencesOf(MOTION_STYLE to style.name).motionStyle())
        }
    }
}
