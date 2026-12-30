package dev.islando.app.ui.family

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import dev.islando.app.R

/** Something that opens another page, which grows out of [face]. */
@Composable
internal fun FamilyTile(icon: Int, title: String, detail: String, face: TileFace, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val picture = rememberGraphicsLayer()
    SideEffect { face.picture = picture }
    TileSurface(
        Modifier
            .onGloballyPositioned { face.bounds = Rect(it.positionInRoot(), it.size.toSize()) }
            .givesWay(source),
    ) {
        TileHead(
            icon, title, detail, Family.colors.textMuted,
            Modifier
                .drawWithContent {
                    picture.record { this@drawWithContent.drawContent() }
                    drawLayer(picture)
                }
                .clickable(source, indication = null, role = Role.Button, onClick = onClick),
        ) { Arrow() }
    }
}

/** Something that leaves the app, for a page in the browser. */
@Composable
internal fun FamilyLinkTile(icon: Int, title: String, detail: String, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    TileSurface(Modifier.givesWay(source)) {
        TileHead(
            icon, title, detail, Family.colors.textMuted,
            Modifier.clickable(source, indication = null, role = Role.Button, onClick = onClick),
        ) {
            Icon(
                painterResource(R.drawable.ic_line_outside), stringResource(R.string.ui_outside),
                Modifier.size(20.dp), tint = Family.colors.textMuted,
            )
        }
    }
}

/** Something that is on or off. The whole tile switches it. */
@Composable
internal fun FamilySwitchTile(icon: Int, title: String, detail: String, isOn: Boolean, onChange: (Boolean) -> Unit) {
    val source = remember { MutableInteractionSource() }
    TileSurface(Modifier.givesWay(source)) {
        TileHead(icon, title, detail, Family.colors.textMuted, Modifier.familyToggle(isOn, onChange, source)) {
            SwitchTrack(isOn)
        }
    }
}

/** The content comes and goes while the room for it does, so that neither is ever seen empty. */
internal val FamilyMotion.unfold: EnterTransition
    get() = expandVertically(flow(IntSize.VisibilityThreshold), Alignment.Top) + fadeIn(flow(0.01f))
internal val FamilyMotion.fold: ExitTransition
    get() = shrinkVertically(flow(IntSize.VisibilityThreshold), Alignment.Top) + fadeOut(spec(FamilyMotion.FADE_IN))

/** Something that opens in place: the tile grows around [content]. */
@Composable
internal fun FamilyFoldTile(
    icon: Int,
    title: String,
    detail: String,
    isOpen: Boolean,
    onOpen: (Boolean) -> Unit,
    detailColor: Color = Family.colors.textMuted,
    content: @Composable ColumnScope.() -> Unit,
) {
    val turn by animateFloatAsState(if (isOpen) 90f else 0f, FamilyMotion.flow(0.5f), label = "arrow")
    val source = remember { MutableInteractionSource() }
    TileSurface(Modifier.givesWay(source)) {
        TileHead(
            icon, title, detail, detailColor,
            Modifier
                .clickable(source, indication = null, role = Role.Button) { onOpen(!isOpen) }
                .semantics {
                    if (isOpen) collapse { onOpen(false); true } else expand { onOpen(true); true }
                },
        ) { Arrow(turn) }
        AnimatedVisibility(
            isOpen,
            enter = FamilyMotion.unfold,
            exit = FamilyMotion.fold,
        ) {
            Column(
                Modifier.padding(start = FamilySpace.inside, end = FamilySpace.inside, bottom = FamilySpace.control),
                content = content,
            )
        }
    }
}

@Composable
private fun TileSurface(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.tileSurface(), content = content)
}

@Composable
internal fun Modifier.tileSurface(): Modifier {
    val shape = RoundedCornerShape(FamilyRadius.tile)
    return fillMaxWidth().softShadow(4.dp, shape).clip(shape).background(Family.colors.card)
}

@Composable
private fun TileHead(
    icon: Int,
    title: String,
    detail: String,
    detailColor: Color,
    modifier: Modifier,
    end: @Composable () -> Unit,
) {
    val c = Family.colors
    Row(
        modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 72.dp)
            .padding(horizontal = FamilySpace.inside, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(painterResource(icon), null, Modifier.size(24.dp), tint = c.icon)
        Column(Modifier.weight(1f)) {
            Text(title, style = FamilyType.label, color = c.text)
            Text(detail, style = FamilyType.small, color = detailColor)
        }
        end()
    }
}

@Composable
private fun Arrow(turn: Float = 0f) =
    Icon(painterResource(R.drawable.ic_line_forward), null, Modifier.size(20.dp).rotate(turn), tint = Family.colors.textMuted)
