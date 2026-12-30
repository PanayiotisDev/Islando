package dev.islando.app.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import dev.islando.app.core.AppCatalog
import dev.islando.app.core.AppEntry
import dev.islando.app.core.IslandImage
import java.text.Collator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AndroidAppCatalog(context: Context) : AppCatalog {

    private val packages = context.applicationContext.packageManager
    private val ownPackage = context.packageName

    override suspend fun launchableApps(): List<AppEntry> = withContext(Dispatchers.IO) {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val collator = Collator.getInstance()
        packages.queryIntentActivities(launcher, PackageManager.ResolveInfoFlags.of(0))
            .map { it.activityInfo.applicationInfo }
            .distinctBy { it.packageName }
            .filter { it.packageName != ownPackage }
            .map { app ->
                AppEntry(
                    packageName = app.packageName,
                    label = app.loadLabel(packages).toString(),
                    icon = packages.loadAppIcon(app.packageName),
                )
            }
            .sortedWith { a, b -> collator.compare(a.label, b.label) }
    }
}

/** Blocking. Null if the app is gone or not visible to us. */
internal fun PackageManager.loadAppIcon(packageName: String): IslandImage? = try {
    val info = getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
    val bitmap = getApplicationIcon(packageName).toBitmap(APP_ICON_PX, APP_ICON_PX)
    IslandImage("app:$packageName:${info.lastUpdateTime}", bitmap.asImageBitmap())
} catch (_: PackageManager.NameNotFoundException) {
    null
}

private const val APP_ICON_PX = 96
