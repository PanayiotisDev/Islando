package dev.islando.app.ui.family

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** One line of text, with its label above and a border while it has the focus. */
@Composable
internal fun FamilyField(label: String, value: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    val c = Family.colors
    val shape = RoundedCornerShape(FamilyRadius.tile)
    val source = remember { MutableInteractionSource() }
    val isFocused by source.collectIsFocusedAsState()
    val border by animateColorAsState(
        if (isFocused) c.text else c.line,
        FamilyMotion.spec(FamilyMotion.RELEASE),
        label = "border",
    )
    Column(modifier) {
        Text(
            label,
            // The field itself carries the name.
            Modifier.padding(bottom = FamilySpace.tileGap).clearAndSetSemantics {},
            style = FamilyType.small,
            color = c.textMuted,
        )
        BasicTextField(
            value = value,
            onValueChange = onChange,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
            textStyle = FamilyType.body.copy(color = c.text),
            singleLine = true,
            interactionSource = source,
            cursorBrush = SolidColor(c.text),
        ) { field ->
            Box(
                Modifier
                    .background(c.card, shape)
                    .border(1.5.dp, border, shape)
                    .defaultMinSize(minHeight = 52.dp)
                    .padding(horizontal = FamilySpace.inside, vertical = 12.dp),
                contentAlignment = Alignment.CenterStart,
            ) { field() }
        }
    }
}
