package dev.islando.app.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TorchTest {
    @Test fun `one name is enough to know the light`() {
        assertTrue(isTorch("Torch", null, null))
        assertTrue(isTorch("On", "FLASHLIGHT_CHANNEL", null))
        assertTrue(isTorch(null, null, "stat_sys_flashlight"))
        assertTrue(isTorch("Φακός"))
    }

    @Test fun `other notices of the system are not the light`() {
        assertFalse(isTorch("Mobile Hotspot", "hotspot", "stat_sys_tether"))
        assertFalse(isTorch("Flash notification", null, ""))
        assertFalse(isTorch(null, null))
    }
}
