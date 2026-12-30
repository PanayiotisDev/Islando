package dev.islando.app.core

import kotlin.math.abs
import kotlin.math.sign
import kotlin.math.tanh

/** A swipe is over after a few millimetres; the island moves further than the finger, so that this can be seen. */
private const val GAIN = 2f

/** How far something gives way to a finger that has travelled [distance]: at first twice as far, but never beyond [room]. */
fun followed(distance: Float, room: Float): Float = if (room > 0f) room * tanh(GAIN * distance / room) else 0f

/**
 * How far a finger at [now] pulls that came down at 0 and was recognised at [start]. Back between the
 * two it pulls nothing, so that a finger which returns to where it came from leaves things at rest.
 */
fun pulled(start: Float, now: Float): Float = when {
    (now - start).sign == start.sign -> now - start
    now.sign == start.sign -> 0f
    else -> now
}

/**
 * Far enough, or fast enough in the same direction. Speed never speaks against a swipe: for a quick
 * one that brakes at the end, the measured velocity often points backwards.
 */
fun isSwipe(travelled: Float, velocity: Float, minDistance: Float, minVelocity: Float): Boolean =
    abs(travelled) >= minDistance || abs(onward(velocity, travelled)) > minVelocity

/** A finger that takes longer than this for the shortest swipe is not swiping but looking what happens. */
private const val QUICK_MS = 200L

/** It then has this much more room to change its mind. */
private const val SLOW_ROOM = 2f

/** Whether a finger that is still down has swiped. A quick one needs [minDistance], a slow one more. */
fun hasSwiped(travelled: Float, elapsedMs: Long, velocity: Float, minDistance: Float, minVelocity: Float): Boolean {
    val isQuick = elapsedMs <= QUICK_MS || abs(onward(velocity, travelled)) > minVelocity
    return abs(travelled) >= if (isQuick) minDistance else minDistance * SLOW_ROOM
}

/** [velocity], unless it points against the way the finger has [travelled]. */
fun onward(velocity: Float, travelled: Float): Float = if (velocity.sign == travelled.sign) velocity else 0f
