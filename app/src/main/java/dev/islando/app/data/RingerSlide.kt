package dev.islando.app.data

import dev.islando.app.core.RingerMode
import dev.islando.app.core.SystemPulse

/**
 * Tells a volume being moved from a ringer mode being switched. Android reports both changes for
 * either: at zero the volume switches the mode, and the mode button sets the volume. While the
 * volume moves, only the slider shows; once it is at zero, only the mode.
 */
class RingerSlide {
    private var movedAtMs: Long? = null

    /** What to show for this change of the ringer volume, if anything. */
    fun onVolume(old: Int, new: Int, max: Int, mode: RingerMode, nowMs: Long): SystemPulse? {
        if (new == old) return null
        // The mode button jumps between zero and the last volume; a finger passes one.
        val isSwitch = (old == 0 && new != 1) || (new == 0 && old != 1)
        if (isSwitch && !isMoving(nowMs)) return null
        movedAtMs = nowMs
        return when {
            new > 0 -> SystemPulse.RingerVolume(new.toFloat() / max.coerceAtLeast(1))
            // The new mode is not always known yet; then [onMode] shows it.
            mode == RingerMode.RING -> null
            // At once, so that a slider that has only begun to appear is never seen.
            else -> SystemPulse.RingerChanged(mode)
        }
    }

    /** What to show once the ringer mode has settled on [mode]. */
    fun onMode(mode: RingerMode, nowMs: Long): SystemPulse? =
        SystemPulse.RingerChanged(mode).takeUnless { mode == RingerMode.RING && isMoving(nowMs) }

    private fun isMoving(nowMs: Long) = movedAtMs?.let { nowMs - it < MOVING_MS } == true

    private companion object {
        const val MOVING_MS = 1_000L
    }
}
