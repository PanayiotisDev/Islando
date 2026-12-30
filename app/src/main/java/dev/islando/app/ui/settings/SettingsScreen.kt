package dev.islando.app.ui.settings

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.islando.app.R
import dev.islando.app.core.AppEntry
import dev.islando.app.core.AppGraph
import dev.islando.app.core.CameraFit
import dev.islando.app.core.CutoutCalibration
import dev.islando.app.core.IslandSettings
import dev.islando.app.core.MotionStyle
import dev.islando.app.core.PermissionStatus
import dev.islando.app.core.problemReport
import dev.islando.app.ui.family.Family
import dev.islando.app.ui.family.FamilyButton
import dev.islando.app.ui.family.FamilySelector
import dev.islando.app.ui.family.FamilySpace
import dev.islando.app.ui.family.FamilySwitch
import dev.islando.app.ui.family.FamilyTheme
import dev.islando.app.ui.family.FamilyTile
import dev.islando.app.ui.family.FamilyType
import dev.islando.app.ui.family.OpensFromTile
import dev.islando.app.ui.family.TileFace
import dev.islando.app.ui.theme.IslandTheme
import dev.islando.app.ui.theme.islandLook
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The first look at the app comes first. */
private const val APPS_AFTER_MS = 400L

/** What a tile of the home screen opens. */
internal enum class Page(val stage: StageSize, val list: AppsList? = null) {
    MESSAGES(StageSize.LIST, AppsList.MESSAGES),
    ACTIVITIES(StageSize.LIST, AppsList.ACTIVITIES),
    STYLE(StageSize.HOME),
    GUIDE(StageSize.GUIDE),
    ABOUT(StageSize.HOME),
}

@Composable
internal fun SettingsRoot(graph: AppGraph) {
    val settingsFlow = remember(graph) { graph.settings.settings }
    val settings by settingsFlow.collectAsStateWithLifecycle(initialValue = null)
    val status by graph.permissions.status.collectAsStateWithLifecycle()
    val geometry by graph.controller.geometry.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    var opened by rememberSaveable { mutableStateOf<Page?>(null) }
    val faces = remember { Page.entries.associateWith { TileFace() } }
    // The first run does not come from a tile, so it does not go back into one.
    var isFromTile by rememberSaveable { mutableStateOf(false) }
    var isTuning by rememberSaveable { mutableStateOf(false) }
    var showsAccess by rememberSaveable { mutableStateOf(false) }

    var apps by remember { mutableStateOf<List<AppEntry>?>(null) }
    LifecycleResumeEffect(graph) {
        // Ahead of time, so that a list opens filled; and again after every absence, in which apps come and go.
        val loading = scope.launch {
            delay(APPS_AFTER_MS)
            apps = graph.apps.launchableApps()
        }
        onPauseOrDispose { loading.cancel() }
    }

    val loaded = settings
    FamilyTheme {
        NavigationBarIcons(isDark = !Family.colors.isDark)
        Box(Modifier.fillMaxSize().background(Family.colors.background)) {
            if (loaded != null) {
                val look = islandLook(loaded, Family.colors.isDark)
                SideEffect { IslandTheme.look = look }
                val isFirstRun = !loaded.hasSeenGuide && !loaded.enabled && !status.canRun
                val page = if (isFirstRun) Page.GUIDE else opened
                OpensFromTile(
                    page,
                    faceOf = { faces[it].takeIf { isFromTile } },
                    headOf = { stageHeight(it.stage) },
                    onReopen = { if (isFromTile) opened = it },
                    under = {
                        HomeScreen(
                            settings = loaded,
                            status = status,
                            fit = geometry?.cameraFit,
                            scroll = scroll,
                            faces = faces,
                            isTuning = isTuning,
                            showsAccess = showsAccess,
                            onEnable = { scope.launch { graph.settings.setEnabled(it) } },
                            onTuning = { isTuning = it },
                            onCalibrate = graph.settings::setCalibration,
                            onStyle = { scope.launch { graph.settings.setMotionStyle(it) } },
                            onOpen = {
                                isFromTile = true
                                opened = it
                            },
                            onShowAccess = { showsAccess = it },
                        )
                    },
                ) { shown, isOpen ->
                    val list = shown.list
                    when {
                        shown == Page.GUIDE -> GuideScreen(graph.controller, isOpen, isFirstRun = remember { isFirstRun }) {
                            opened = null
                            if (isFirstRun) {
                                scope.launch {
                                    graph.settings.setEnabled(true)
                                    graph.settings.setGuideSeen()
                                }
                            }
                        }
                        shown == Page.ABOUT -> AboutScreen(
                            isOpen = isOpen,
                            report = problemReport(remember { context.deviceFacts() }, loaded, status, geometry),
                            onBack = { opened = null },
                        )
                        list == null -> StyleScreen(
                            isOpen = isOpen,
                            settings = loaded,
                            onLook = { scope.launch { graph.settings.setAppLook(it) } },
                            onColor = graph.settings::setIslandColor,
                            onBack = { opened = null },
                        )
                        else -> AppsScreen(
                            isOpen = isOpen,
                            list = list,
                            apps = apps,
                            allowed = when (list) {
                                AppsList.MESSAGES -> loaded.peekAllowlist
                                AppsList.ACTIVITIES -> loaded.activityApps
                            },
                            onAllow = { app, allowed ->
                                scope.launch {
                                    when (list) {
                                        AppsList.MESSAGES -> graph.settings.setPeekAllowed(app, allowed)
                                        AppsList.ACTIVITIES -> graph.settings.setActivityAllowed(app, allowed)
                                    }
                                }
                            },
                            onBack = { opened = null },
                        )
                    }
                }
                IslandStage(graph.controller, page?.stage ?: StageSize.HOME)
                if (page == Page.GUIDE) GuideHint(graph.controller)
                if (page == Page.STYLE) SampleIsland(graph.controller)
                StageIsland(graph.controller, isWanted = page == Page.GUIDE || page == Page.STYLE)
            }
        }
    }
}

/** What to say before somebody sets up an island that cannot look right. */
internal val CameraFit.warning: Int?
    get() = when (this) {
        CameraFit.FITS -> null
        CameraFit.MISSING -> R.string.ui_fit_missing
        CameraFit.ASIDE -> R.string.ui_fit_aside
    }

@Composable
internal fun Modifier.besideCutouts() =
    windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))

/** The status bar always lies on something dark; the buttons at the bottom do not. */
@Composable
private fun NavigationBarIcons(isDark: Boolean) {
    val window = LocalActivity.current?.window ?: return
    SideEffect {
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightNavigationBars = isDark
    }
}

@Composable
private fun HomeScreen(
    settings: IslandSettings,
    status: PermissionStatus,
    fit: CameraFit?,
    scroll: ScrollState,
    faces: Map<Page, TileFace>,
    isTuning: Boolean,
    showsAccess: Boolean,
    onEnable: (Boolean) -> Unit,
    onTuning: (Boolean) -> Unit,
    onCalibrate: suspend (CutoutCalibration) -> Unit,
    onStyle: (MotionStyle) -> Unit,
    onOpen: (Page) -> Unit,
    onShowAccess: (Boolean) -> Unit,
) {
    val allMissing = status.missing()
    val missing = allMissing.firstOrNull()
    Column(Modifier.fillMaxSize().besideCutouts()) {
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(scroll)
                .padding(top = stageHeight(StageSize.HOME))
                .padding(horizontal = FamilySpace.screen, vertical = FamilySpace.section),
        ) {
            Status(settings.enabled, status.canRun, allMissing.size, onEnable)
            fit?.warning?.let {
                Text(
                    stringResource(it),
                    Modifier.padding(top = FamilySpace.tileGap),
                    style = FamilyType.small,
                    color = Family.colors.warning,
                )
            }
            if (missing != null) {
                val steps = Missing.entries.size
                Text(
                    stringResource(R.string.ui_step_of, steps - allMissing.size + 1, steps) + " " +
                        stringResource(missing.text),
                    Modifier.padding(top = FamilySpace.tileGap),
                    style = FamilyType.small,
                    color = Family.colors.textMuted,
                )
            }

            Motion(settings.motionStyle, onStyle)

            Column(
                Modifier.padding(top = FamilySpace.section),
                verticalArrangement = Arrangement.spacedBy(FamilySpace.tileGap),
            ) {
                FamilyTile(
                    icon = R.drawable.ic_line_style,
                    title = stringResource(R.string.ui_style_title),
                    detail = stringResource(R.string.ui_style_detail),
                    face = faces.getValue(Page.STYLE),
                ) { onOpen(Page.STYLE) }
                CutoutTuner(
                    saved = settings.calibration,
                    isOpen = isTuning,
                    isIslandShown = settings.enabled && status.canRun,
                    onOpen = onTuning,
                    onSave = onCalibrate,
                )
                AppsTile(R.drawable.ic_line_apps, Page.MESSAGES, faces, settings.peekAllowlist.size, onOpen)
                AppsTile(R.drawable.ic_line_activity, Page.ACTIVITIES, faces, settings.activityApps.size, onOpen)
                AccessTile(status, showsAccess, onShowAccess)
                FamilyTile(
                    icon = R.drawable.ic_line_help,
                    title = stringResource(R.string.ui_guide_title),
                    detail = stringResource(R.string.ui_guide_detail),
                    face = faces.getValue(Page.GUIDE),
                ) { onOpen(Page.GUIDE) }
                FamilyTile(
                    icon = R.drawable.ic_line_info,
                    title = stringResource(R.string.ui_about_title),
                    detail = stringResource(R.string.ui_about_detail),
                    face = faces.getValue(Page.ABOUT),
                ) { onOpen(Page.ABOUT) }
            }
            if (missing == null) Box(Modifier.navigationBarsPadding())
        }
        if (missing != null) {
            val context = LocalContext.current
            FamilyButton(
                stringResource(missing.button),
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = FamilySpace.screen, vertical = FamilySpace.control),
            ) { missing.open(context) }
        }
    }
}

@Composable
private fun AppsTile(icon: Int, page: Page, faces: Map<Page, TileFace>, count: Int, onOpen: (Page) -> Unit) {
    FamilyTile(
        icon = icon,
        title = stringResource(checkNotNull(page.list).title),
        detail = if (count == 0) {
            stringResource(R.string.ui_apps_none)
        } else {
            pluralStringResource(R.plurals.ui_apps_count, count, count)
        },
        face = faces.getValue(page),
        onClick = { onOpen(page) },
    )
}

@Composable
private fun Status(isEnabled: Boolean, canRun: Boolean, stepsLeft: Int, onEnable: (Boolean) -> Unit) {
    val name = stringResource(R.string.app_name)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FamilySpace.inside),
    ) {
        Text(
            when {
                isEnabled && !canRun -> pluralStringResource(R.plurals.ui_steps_left, stepsLeft)
                isEnabled -> stringResource(R.string.ui_state_on)
                else -> stringResource(R.string.ui_state_off)
            },
            Modifier.weight(1f).semantics { heading() },
            style = FamilyType.title,
            color = Family.colors.text,
        )
        FamilySwitch(isEnabled, onEnable, Modifier.semantics { contentDescription = name })
    }
}

@Composable
private fun Motion(chosen: MotionStyle, onChoose: (MotionStyle) -> Unit) {
    val styles = MotionStyle.entries
    Text(
        stringResource(R.string.ui_section_motion),
        Modifier
            .padding(top = FamilySpace.section, bottom = FamilySpace.control)
            .semantics { heading() },
        style = FamilyType.heading,
        color = Family.colors.text,
    )
    FamilySelector(
        options = styles.map {
            stringResource(
                when (it) {
                    MotionStyle.ORIGINAL -> R.string.ui_motion_original
                    MotionStyle.ELASTIC -> R.string.ui_motion_elastic
                },
            )
        },
        selected = styles.indexOf(chosen),
        onSelect = { onChoose(styles[it]) },
    )
    Text(
        stringResource(
            when (chosen) {
                MotionStyle.ORIGINAL -> R.string.ui_motion_original_text
                MotionStyle.ELASTIC -> R.string.ui_motion_elastic_text
            },
        ),
        Modifier.padding(top = FamilySpace.control),
        style = FamilyType.small,
        color = Family.colors.textMuted,
    )
}
