package dev.islando.app.ui.settings

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import dev.islando.app.core.Practice
import dev.islando.app.core.PracticeStep
import dev.islando.app.ui.family.FamilyMotion
import dev.islando.app.ui.island.SUCCESS_AT_MS
import dev.islando.app.ui.island.smooth

private const val RUN_MS = 1_450
private const val FINALE_MS = 2_600

/** How far each wave starts after the one before it, as a share of the whole run. */
private const val STEP = 0.06f

/** Light that runs outwards from the island through the waves: once for each lesson, and longer at the end. */
@Stable
internal class WaveLight {
    private val time = Animatable(0f)
    private val strength = Animatable(0f)
    private var rest = 0f

    /** How brightly wave [index], counted from the island, is lit. Read while drawing. */
    fun on(index: Int): Float {
        val local = ((time.value - index * STEP) / (1f - 5 * STEP)).coerceIn(0f, 1f)
        val share = if (local < RISE) smooth(local / RISE) else 1f - (1f - rest) * smooth((local - RISE) / (1f - RISE))
        return PEAK * share * strength.value
    }

    suspend fun run(isFinale: Boolean) {
        rest = if (isFinale) 0.3f else 0f
        time.snapTo(0f)
        strength.snapTo(1f)
        val delayMs = if (isFinale) 0 else SUCCESS_AT_MS
        time.animateTo(1f, tween(if (isFinale) FINALE_MS else RUN_MS, delayMs, LinearEasing))
    }

    suspend fun goOut() {
        if (strength.value > 0f) strength.animateTo(0f, FamilyMotion.spec(FamilyMotion.FADE_IN))
    }

    private companion object {
        const val PEAK = 0.78f
        const val RISE = 0.28f
    }
}

@Composable
internal fun rememberWaveLight(practice: Practice?): WaveLight {
    val light = remember { WaveLight() }
    val isFinale = practice?.step == PracticeStep.END
    val showsTick = practice?.showsTick == true
    LaunchedEffect(isFinale, showsTick) {
        if (isFinale || showsTick) light.run(isFinale) else light.goOut()
    }
    return light
}
