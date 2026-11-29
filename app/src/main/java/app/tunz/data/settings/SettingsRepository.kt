package app.tunz.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

enum class ThemeMode { SYSTEM, LIGHT, DARK }

enum class LibrarySort(val label: String) {
    DATE_ADDED("Date d'ajout"),
    TITLE("Titre"),
    ARTIST("Artiste"),
    DURATION("Durée"),
    PLAY_COUNT("Nombre d'écoutes"),
}

data class AppSettings(
    val audioQuality: Int = 192,
    val wifiOnly: Boolean = false,
    val maxConcurrentDownloads: Int = 2,
    val embedCover: Boolean = true,
    val folderName: String = "Tunz",
    val streamHighQuality: Boolean = true,
    val sponsorBlock: Boolean = false,
    val crossfadeSec: Int = 0,
    val normalizeVolume: Boolean = false,
    val equalizerEnabled: Boolean = false,
    val equalizerPreset: Int = 0,
    val resumeOnHeadset: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val autoUpdateYtDlp: Boolean = true,
    val shuffle: Boolean = false,
    val repeatMode: Int = 0,
    val playbackSpeed: Float = 1f,
    val librarySort: LibrarySort = LibrarySort.DATE_ADDED,
    val lastYtDlpUpdateCheck: Long = 0L,
    val autoCheckAppUpdate: Boolean = true,
    val backgroundPath: String? = null,
    val backgroundDim: Float = 0.6f,
) {
    val relativePath: String get() = "Music/${folderName.ifBlank { "Tunz" }}/"
}

@Singleton
class SettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private object Keys {
        val audioQuality = intPreferencesKey("audio_quality")
        val wifiOnly = booleanPreferencesKey("wifi_only")
        val maxConcurrent = intPreferencesKey("max_concurrent")
        val embedCover = booleanPreferencesKey("embed_cover")
        val folderName = stringPreferencesKey("folder_name")
        val streamHigh = booleanPreferencesKey("stream_high")
        val sponsorBlock = booleanPreferencesKey("sponsorblock")
        val crossfade = intPreferencesKey("crossfade")
        val normalize = booleanPreferencesKey("normalize")
        val eqEnabled = booleanPreferencesKey("eq_enabled")
        val eqPreset = intPreferencesKey("eq_preset")
        val resumeOnHeadset = booleanPreferencesKey("resume_headset")
        val themeMode = stringPreferencesKey("theme_mode")
        val dynamicColor = booleanPreferencesKey("dynamic_color")
        val autoUpdate = booleanPreferencesKey("auto_update_ytdlp")
        val shuffle = booleanPreferencesKey("shuffle")
        val repeatMode = intPreferencesKey("repeat_mode")
        val speed = floatPreferencesKey("speed")
        val librarySort = stringPreferencesKey("library_sort")
        val lastUpdateCheck = stringPreferencesKey("last_update_check")
        val autoCheckApp = booleanPreferencesKey("auto_check_app")
        val background = stringPreferencesKey("background_path")
        val backgroundDim = floatPreferencesKey("background_dim")
    }

    val settings: Flow<AppSettings> = context.dataStore.data
        .catch { emit(androidx.datastore.preferences.core.emptyPreferences()) }
        .map { p ->
            AppSettings(
                audioQuality = p[Keys.audioQuality] ?: 192,
                wifiOnly = p[Keys.wifiOnly] ?: false,
                maxConcurrentDownloads = (p[Keys.maxConcurrent] ?: 2).coerceIn(1, 3),
                embedCover = p[Keys.embedCover] ?: true,
                folderName = p[Keys.folderName] ?: "Tunz",
                streamHighQuality = p[Keys.streamHigh] ?: true,
                sponsorBlock = p[Keys.sponsorBlock] ?: false,
                crossfadeSec = p[Keys.crossfade] ?: 0,
                normalizeVolume = p[Keys.normalize] ?: false,
                equalizerEnabled = p[Keys.eqEnabled] ?: false,
                equalizerPreset = p[Keys.eqPreset] ?: 0,
                resumeOnHeadset = p[Keys.resumeOnHeadset] ?: false,
                themeMode = p[Keys.themeMode]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM,
                dynamicColor = p[Keys.dynamicColor] ?: true,
                autoUpdateYtDlp = p[Keys.autoUpdate] ?: true,
                shuffle = p[Keys.shuffle] ?: false,
                repeatMode = p[Keys.repeatMode] ?: 0,
                playbackSpeed = p[Keys.speed] ?: 1f,
                librarySort = p[Keys.librarySort]?.let { runCatching { LibrarySort.valueOf(it) }.getOrNull() } ?: LibrarySort.DATE_ADDED,
                lastYtDlpUpdateCheck = p[Keys.lastUpdateCheck]?.toLongOrNull() ?: 0L,
                autoCheckAppUpdate = p[Keys.autoCheckApp] ?: true,
                backgroundPath = p[Keys.background]?.takeIf { it.isNotBlank() },
                backgroundDim = p[Keys.backgroundDim] ?: 0.6f,
            )
        }
        .distinctUntilChanged()

    suspend fun current(): AppSettings = settings.first()

    private suspend fun <T> set(key: Preferences.Key<T>, value: T) {
        context.dataStore.edit { it[key] = value }
    }

    suspend fun setAudioQuality(v: Int) = set(Keys.audioQuality, v)
    suspend fun setWifiOnly(v: Boolean) = set(Keys.wifiOnly, v)
    suspend fun setMaxConcurrent(v: Int) = set(Keys.maxConcurrent, v.coerceIn(1, 3))
    suspend fun setEmbedCover(v: Boolean) = set(Keys.embedCover, v)
    suspend fun setFolderName(v: String) = set(Keys.folderName, sanitizeFolder(v))
    suspend fun setStreamHighQuality(v: Boolean) = set(Keys.streamHigh, v)
    suspend fun setSponsorBlock(v: Boolean) = set(Keys.sponsorBlock, v)
    suspend fun setCrossfade(v: Int) = set(Keys.crossfade, v.coerceIn(0, 10))
    suspend fun setNormalize(v: Boolean) = set(Keys.normalize, v)
    suspend fun setEqualizerEnabled(v: Boolean) = set(Keys.eqEnabled, v)
    suspend fun setEqualizerPreset(v: Int) = set(Keys.eqPreset, v)
    suspend fun setResumeOnHeadset(v: Boolean) = set(Keys.resumeOnHeadset, v)
    suspend fun setThemeMode(v: ThemeMode) = set(Keys.themeMode, v.name)
    suspend fun setDynamicColor(v: Boolean) = set(Keys.dynamicColor, v)
    suspend fun setAutoUpdateYtDlp(v: Boolean) = set(Keys.autoUpdate, v)
    suspend fun setShuffle(v: Boolean) = set(Keys.shuffle, v)
    suspend fun setRepeatMode(v: Int) = set(Keys.repeatMode, v)
    suspend fun setPlaybackSpeed(v: Float) = set(Keys.speed, v)
    suspend fun setLibrarySort(v: LibrarySort) = set(Keys.librarySort, v.name)
    suspend fun setAutoCheckAppUpdate(v: Boolean) = set(Keys.autoCheckApp, v)
    suspend fun setBackgroundPath(v: String?) = set(Keys.background, v.orEmpty())
    suspend fun setBackgroundDim(v: Float) = set(Keys.backgroundDim, v.coerceIn(0.2f, 0.9f))
    suspend fun setLastYtDlpUpdateCheck(v: Long) = set(Keys.lastUpdateCheck, v.toString())

    private fun sanitizeFolder(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|]"), "").trim().ifBlank { "Tunz" }
}
