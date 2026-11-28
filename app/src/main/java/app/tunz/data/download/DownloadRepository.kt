package app.tunz.data.download

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import app.tunz.core.Messenger
import app.tunz.data.db.DownloadDao
import app.tunz.data.db.DownloadEntity
import app.tunz.data.db.DownloadStatus
import app.tunz.data.library.TrackRepository
import app.tunz.data.playlist.PlaylistRepository
import app.tunz.data.settings.SettingsRepository
import app.tunz.data.youtube.SearchItem
import com.yausername.youtubedl_android.YoutubeDL
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** Ce qu'il faut savoir pour télécharger une vidéo. */
data class DownloadRequest(
    val videoId: String,
    val title: String,
    val artist: String,
    val thumbnailUrl: String?,
    val durationSec: Long,
    val playlistIds: List<Long> = emptyList(),
    val position: Int? = null,
) {
    companion object {
        fun of(v: SearchItem.Video, playlistIds: List<Long> = emptyList(), position: Int? = null, title: String? = null, artist: String? = null) =
            DownloadRequest(
                videoId = v.videoId,
                title = title?.takeIf { it.isNotBlank() } ?: app.tunz.core.ArtistNames.cleanTitle(v.title, artist?.takeIf { it.isNotBlank() } ?: v.artist),
                artist = artist?.takeIf { it.isNotBlank() } ?: v.artist,
                thumbnailUrl = v.thumbnailUrl,
                durationSec = v.durationSec,
                playlistIds = playlistIds,
                position = position,
            )
    }
}

enum class EnqueueResult { QUEUED, ALREADY_DOWNLOADED, ALREADY_QUEUED }

@Singleton
class DownloadRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: DownloadDao,
    private val tracks: TrackRepository,
    private val playlists: PlaylistRepository,
    private val settings: SettingsRepository,
    private val messenger: Messenger,
) {
    private val workManager get() = WorkManager.getInstance(context)

    val downloads: Flow<List<DownloadEntity>> = dao.observeAll()
    val active: Flow<Map<String, DownloadEntity>> = dao.observeAll().map { list -> list.filter { it.isActive || it.status == DownloadStatus.FAILED }.associateBy { it.videoId } }

    /**
     * Met une vidéo dans la file. Si elle est déjà téléchargée, on ne la retélécharge pas :
     * on l'ajoute directement aux playlists demandées.
     */
    suspend fun enqueue(request: DownloadRequest, notify: Boolean = true): EnqueueResult {
        if (tracks.get(request.videoId) != null) {
            request.playlistIds.forEach { playlists.addTrackAt(it, request.videoId, request.position) }
            return EnqueueResult.ALREADY_DOWNLOADED
        }
        val existing = dao.get(request.videoId)
        if (existing != null && existing.isActive) {
            if (request.playlistIds.isNotEmpty()) {
                val merged = (existing.playlistIds + request.playlistIds).distinct()
                dao.upsert(existing.copy(targetPlaylistIds = merged.joinToString(","), targetPosition = request.position ?: existing.targetPosition))
            }
            return EnqueueResult.ALREADY_QUEUED
        }
        dao.upsert(
            DownloadEntity(
                videoId = request.videoId,
                title = request.title,
                artist = request.artist,
                thumbnailUrl = request.thumbnailUrl,
                durationSec = request.durationSec,
                status = DownloadStatus.QUEUED,
                targetPlaylistIds = request.playlistIds.takeIf { it.isNotEmpty() }?.joinToString(","),
                targetPosition = request.position,
            )
        )
        schedule(request.videoId, ExistingWorkPolicy.REPLACE)
        if (notify && settings.current().wifiOnly && !app.tunz.core.Network.isUnmetered(context)) {
            messenger.show("Téléchargement en attente du Wi-Fi (option « Wi-Fi seulement »).")
        }
        return EnqueueResult.QUEUED
    }

    private suspend fun schedule(videoId: String, policy: ExistingWorkPolicy) {
        val wifiOnly = settings.current().wifiOnly
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(workDataOf(DownloadWorker.KEY_VIDEO_ID to videoId))
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                    .build()
            )
            .addTag(TAG)
            .build()
        workManager.enqueueUniqueWork(workName(videoId), policy, request)
    }

    suspend fun retry(videoId: String) {
        val d = dao.get(videoId) ?: return
        dao.updateState(videoId, DownloadStatus.QUEUED, 0f, null)
        if (d.status == DownloadStatus.FAILED || d.status == DownloadStatus.CANCELED || d.status == DownloadStatus.DONE) {
            schedule(videoId, ExistingWorkPolicy.REPLACE)
        }
    }

    suspend fun cancel(videoId: String) {
        workManager.cancelUniqueWork(workName(videoId))
        runCatching { YoutubeDL.getInstance().destroyProcessById(videoId) }
        dao.updateState(videoId, DownloadStatus.CANCELED, 0f, null)
    }

    suspend fun remove(videoId: String) {
        val d = dao.get(videoId)
        if (d != null && d.isActive) cancel(videoId)
        dao.delete(videoId)
    }

    suspend fun clearFinished() = dao.clearFinished()

    /** Replanifie les téléchargements en attente (ex. après changement de l'option Wi-Fi). */
    suspend fun rescheduleActive() {
        dao.getActive().filter { it.status == DownloadStatus.QUEUED }.forEach { schedule(it.videoId, ExistingWorkPolicy.REPLACE) }
    }

    companion object {
        const val TAG = "tunz_download"
        fun workName(videoId: String) = "download_$videoId"
    }
}
