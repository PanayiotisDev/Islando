package dev.islando.app.ui.island

import androidx.compose.animation.core.FloatSpringSpec
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.MotionDurationScale
import kotlinx.coroutines.currentCoroutineContext

/** Damping ratio, stiffness and the distance from the target at which the motion counts as over. */
internal object Motion {
    // Fitted to a recording, frame by frame: half of the way takes 0.16 s and
    // nearly all of it 0.4 s, with hardly any overshoot.
    val Open = FloatSpringSpec(0.86f, 135f, 0.5f)
    val Close = FloatSpringSpec(1f, 160f, 0.5f)

    /** Between the idle pill, compact media and small events. */
    val SmallIn = FloatSpringSpec(0.82f, 145f, 0.5f)
    val SmallOut = FloatSpringSpec(1f, 160f, 0.5f)

    /** The second circle; its target is 1, not a number of pixels. */
    val SplitIn = FloatSpringSpec(0.75f, 160f, 0.005f)
    val SplitOut = FloatSpringSpec(1f, 220f, 0.005f)
    val SplitSwap = FloatSpringSpec(1f, 1200f, 0.05f)

    /** The upper edge of a closing card, which covers the pill before the rest follows. */
    val Rise = FloatSpringSpec(1f, 2200f, 0.5f)

    // Another app takes the pill: together in 80 ms, out again in about 250 ms.
    val Squeeze = FloatSpringSpec(1f, 1600f, 0.5f)
    val Release = FloatSpringSpec(0.66f, 330f, 0.5f)
    val BudIn = FloatSpringSpec(1f, 2000f, 0.05f)
    val BudOut = FloatSpringSpec(0.7f, 300f, 0.005f)

    /** A card on its way up into the pill while another one comes out of it. */
    val SwapOut = FloatSpringSpec(1f, 340f, 0.5f)

    /** Parts of one event that turn into each other; the target is 0 or 1. */
    val Morph = FloatSpringSpec(0.86f, 260f, 0.004f)
    val Press = FloatSpringSpec(0.86f, 1500f, 0.5f)

    /** About 260 ms and 130 ms. */
    val RevealIn = FloatSpringSpec(1f, 650f, 0.01f)
    val RevealOut = FloatSpringSpec(1f, 2600f, 0.01f)

    /** The island returns from where a finger has pulled it, on top of any other motion. */
    val LetGo = FloatSpringSpec(0.8f, 420f, 0.5f)
    val SwipeBack = FloatSpringSpec(0.85f, 500f, 0.5f)
    val SwipeAway = FloatSpringSpec(1f, 1200f, 8f)
}

/** The system's animation speed setting; 0 while animations are off. */
internal suspend fun motionScale(): Float =
    currentCoroutineContext()[MotionDurationScale]?.scaleFactor ?: 1f

/**
 * Floats that move together in one frame loop. Used instead of one `Animatable` per value because
 * those box every value on every frame, and because "all of them have arrived" is one event here.
 *
 * Read the values in the draw phase only.
 */
@Stable
internal class Springs(vararg initial: Float) {
    private val values = Array(initial.size) { mutableFloatStateOf(initial[it]) }
    private val targets = initial.copyOf()
    private val starts = initial.copyOf()
    private val startVelocities = FloatArray(initial.size)
    private var spec = Motion.Open
    private var timeScale = 1f
    private var startNanos = NOT_STARTED
    private var frameNanos = NOT_STARTED
    private var durationNanos = 0L

    var isMoving = false
        private set

    operator fun get(index: Int): Float = values[index].floatValue

    /** Moves one value by hand and stops the others where they are. */
    operator fun set(index: Int, value: Float) {
        values[index].floatValue = value
        for (i in targets.indices) targets[i] = values[i].floatValue
        stop()
    }

    /** Units per second with which the next motion starts. Only while at rest. */
    fun setVelocity(index: Int, velocity: Float) {
        startVelocities[index] = velocity
    }

    fun snapTo(vararg target: Float) {
        for (i in targets.indices) {
            targets[i] = target[i]
            values[i].floatValue = target[i]
        }
        stop()
    }

    /**
     * Returns when all values have arrived. If cancelled, the next call takes over position and
     * velocity; with the same target it simply continues the same curve.
     */
    suspend fun animateTo(spec: FloatSpringSpec, vararg target: Float) {
        val scale = motionScale()
        if (scale == 0f) {
            snapTo(*target)
            return
        }
        if (!target.contentEquals(targets)) retarget(spec, target)
        timeScale = scale
        while (isMoving) withFrameNanos(onFrame)
    }

    /** Lets go after [millis] while still moving, so that the next call carries the motion on. */
    suspend fun animateFor(millis: Int, spec: FloatSpringSpec, vararg target: Float) {
        val scale = motionScale()
        if (scale == 0f) return
        if (!target.contentEquals(targets)) retarget(spec, target)
        timeScale = scale
        while (isMoving && playNanos() < millis * 1_000_000L) withFrameNanos(onFrame)
    }

    private fun retarget(newSpec: FloatSpringSpec, target: FloatArray) {
        durationNanos = 0L
        for (i in targets.indices) {
            if (isMoving) {
                startVelocities[i] = spec.getVelocityFromNanos(
                    playNanos(), starts[i], targets[i], startVelocities[i],
                )
            }
            starts[i] = values[i].floatValue
            targets[i] = target[i]
            durationNanos = maxOf(
                durationNanos,
                newSpec.getDurationNanos(starts[i], targets[i], startVelocities[i]),
            )
        }
        spec = newSpec
        // While moving, continue from the last drawn frame so that no frame is lost.
        startNanos = if (isMoving) frameNanos else NOT_STARTED
        isMoving = true
    }

    private val onFrame: (Long) -> Unit = { now ->
        if (startNanos == NOT_STARTED) startNanos = now
        frameNanos = now
        val play = playNanos()
        val arrived = play >= durationNanos
        for (i in targets.indices) {
            values[i].floatValue = if (arrived) {
                targets[i]
            } else {
                spec.getValueFromNanos(play, starts[i], targets[i], startVelocities[i])
            }
        }
        if (arrived) stop()
    }

    private fun playNanos(): Long =
        if (startNanos == NOT_STARTED) 0L else ((frameNanos - startNanos) / timeScale).toLong()

    private fun stop() {
        isMoving = false
        startVelocities.fill(0f)
    }

    private companion object {
        const val NOT_STARTED = Long.MIN_VALUE
    }
}
