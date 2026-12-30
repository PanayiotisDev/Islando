package dev.islando.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProblemReportTest {
    private val device = DeviceFacts("1.0.1", "Maker Model", "16", "BUILD.1")
    private val camera = PxRect(511f, 0f, 569f, 103f)

    @Test fun `never names the apps that were chosen`() {
        val settings = IslandSettings(peekAllowlist = setOf("com.secret.chat"), activityApps = setOf("com.secret.health"))
        val report = problemReport(device, settings, PermissionStatus(), IslandGeometry(1080, 103, 3f, camera))
        assertFalse(report, "secret" in report)
        assertTrue(report, "Phone: Maker Model" in report && "Camera: 511.0, 0.0 to 569.0, 103.0" in report)
    }

    @Test fun `works before the screen is measured`() =
        assertFalse("Screen" in problemReport(device, IslandSettings(), PermissionStatus(), null))

    @Test fun `fits a camera in the middle only`() {
        fun fit(cutout: PxRect?) = IslandGeometry(1080, 103, 3f, cutout).cameraFit
        assertEquals(CameraFit.FITS, fit(camera))
        assertEquals(CameraFit.MISSING, fit(null))
        assertEquals(CameraFit.ASIDE, fit(PxRect(60f, 30f, 140f, 110f)))
        assertEquals(CameraFit.ASIDE, fit(PxRect(940f, 30f, 1020f, 110f)))
    }

    @Test fun `takes the outline of the hole only if it is one`() {
        val hole = PxRect(511f, 27f, 569f, 85f)
        assertEquals(hole, holeOf(camera, hole))
        assertEquals(camera, holeOf(camera, camera))
        assertEquals(camera, holeOf(camera, null))
        assertEquals("empty", camera, holeOf(camera, PxRect(0f, 0f, 0f, 0f)))
        assertEquals("with a second cutout", camera, holeOf(camera, PxRect(400f, 27f, 700f, 2300f)))
    }
}
