package dev.islando.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallStateTest {
    // AudioManager.MODE_* and TelephonyManager.CALL_STATE_*
    private val normal = 0
    private val ringtone = 1
    private val inCall = 2
    private val inCommunication = 3
    private val idle = 0
    private val ringing = 1
    private val offHook = 2

    @Test fun `a silent ring is a ring, not a call`() {
        assertEquals(PhoneState.RINGING, phoneState(ringing, normal))
        assertEquals(PhoneState.RINGING, phoneState(ringing, ringtone))
        assertEquals(PhoneState.RINGING, phoneState(ringing, inCall))
        assertEquals(PhoneState.TALKING, phoneState(offHook, normal))
        assertEquals(PhoneState.IDLE, phoneState(idle, inCall))
    }

    @Test fun `without the permission a silent ring counts as nothing`() {
        assertEquals(PhoneState.IDLE, phoneState(null, normal))
        assertEquals(PhoneState.RINGING, phoneState(null, ringtone))
        assertEquals(PhoneState.TALKING, phoneState(null, inCall))
        assertEquals(PhoneState.TALKING, phoneState(null, inCommunication))
    }

    @Test fun `a plain call needs a talk and a sign of a call`() {
        assertTrue(isPlainCall("call", null, inCommunication))
        assertTrue(isPlainCall(null, "ongoing_Calls", inCommunication))
        assertFalse(isPlainCall("call", "calls", ringtone))
        assertFalse(isPlainCall("call", "calls", normal))
        assertFalse(isPlainCall("service", "vpn", inCommunication))
        assertFalse(isPlainCall(null, null, inCommunication))
    }

    @Test fun `only a clear label hangs up`() {
        assertTrue(isHangUpLabel("End call"))
        assertTrue(isHangUpLabel(" HANG UP "))
        for (label in listOf("Mute", "Speaker", "Send", "Weekend", "")) assertFalse(label, isHangUpLabel(label))
    }
}
