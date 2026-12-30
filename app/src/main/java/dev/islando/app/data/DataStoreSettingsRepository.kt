package dev.islando.app.data

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.islando.app.core.CutoutCalibration
import dev.islando.app.core.IslandSettings
import dev.islando.app.core.MotionStyle
import dev.islando.app.core.SettingsRepository
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(
    name = "settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

class DataStoreSettingsRepository(context: Context) : SettingsRepository {

    private val store = context.applicationContext.dataStore

    override val settings: Flow<IslandSettings> = store.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            IslandSettings(
                enabled = prefs[ENABLED] ?: false,
                calibration = prefs.calibration(),
                peekAllowlist = prefs[PEEK_ALLOWLIST] ?: emptySet(),
                activityApps = prefs[ACTIVITY_APPS] ?: emptySet(),
                motionStyle = prefs.motionStyle(),
                usesAppLook = prefs[APP_LOOK] ?: false,
                islandColor = prefs[ISLAND_COLOR],
                hasSeenGuide = prefs[GUIDE_SEEN] ?: false,
            )
        }
        .distinctUntilChanged()

    override suspend fun setEnabled(enabled: Boolean) {
        store.edit { it[ENABLED] = enabled }
    }

    override suspend fun setCalibration(calibration: CutoutCalibration) {
        store.edit {
            it[OFFSET_X] = calibration.offsetXPx
            it[OFFSET_Y] = calibration.offsetYPx
            it[WIDTH_CHANGE] = calibration.widthDeltaPx
            it[HEIGHT_CHANGE] = calibration.heightDeltaPx
        }
    }

    override suspend fun setPeekAllowed(packageName: String, allowed: Boolean) {
        choose(PEEK_ALLOWLIST, packageName, allowed)
    }

    override suspend fun setActivityAllowed(packageName: String, allowed: Boolean) {
        choose(ACTIVITY_APPS, packageName, allowed)
    }

    private suspend fun choose(list: Preferences.Key<Set<String>>, packageName: String, isChosen: Boolean) {
        store.edit {
            val current = it[list] ?: emptySet()
            it[list] = if (isChosen) current + packageName else current - packageName
        }
    }

    override suspend fun setMotionStyle(style: MotionStyle) {
        store.edit { it[MOTION_STYLE] = style.name }
    }

    override suspend fun setAppLook(isUsed: Boolean) {
        store.edit { it[APP_LOOK] = isUsed }
    }

    override suspend fun setIslandColor(argb: Int?) {
        store.edit { if (argb == null) it.remove(ISLAND_COLOR) else it[ISLAND_COLOR] = argb }
    }

    override suspend fun setGuideSeen() {
        store.edit { it[GUIDE_SEEN] = true }
    }

    private companion object {
        val GUIDE_SEEN = booleanPreferencesKey("guide_seen")
        val APP_LOOK = booleanPreferencesKey("app_look")
        val ISLAND_COLOR = intPreferencesKey("island_color")
        val ENABLED = booleanPreferencesKey("enabled")
        val PEEK_ALLOWLIST = stringSetPreferencesKey("peek_allowlist")
        val ACTIVITY_APPS = stringSetPreferencesKey("activity_apps")
    }
}

private val OFFSET_X = floatPreferencesKey("offset_x_px")
private val OFFSET_Y = floatPreferencesKey("offset_y_px")
private val WIDTH_CHANGE = floatPreferencesKey("width_change_px")
private val HEIGHT_CHANGE = floatPreferencesKey("height_change_px")

/** Up to 1.0.3, measured from an island 40 px wider and 8 px higher. Never written, so that 1.0.3 still finds them. */
internal val OLD_WIDTH_DELTA = floatPreferencesKey("width_delta_px")
internal val OLD_HEIGHT_DELTA = floatPreferencesKey("height_delta_px")

internal val MOTION_STYLE = stringPreferencesKey("motion_style")

/** A style that another build knew counts as the original one. */
internal fun Preferences.motionStyle() =
    MotionStyle.entries.find { it.name == this[MOTION_STYLE] } ?: MotionStyle.ORIGINAL

internal fun Preferences.calibration() = CutoutCalibration(
    offsetXPx = this[OFFSET_X] ?: 0f,
    offsetYPx = this[OFFSET_Y] ?: 0f,
    widthDeltaPx = this[WIDTH_CHANGE] ?: this[OLD_WIDTH_DELTA]?.plus(40f)?.coerceAtMost(40f) ?: 0f,
    heightDeltaPx = this[HEIGHT_CHANGE] ?: this[OLD_HEIGHT_DELTA]?.plus(8f)?.coerceAtMost(40f) ?: 0f,
)
