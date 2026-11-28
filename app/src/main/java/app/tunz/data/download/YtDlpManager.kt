package app.tunz.data.download

import android.content.Context
import android.util.Log
import app.tunz.core.Network
import app.tunz.core.UserFacingException
import app.tunz.data.settings.SettingsRepository
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

enum class YtDlpUpdateResult { UPDATED, ALREADY_UP_TO_DATE }

/**
 * Moteur yt-dlp (Python + ffmpeg + QuickJS embarqués par youtubedl-android).
 * QuickJS est passé à yt-dlp via --js-runtimes par la bibliothèque (depuis 0.18.1),
 * ce qui permet de résoudre les défis JavaScript de YouTube sans Deno.
 */
@Singleton
class YtDlpManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ready = CompletableDeferred<Unit>()
    private val updateMutex = Mutex()

    private val _version = MutableStateFlow<String?>(null)
    val version: StateFlow<String?> = _version.asStateFlow()

    private val _updating = MutableStateFlow(false)
    val updating: StateFlow<Boolean> = _updating.asStateFlow()

    /** Appelé depuis Application.onCreate : la décompression de Python se fait en arrière-plan. */
    fun initialize() {
        scope.launch {
            try {
                YoutubeDL.getInstance().init(context)
                FFmpeg.getInstance().init(context)
                _version.value = YoutubeDL.getInstance().versionName(context) ?: YoutubeDL.getInstance().version(context)
                ready.complete(Unit)
                Log.i(TAG, "yt-dlp prêt, version ${_version.value}")
                maybeAutoUpdate()
            } catch (t: Throwable) {
                Log.e(TAG, "Échec d'initialisation de yt-dlp", t)
                ready.completeExceptionally(t)
            }
        }
    }

    suspend fun awaitReady() {
        try {
            ready.await()
        } catch (t: Throwable) {
            throw UserFacingException("Le moteur de téléchargement n'a pas pu démarrer : ${t.message ?: "erreur inconnue"}", t)
        }
    }

    private suspend fun maybeAutoUpdate() {
        val s = settings.current()
        if (!s.autoUpdateYtDlp || !Network.isConnected(context)) return
        val now = System.currentTimeMillis()
        if (now - s.lastYtDlpUpdateCheck < 12 * 60 * 60 * 1000L) return
        runCatching { update() }.onFailure { Log.w(TAG, "Mise à jour auto de yt-dlp impossible", it) }
    }

    suspend fun update(): YtDlpUpdateResult = withContext(Dispatchers.IO) {
        awaitReady()
        updateMutex.withLock {
            _updating.value = true
            try {
                if (!Network.isConnected(context)) throw UserFacingException("Pas de connexion Internet : impossible de mettre à jour yt-dlp.")
                val status = YoutubeDL.getInstance().updateYoutubeDL(context, YoutubeDL.UpdateChannel.STABLE)
                settings.setLastYtDlpUpdateCheck(System.currentTimeMillis())
                _version.value = YoutubeDL.getInstance().versionName(context) ?: YoutubeDL.getInstance().version(context)
                if (status == YoutubeDL.UpdateStatus.DONE) YtDlpUpdateResult.UPDATED else YtDlpUpdateResult.ALREADY_UP_TO_DATE
            } finally {
                _updating.value = false
            }
        }
    }

    companion object {
        private const val TAG = "TunzYtDlp"
    }
}
