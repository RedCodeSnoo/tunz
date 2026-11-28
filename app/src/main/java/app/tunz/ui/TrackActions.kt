package app.tunz.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import app.tunz.core.Format
import app.tunz.core.Messenger
import app.tunz.core.YoutubeLinks
import app.tunz.data.db.TrackEntity
import app.tunz.data.download.DownloadRepository
import app.tunz.data.download.DownloadRequest
import app.tunz.data.download.EnqueueResult
import app.tunz.data.library.TrackRepository
import app.tunz.data.playlist.PlaylistRepository
import app.tunz.data.youtube.SearchItem
import app.tunz.player.Playable
import app.tunz.player.PlayerConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** Actions communes à tous les écrans (lecture, file, playlists, téléchargement, renommage…). */
@Singleton
class TrackActions @Inject constructor(
    val player: PlayerConnection,
    private val tracks: TrackRepository,
    private val playlists: PlaylistRepository,
    private val downloads: DownloadRepository,
    private val messenger: Messenger,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private fun launch(block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
            } catch (t: Throwable) {
                messenger.error(t)
            }
        }
    }

    // ---------- Lecture ----------

    fun play(list: List<TrackEntity>, index: Int = 0, shuffle: Boolean? = false) =
        player.play(list.map { Playable.from(it) }, index, shuffle)

    fun playNext(list: List<TrackEntity>) {
        player.playNext(list.map { Playable.from(it) })
        messenger.show(if (list.size == 1) "Sera lu ensuite" else "${Format.trackCount(list.size)} seront lus ensuite")
    }

    fun addToQueue(list: List<TrackEntity>) {
        player.addToQueue(list.map { Playable.from(it) })
        messenger.show(if (list.size == 1) "Ajouté à la file d'attente" else "${Format.trackCount(list.size)} ajoutés à la file")
    }

    /** Une vidéo déjà téléchargée est lue depuis le fichier local, sinon en streaming. */
    private suspend fun playableOf(video: SearchItem.Video): Playable =
        tracks.get(video.videoId)?.let { Playable.from(it) } ?: Playable.from(video)

    fun playVideos(videos: List<SearchItem.Video>, index: Int = 0, shuffle: Boolean? = null) = launch {
        player.play(videos.map { playableOf(it) }, index, shuffle)
    }

    fun playVideoNext(video: SearchItem.Video) = launch {
        player.playNext(listOf(playableOf(video)))
        messenger.show("Sera lu ensuite")
    }

    fun addVideoToQueue(video: SearchItem.Video) = launch {
        player.addToQueue(listOf(playableOf(video)))
        messenger.show("Ajouté à la file d'attente")
    }

    // ---------- Téléchargement ----------

    fun download(video: SearchItem.Video, playlistIds: List<Long> = emptyList(), title: String? = null, artist: String? = null) = launch {
        val result = downloads.enqueue(DownloadRequest.of(video, playlistIds, title = title, artist = artist))
        messenger.show(
            when (result) {
                EnqueueResult.QUEUED -> if (playlistIds.isEmpty()) "Téléchargement lancé" else "Téléchargement lancé, ajout à la playlist à la fin"
                EnqueueResult.ALREADY_QUEUED -> "Déjà dans la file de téléchargement"
                EnqueueResult.ALREADY_DOWNLOADED -> if (playlistIds.isEmpty()) "Déjà téléchargé : utilise « Ajouter à une playlist » dans le menu" else "Déjà téléchargé : ajouté à la playlist"
            }
        )
    }

    fun downloadPlayable(p: Playable) = launch {
        if (p.isLocal) {
            messenger.show("Ce morceau est déjà téléchargé")
            return@launch
        }
        val r = downloads.enqueue(DownloadRequest(p.videoId, p.title, p.artist, YoutubeLinks.thumbnail(p.videoId), p.durationSec))
        messenger.show(
            when (r) {
                EnqueueResult.QUEUED -> "Téléchargement lancé"
                EnqueueResult.ALREADY_QUEUED -> "Déjà en cours de téléchargement"
                EnqueueResult.ALREADY_DOWNLOADED -> "Déjà téléchargé"
            }
        )
    }

    // ---------- Bibliothèque ----------

    fun toggleFavorite(track: TrackEntity) = launch {
        tracks.setFavorite(track.videoId, !track.favorite)
        messenger.show(if (track.favorite) "Retiré des favoris" else "Ajouté aux favoris")
    }

    fun setFavorite(videoId: String, favorite: Boolean) = launch { tracks.setFavorite(videoId, favorite) }

    fun rename(track: TrackEntity, title: String, artist: String) = launch {
        val updated = tracks.rename(track.videoId, title, artist)
        player.updateMetadata(Playable.from(updated))
        messenger.show("Renommé : ${updated.fileName}")
    }

    fun delete(ids: List<String>, onDone: () -> Unit = {}) = launch {
        val n = tracks.delete(ids)
        messenger.show(if (n == 0) "Aucun morceau supprimé" else "${Format.trackCount(n)} supprimé${if (n > 1) "s" else ""}")
        onDone()
    }

    fun addToPlaylists(ids: List<String>, playlistIds: List<Long>) = launch {
        playlistIds.forEach { playlists.addTracks(it, ids) }
        messenger.show(if (playlistIds.size == 1) "Ajouté à la playlist" else "Ajouté à ${playlistIds.size} playlists")
    }

    fun saveQueueAsPlaylist(name: String) = launch {
        val items = player.currentQueue()
        val local = items.filter { it.isLocal }.map { it.videoId }
        if (local.isEmpty()) {
            messenger.show("Aucun morceau téléchargé dans la file : rien à enregistrer")
            return@launch
        }
        playlists.createWithTracks(name, local)
        val skipped = items.size - local.size
        messenger.show(if (skipped > 0) "Playlist créée ($skipped morceau(x) en ligne ignoré(s), télécharge-les d'abord)" else "Playlist « $name » créée")
    }

    fun openOnYoutube(context: Context, videoId: String) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(YoutubeLinks.videoUrl(videoId))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { messenger.show("Aucune app pour ouvrir le lien") }
    }
}
