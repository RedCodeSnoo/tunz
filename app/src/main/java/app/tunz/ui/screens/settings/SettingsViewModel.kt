package app.tunz.ui.screens.settings

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.tunz.BuildConfig
import app.tunz.core.Format
import app.tunz.core.Messenger
import app.tunz.data.backup.BackupRepository
import app.tunz.data.backup.ImportReport
import app.tunz.data.download.DownloadRepository
import app.tunz.data.download.YtDlpManager
import app.tunz.data.download.YtDlpUpdateResult
import app.tunz.data.library.TrackRepository
import app.tunz.data.settings.AppSettings
import app.tunz.data.settings.SettingsRepository
import app.tunz.data.settings.ThemeMode
import app.tunz.data.update.AppRelease
import app.tunz.data.update.AppUpdateChecker
import app.tunz.data.youtube.YoutubeRepository
import app.tunz.player.AudioEffects
import coil3.SingletonImageLoader
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repo: SettingsRepository,
    private val ytDlp: YtDlpManager,
    private val tracks: TrackRepository,
    private val downloads: DownloadRepository,
    private val backup: BackupRepository,
    private val youtube: YoutubeRepository,
    private val updates: AppUpdateChecker,
    private val effects: AudioEffects,
    private val messenger: Messenger,
) : ViewModel() {
    val settings: StateFlow<AppSettings> = repo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    val ytDlpVersion = ytDlp.version
    val ytDlpUpdating = ytDlp.updating
    val storageUsed = tracks.tracks.map { list -> Format.size(list.sumOf { it.sizeBytes }) + " · " + Format.trackCount(list.size) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    private val _importReport = MutableStateFlow<ImportReport?>(null)
    val importReport = _importReport.asStateFlow()

    private val _release = MutableStateFlow<AppRelease?>(null)
    val release = _release.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()

    val appVersion: String = BuildConfig.VERSION_NAME
    val equalizerPresets: List<String> by lazy { effects.queryPresetNames() }

    private fun run(block: suspend () -> Unit) = viewModelScope.launch {
        try {
            block()
        } catch (t: Throwable) {
            messenger.error(t)
        }
    }

    fun setAudioQuality(v: Int) = run { repo.setAudioQuality(v) }
    fun setWifiOnly(v: Boolean) = run { repo.setWifiOnly(v); downloads.rescheduleActive() }
    fun setMaxConcurrent(v: Int) = run { repo.setMaxConcurrent(v) }
    fun setEmbedCover(v: Boolean) = run { repo.setEmbedCover(v) }
    fun setFolderName(v: String) = run { repo.setFolderName(v) }
    fun setStreamHigh(v: Boolean) = run { repo.setStreamHighQuality(v) }
    fun setSponsorBlock(v: Boolean) = run { repo.setSponsorBlock(v) }
    fun setNormalize(v: Boolean) = run { repo.setNormalize(v) }
    fun setEqualizerEnabled(v: Boolean) = run { repo.setEqualizerEnabled(v) }
    fun setEqualizerPreset(v: Int) = run { repo.setEqualizerPreset(v) }
    fun setResumeOnHeadset(v: Boolean) = run { repo.setResumeOnHeadset(v) }
    fun setTheme(v: ThemeMode) = run { repo.setThemeMode(v) }
    fun setDynamicColor(v: Boolean) = run { repo.setDynamicColor(v) }
    fun setAutoUpdate(v: Boolean) = run { repo.setAutoUpdateYtDlp(v) }

    fun updateYtDlp() = run {
        messenger.show("Mise à jour de yt-dlp…")
        val result = ytDlp.update()
        messenger.show(
            if (result == YtDlpUpdateResult.UPDATED) "yt-dlp mis à jour : ${ytDlp.version.value?.removePrefix("yt-dlp ")}"
            else "yt-dlp est déjà à jour (${ytDlp.version.value?.removePrefix("yt-dlp ")})"
        )
    }

    fun rescan() = run {
        _busy.value = true
        try {
            val removed = tracks.syncWithStorage()
            val added = tracks.rescan()
            messenger.show("Rescan terminé : $added ajouté(s), $removed retiré(s)")
        } finally {
            _busy.value = false
        }
    }

    fun clearCache() = run {
        withContext(Dispatchers.IO) {
            context.cacheDir.listFiles()?.forEach { f -> if (f.name != "image_cache") f.deleteRecursively() }
            SingletonImageLoader.get(context).diskCache?.clear()
            SingletonImageLoader.get(context).memoryCache?.clear()
        }
        messenger.show("Cache vidé")
    }

    fun clearHistory() = run {
        youtube.clearHistory()
        messenger.show("Historique de recherche effacé")
    }

    fun export(uri: Uri) = run {
        val n = backup.export(uri)
        messenger.show("Export terminé ($n playlist(s))")
    }

    fun import(uri: Uri) = run {
        val report = backup.import(uri)
        if (report.missing.isEmpty()) messenger.show("Import terminé : ${report.playlists} playlist(s)")
        else _importReport.value = report
    }

    fun downloadMissing() = run {
        val r = _importReport.value ?: return@run
        _importReport.value = null
        val n = backup.downloadMissing(r)
        messenger.show("$n téléchargement(s) lancé(s)")
    }

    fun dismissImport() {
        _importReport.value = null
    }

    fun checkAppUpdate() = run {
        _busy.value = true
        try {
            val r = updates.check()
            if (r.isNewer) _release.value = r else messenger.show("Tu as déjà la dernière version ($appVersion)")
        } finally {
            _busy.value = false
        }
    }

    fun dismissRelease() {
        _release.value = null
    }
}
