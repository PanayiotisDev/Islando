package dev.islando.app.data

import androidx.datastore.preferences.core.preferencesOf
import dev.islando.app.core.CutoutCalibration
import org.junit.Assert.assertEquals
import org.junit.Test

class CalibrationTest {
    @Test fun `a size chosen up to 1_0_3 looks the same on the smaller island`() {
        assertEquals(
            CutoutCalibration(),
            preferencesOf(OLD_WIDTH_DELTA to -40f, OLD_HEIGHT_DELTA to -8f).calibration(),
        )
        assertEquals(
            CutoutCalibration(widthDeltaPx = 28f, heightDeltaPx = -2f),
            preferencesOf(OLD_WIDTH_DELTA to -12f, OLD_HEIGHT_DELTA to -10f).calibration(),
        )
    }

    @Test fun `without a choice nothing is changed`() {
        assertEquals(CutoutCalibration(), preferencesOf().calibration())
    }
}
