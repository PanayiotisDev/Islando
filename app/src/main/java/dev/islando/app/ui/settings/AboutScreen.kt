package dev.islando.app.ui.settings

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.islando.app.R
import dev.islando.app.core.DeviceFacts
import dev.islando.app.ui.family.Family
import dev.islando.app.ui.family.FamilyFoldTile
import dev.islando.app.ui.family.FamilyLinkTile
import dev.islando.app.ui.family.FamilySpace
import dev.islando.app.ui.family.FamilyType
import dev.islando.app.ui.family.QuietAction

private const val SOURCE = "https://github.com/PanayiotisDev/Islando"
private const val SPONSORS = "https://github.com/sponsors/PanayiotisDev"

/** Privacy, help and where the app comes from. [report] is what a problem report contains. */
@Composable
internal fun AboutScreen(isOpen: Boolean, report: String, onBack: () -> Unit) {
    BackHandler(enabled = isOpen, onBack = onBack)
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().padding(top = stageHeight(StageSize.HOME)).besideCutouts()) {
        PageTitle(R.string.ui_about_title, onBack)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = FamilySpace.screen, vertical = FamilySpace.control)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(FamilySpace.tileGap),
        ) {
            Paragraph(
                stringResource(R.string.ui_about_version, remember { context.appVersion() }),
                Modifier.padding(bottom = FamilySpace.tileGap),
            )
            Section(R.drawable.ic_line_lock, R.string.ui_privacy_title, R.string.ui_privacy_detail) {
                Paragraph(stringResource(R.string.ui_privacy_network))
                Paragraph(stringResource(R.string.ui_privacy_notifications))
                Paragraph(stringResource(R.string.ui_privacy_touch))
                Paragraph(stringResource(R.string.ui_privacy_settings))
                Paragraph(stringResource(R.string.ui_privacy_none))
            }
            Section(R.drawable.ic_line_help, R.string.ui_help_title, R.string.ui_help_detail) {
                Answer(R.string.ui_help_place, R.string.ui_help_place_text)
                Answer(R.string.ui_help_missing, R.string.ui_help_missing_text)
                Answer(R.string.ui_help_gone, R.string.ui_help_gone_text)
                Answer(R.string.ui_help_twice, R.string.ui_help_twice_text)
                Answer(R.string.ui_help_grey, R.string.ui_restricted_text)
            }
            Section(R.drawable.ic_line_flag, R.string.ui_report_title, R.string.ui_report_detail) { Report(report) }
            FamilyLinkTile(R.drawable.ic_line_heart, stringResource(R.string.ui_support_title), stringResource(R.string.ui_support_detail)) {
                context.openWeb(Uri.parse(SPONSORS))
            }
            FamilyLinkTile(R.drawable.ic_line_code, stringResource(R.string.ui_source_title), stringResource(R.string.ui_source_detail)) {
                context.openWeb(Uri.parse(SOURCE))
            }
            Section(R.drawable.ic_line_document, R.string.ui_licenses_title, R.string.ui_licenses_detail) {
                License(R.string.app_name, R.string.ui_license_app, "LICENSE")
                License(R.string.ui_license_font, R.string.ui_license_font_text, "$LICENSES/Commissioner-OFL.txt")
                License(R.string.ui_license_libraries, R.string.ui_license_libraries_text, "$LICENSES/Apache-2.0.txt")
            }
        }
    }
}

/** The same texts are packed into the app, as the licenses ask for. */
private const val LICENSES = "app/src/main/assets/licenses"

@Composable
private fun Section(icon: Int, title: Int, detail: Int, content: @Composable ColumnScope.() -> Unit) {
    var isOpen by rememberSaveable { mutableStateOf(false) }
    FamilyFoldTile(icon, stringResource(title), stringResource(detail), isOpen, { isOpen = it }) {
        Column(verticalArrangement = Arrangement.spacedBy(FamilySpace.control), content = content)
    }
}

@Composable
private fun Paragraph(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, style = FamilyType.small, color = Family.colors.textMuted)

@Composable
private fun Answer(question: Int, answer: Int) {
    HorizontalDivider(color = Family.colors.line)
    Column {
        Text(stringResource(question), style = FamilyType.label, color = Family.colors.text)
        Paragraph(stringResource(answer))
    }
}

@Composable
private fun ColumnScope.Report(report: String) {
    val context = LocalContext.current
    Paragraph(stringResource(R.string.ui_report_text))
    HorizontalDivider(color = Family.colors.line)
    SelectionContainer { Text(report, style = FamilyType.small, color = Family.colors.text) }
    FlowRow(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        QuietAction(stringResource(R.string.ui_report_copy)) {
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Islando", report))
        }
        QuietAction(stringResource(R.string.ui_report_open)) { context.openWeb(newIssue(report)) }
    }
}

@Composable
private fun License(name: Int, text: Int, file: String) {
    val context = LocalContext.current
    val title = stringResource(name)
    HorizontalDivider(color = Family.colors.line)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = FamilyType.label, color = Family.colors.text)
            Paragraph(stringResource(text))
        }
        QuietAction(stringResource(R.string.ui_license_read), stringResource(R.string.ui_license_read_of, title)) {
            context.openWeb(Uri.parse("$SOURCE/blob/main/$file"))
        }
    }
}

private fun newIssue(report: String): Uri = Uri.parse("$SOURCE/issues/new").buildUpon()
    .appendQueryParameter("body", "What happened, and what did you expect?\n\n\n\n---\n```\n$report\n```")
    .build()

private fun Context.openWeb(page: Uri) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, page).addCategory(Intent.CATEGORY_BROWSABLE))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(this, R.string.ui_no_browser, Toast.LENGTH_LONG).show()
    }
}

internal fun Context.appVersion(): String = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()

internal fun Context.deviceFacts() = DeviceFacts(
    appVersion = appVersion(),
    phone = "${Build.MANUFACTURER} ${Build.MODEL}",
    androidVersion = Build.VERSION.RELEASE,
    androidBuild = Build.DISPLAY,
)
