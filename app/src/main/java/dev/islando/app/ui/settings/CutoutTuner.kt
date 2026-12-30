package dev.islando.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import dev.islando.app.R
import dev.islando.app.core.CutoutCalibration
import dev.islando.app.ui.family.Family
import dev.islando.app.ui.family.FamilyFoldTile
import dev.islando.app.ui.family.FamilySpace
import dev.islando.app.ui.family.FamilyIconButton
import dev.islando.app.ui.family.FamilyType
import dev.islando.app.ui.family.QuietAction
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate

private const val RANGE_PX = 40f
private const val STEP_PX = 0.25f

/** The overlay follows the saved value, so this is also the frame time of the live preview. */
private const val SAVE_INTERVAL_MS = 80L

private val CalibrationSaver = listSaver<CutoutCalibration, Float>(
    save = { listOf(it.offsetXPx, it.offsetYPx, it.widthDeltaPx, it.heightDeltaPx) },
    restore = { CutoutCalibration(it[0], it[1], it[2], it[3]) },
)

@Composable
internal fun CutoutTuner(
    saved: CutoutCalibration,
    isOpen: Boolean,
    isIslandShown: Boolean,
    onOpen: (Boolean) -> Unit,
    onSave: suspend (CutoutCalibration) -> Unit,
) {
    FamilyFoldTile(
        icon = R.drawable.ic_line_move,
        title = stringResource(R.string.ui_tuner_title),
        detail = stringResource(R.string.ui_tuner_closed),
        isOpen = isOpen,
        onOpen = onOpen,
    ) {
        Text(
            stringResource(if (isIslandShown) R.string.ui_tuner_open else R.string.ui_tuner_no_island),
            Modifier.padding(bottom = FamilySpace.control),
            style = FamilyType.small,
            color = Family.colors.textMuted,
        )
        Sliders(saved, onSave)
    }
}

@Composable
private fun Sliders(saved: CutoutCalibration, onSave: suspend (CutoutCalibration) -> Unit) {
    // The sliders own the value while they are open; the store only receives it.
    var value by rememberSaveable(stateSaver = CalibrationSaver) { mutableStateOf(saved) }
    val save by rememberUpdatedState(onSave)
    LaunchedEffect(Unit) {
        // Conflated: intermediate positions are skipped, the last one is always written.
        snapshotFlow { value }.conflate().collect {
            save(it)
            delay(SAVE_INTERVAL_MS)
        }
    }

    Column {
        Adjustment(R.string.ui_tuner_x, value.offsetXPx) { value = value.copy(offsetXPx = it) }
        Adjustment(R.string.ui_tuner_y, value.offsetYPx) { value = value.copy(offsetYPx = it) }
        Adjustment(R.string.ui_tuner_width, value.widthDeltaPx) { value = value.copy(widthDeltaPx = it) }
        Adjustment(R.string.ui_tuner_height, value.heightDeltaPx) { value = value.copy(heightDeltaPx = it) }
        Box(Modifier.align(Alignment.End)) {
            QuietAction(stringResource(R.string.ui_tuner_reset)) { value = CutoutCalibration() }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Adjustment(label: Int, value: Float, onChange: (Float) -> Unit) {
    val c = Family.colors
    val name = stringResource(label)
    val amount = stringResource(R.string.ui_tuner_value, "%+.2f".format(value))
    fun change(target: Float) {
        val steps = (target / STEP_PX).roundToInt()
        onChange((steps * STEP_PX).coerceIn(-RANGE_PX, RANGE_PX))
    }
    Column(Modifier.padding(top = 8.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text(
                name,
                Modifier.weight(1f),
                style = FamilyType.small,
                color = c.text,
            )
            Text(
                amount,
                style = FamilyType.numbers,
                color = c.textMuted,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            FamilyIconButton(R.drawable.ic_line_minus, stringResource(R.string.ui_tuner_less, name), 20.dp) { change(value - STEP_PX) }
            Slider(
                value = value,
                onValueChange = ::change,
                modifier = Modifier.weight(1f).semantics {
                    contentDescription = name
                    stateDescription = amount
                },
                valueRange = -RANGE_PX..RANGE_PX,
                thumb = { Box(Modifier.size(20.dp).background(c.text, CircleShape)) },
                track = {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Spacer(Modifier.fillMaxWidth().height(2.dp).background(c.textMuted))
                        // Marks zero.
                        Spacer(Modifier.size(width = 2.dp, height = 10.dp).background(c.textMuted))
                    }
                },
            )
            FamilyIconButton(R.drawable.ic_line_plus, stringResource(R.string.ui_tuner_more, name), 20.dp) { change(value + STEP_PX) }
        }
    }
}
