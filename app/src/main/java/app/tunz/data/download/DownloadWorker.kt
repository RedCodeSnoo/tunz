package app.tunz.data.download

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import app.tunz.MainActivity
import app.tunz.R
import app.tunz.TunzApp
import app.tunz.core.ErrorMessages
import app.tunz.core.UserFacingException
import app.tunz.data.db.DownloadDao
import app.tunz.data.db.DownloadEntity
import app.tunz.data.db.DownloadStatus
import app.tunz.data.db.TrackEntity
import app.tunz.data.library.Covers
import app.tunz.data.library.Id3
import app.tunz.data.library.TrackRepository
import app.tunz.data.playlist.PlaylistRepository
import app.tunz.data.settings.SettingsRepository
import app.tunz.core.YoutubeLinks
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Limite le nombre de téléchargements simultanés (réglable de 1 à 3). */
@Singleton
class DownloadLimiter @Inject constructor(private val settings: SettingsRepository) {
    private val active = MutableStateFlow(0)
    private val mutex = Mutex()

    suspend fun <T> withPermit(block: suspend () -> T): T {
        while (true) {
            combine(active, settings.settings) { a, s -> a < s.maxConcurrentDownloads }.first { it }
            val acquired = mutex.withLock {
                if (active.value < settings.current().maxConcurrentDownloads) {
                    active.update { it + 1 }
                    true
                } else false
            }
            if (acquired) break
        }
        try {
            return block()
        } finally {
            active.update { it - 1 }
        }
    }
}

@HiltWorker
class DownloadWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val dao: DownloadDao,
    private val tracks: TrackRepository,
    private val playlists: PlaylistRepository,
    private val covers: Covers,
    private val settings: SettingsRepository,
    private val ytDlp: YtDlpManager,
    private val limiter: DownloadLimiter,
) : CoroutineWorker(appContext, params) {

    private val videoId: String = inputData.getString(KEY_VIDEO_ID).orEmpty()
    private val notificationId: Int = 10_000 + (videoId.hashCode() and 0xFFFF)

    override suspend fun getForegroundInfo(): ForegroundInfo =
        foregroundInfo(dao.get(videoId)?.title ?: "Téléchargement", 0, true)

    override suspend fun doWork(): Result {
        if (videoId.isBlank()) return Result.failure()
        val entry = dao.get(videoId) ?: return Result.success()
        if (entry.status == DownloadStatus.CANCELED) return Result.success()

        // Déjà dans la bibliothèque : pas de doublon
        if (tracks.get(videoId) != null) {
            addToPlaylists(entry)
            dao.updateState(videoId, DownloadStatus.DONE, 1f, null)
            return Result.success()
        }

        dao.updateState(videoId, DownloadStatus.QUEUED, 0f, null)
        val tempDir = File(applicationContext.cacheDir, "downloads/$videoId")
        return try {
            limiter.withPermit {
                runCatching { setForeground(foregroundInfo(entry.title, 0, true)) }
                    .onFailure { Log.w(TAG, "Service au premier plan indisponible", it) }
                dao.updateState(videoId, DownloadStatus.RUNNING, 0f, null)
                ytDlp.awaitReady()
                download(entry, tempDir)
            }
            Result.success()
        } catch (e: CancellationException) {
            runCatching { YoutubeDL.getInstance().destroyProcessById(videoId) }
            withContext(NonCancellable) {
                if (dao.get(videoId)?.isActive == true) {
                    // Contraintes perdues (ex. Wi-Fi coupé) : WorkManager relancera le travail
                    dao.updateState(videoId, if (stopReason != androidx.work.WorkInfo.STOP_REASON_CANCELLED_BY_APP) DownloadStatus.QUEUED else DownloadStatus.CANCELED, 0f, null)
                }
            }
            throw e
        } catch (t: Throwable) {
            if (t is YoutubeDL.CanceledException) {
                dao.updateState(videoId, DownloadStatus.CANCELED, 0f, null)
                return Result.success()
            }
            val raw = (t as? YoutubeDLException)?.message
            val message = ErrorMessages.fromText(raw)
                ?: ErrorMessages.lastErrorLine(raw)?.let { "Échec du téléchargement : $it" }
                ?: ErrorMessages.from(t)
            Log.e(TAG, "Échec du téléchargement de $videoId", t)
            dao.updateState(videoId, DownloadStatus.FAILED, 0f, message)
            notifyFailure(entry.title, message)
            Result.failure()
        } finally {
            withContext(NonCancellable) { tempDir.deleteRecursively() }
        }
    }

    private suspend fun download(entry: DownloadEntity, tempDir: File) {
        val s = settings.current()
        tempDir.deleteRecursively()
        tempDir.mkdirs()

        val request = YoutubeDLRequest(YoutubeLinks.videoUrl(videoId)).apply {
            addOption("--no-playlist")
            addOption("--no-mtime")
            addOption("--no-part")
            addOption("-f", "bestaudio/best")
            addOption("-x")
            addOption("--audio-format", "mp3")
            addOption("--audio-quality", "${s.audioQuality}K")
            addOption("-o", File(tempDir, "audio.%(ext)s").absolutePath)
            addOption("--retries", "3")
            addOption("--fragment-retries", "3")
            addOption("--socket-timeout", "20")
        }

        var lastUpdate = 0L
        val scope = CoroutineScope(Dispatchers.IO)
        runInterruptible(Dispatchers.IO) {
            YoutubeDL.getInstance().execute(request, videoId) { progress, _, line ->
                val now = System.currentTimeMillis()
                val converting = line.contains("[ExtractAudio]") || line.contains("Destination: ") && line.endsWith(".mp3")
                if (now - lastUpdate > 700 || converting) {
                    lastUpdate = now
                    val p = (progress / 100f).coerceIn(0f, 1f)
                    scope.launch {
                        dao.updateState(videoId, if (converting) DownloadStatus.CONVERTING else DownloadStatus.RUNNING, p, null)
                        runCatching { setForeground(foregroundInfo(entry.title, (p * 100).toInt(), converting)) }
                    }
                }
            }
        }

        dao.updateState(videoId, DownloadStatus.CONVERTING, 1f, null)
        runCatching { setForeground(foregroundInfo(entry.title, 100, true)) }

        val mp3 = tempDir.listFiles()?.firstOrNull { it.extension.equals("mp3", true) }
            ?: throw UserFacingException("La conversion en MP3 a échoué (fichier introuvable).")

        // Pochette carrée + tags ID3
        val cover = covers.fetchSquareCover(videoId)
        val coverPath = cover?.let { covers.save(videoId, it) }
        val tagged = File(tempDir, "tagged.mp3")
        tagged.outputStream().buffered().use { out ->
            Id3.rewrite(
                mp3, out,
                Id3.Tags(
                    title = entry.title,
                    artist = entry.artist,
                    durationMs = entry.durationSec.takeIf { it > 0 }?.times(1000),
                    cover = if (s.embedCover) cover else null,
                    tunzId = videoId,
                ),
            )
        }

        val stored = tracks.storeMp3(tagged, entry.artist, entry.title)
        tracks.upsert(
            TrackEntity(
                videoId = videoId,
                title = entry.title,
                artist = entry.artist,
                durationSec = entry.durationSec,
                contentUri = stored.uri.toString(),
                fileName = stored.displayName,
                sizeBytes = stored.size,
                thumbnailUrl = entry.thumbnailUrl ?: YoutubeLinks.thumbnail(videoId),
                coverPath = coverPath,
                addedAt = System.currentTimeMillis(),
            )
        )
        addToPlaylists(dao.get(videoId) ?: entry)
        dao.updateState(videoId, DownloadStatus.DONE, 1f, null)
    }

    private suspend fun addToPlaylists(entry: DownloadEntity) {
        entry.playlistIds.forEach { pid ->
            runCatching { playlists.addTrackAt(pid, videoId, entry.targetPosition) }
        }
    }

    private fun foregroundInfo(title: String, progress: Int, indeterminate: Boolean): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, TunzApp.CHANNEL_DOWNLOADS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(if (indeterminate && progress >= 100) "Conversion en MP3…" else "Téléchargement… $progress %")
            .setProgress(100, progress, indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openAppIntent())
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else ForegroundInfo(notificationId, notification)
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        applicationContext, 1,
        Intent(applicationContext, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_DOWNLOADS, true)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun notifyFailure(title: String, message: String) {
        val n: Notification = NotificationCompat.Builder(applicationContext, TunzApp.CHANNEL_DOWNLOADS)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle("Échec : $title")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setAutoCancel(true)
            .setContentIntent(openAppIntent())
            .build()
        runCatching { NotificationManagerCompat.from(applicationContext).notify(notificationId + 1, n) }
    }

    companion object {
        const val KEY_VIDEO_ID = "video_id"
        private const val TAG = "TunzDownload"
    }
}
