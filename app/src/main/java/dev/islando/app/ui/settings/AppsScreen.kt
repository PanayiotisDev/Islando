package dev.islando.app.ui.settings

import androidx.compose.animation.Crossfade
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.islando.app.R
import dev.islando.app.core.AppEntry
import dev.islando.app.ui.family.Family
import dev.islando.app.ui.family.FamilyField
import dev.islando.app.ui.family.FamilyIconButton
import dev.islando.app.ui.family.FamilyMotion
import dev.islando.app.ui.family.FamilySpace
import dev.islando.app.ui.family.FamilyType
import dev.islando.app.ui.family.SwitchTrack
import dev.islando.app.ui.family.familyToggle
import dev.islando.app.ui.family.tileSurface
import kotlinx.coroutines.delay

/** A list that is ready sooner than this shows no word about loading. */
private const val PATIENCE_MS = 300L

/** Two choices of apps, each with a list of its own. */
internal enum class AppsList(val title: Int, val note: Int) {
    MESSAGES(R.string.ui_apps_title, R.string.ui_apps_note),
    ACTIVITIES(R.string.ui_activities_title, R.string.ui_activities_note),
}

@Composable
internal fun AppsScreen(
    isOpen: Boolean,
    list: AppsList,
    apps: List<AppEntry>?,
    allowed: Set<String>,
    onAllow: (packageName: String, allowed: Boolean) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(enabled = isOpen, onBack = onBack)
    var query by rememberSaveable { mutableStateOf("") }
    val matches = remember(apps, query) {
        apps?.filter { it.label.contains(query.trim(), ignoreCase = true) }
    }

    Column(Modifier.fillMaxSize().padding(top = stageHeight(StageSize.LIST)).besideCutouts().imePadding()) {
        PageTitle(list.title, onBack)
        FamilyField(
            stringResource(R.string.ui_apps_search),
            query,
            Modifier.padding(horizontal = FamilySpace.screen, vertical = FamilySpace.control),
        ) { query = it }
        Crossfade(matches != null, animationSpec = FamilyMotion.spec(FamilyMotion.FADE_IN), label = "apps") { isReady ->
            if (isReady) {
                AppList(matches.orEmpty(), list.note.takeIf { query.isBlank() }, allowed, onAllow)
            } else {
                Loading()
            }
        }
    }
}

@Composable
internal fun PageTitle(title: Int, onBack: () -> Unit) {
    Row(
        // The arrow lines up with the tiles below; its touch area reaches further.
        Modifier.padding(start = 6.dp, end = FamilySpace.screen, top = FamilySpace.control),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FamilyIconButton(R.drawable.ic_line_back, stringResource(R.string.ui_back), 24.dp, onBack)
        Text(
            stringResource(title),
            Modifier.padding(start = 4.dp).semantics { heading() },
            style = FamilyType.title,
            color = Family.colors.text,
        )
    }
}

@Composable
private fun AppList(
    apps: List<AppEntry>,
    note: Int?,
    allowed: Set<String>,
    onAllow: (packageName: String, allowed: Boolean) -> Unit,
) {
    val navigationBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = FamilySpace.screen,
            end = FamilySpace.screen,
            bottom = FamilySpace.section + navigationBar,
        ),
        verticalArrangement = Arrangement.spacedBy(FamilySpace.tileGap),
    ) {
        if (note != null) item(key = "note") { Note(note) }
        if (apps.isEmpty()) item(key = "empty") { Note(R.string.ui_apps_empty) }
        items(apps, key = { "app:" + it.packageName }) { app ->
            AppTile(app, app.packageName in allowed) { onAllow(app.packageName, it) }
        }
    }
}

@Composable
private fun Loading() {
    val isSlow by produceState(false) {
        delay(PATIENCE_MS)
        value = true
    }
    if (isSlow) Box(Modifier.padding(horizontal = FamilySpace.screen)) { Note(R.string.ui_apps_loading) }
}

@Composable
private fun Note(text: Int) {
    Text(
        stringResource(text),
        Modifier.padding(bottom = FamilySpace.tileGap),
        style = FamilyType.small,
        color = Family.colors.textMuted,
    )
}

@Composable
private fun AppTile(app: AppEntry, isAllowed: Boolean, onAllow: (Boolean) -> Unit) {
    Row(
        Modifier
            .tileSurface()
            .familyToggle(isAllowed, onAllow)
            .defaultMinSize(minHeight = 72.dp)
            .padding(horizontal = FamilySpace.inside, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp)) {
            app.icon?.bitmap?.let { Image(it, null, Modifier.fillMaxSize()) }
        }
        Text(
            app.label,
            Modifier.weight(1f),
            style = FamilyType.label,
            color = Family.colors.text,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        SwitchTrack(isAllowed)
    }
}
