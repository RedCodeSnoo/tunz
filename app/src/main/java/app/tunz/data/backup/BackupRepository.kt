package app.tunz.data.backup

import android.content.Context
import android.net.Uri
import app.tunz.core.UserFacingException
import app.tunz.core.YoutubeLinks
import app.tunz.data.download.DownloadRepository
import app.tunz.data.download.DownloadRequest
import app.tunz.data.library.TrackRepository
import app.tunz.data.playlist.PlaylistRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class BackupTrack(
    val videoId: String,
    val title: String,
    val artist: String,
    val durationSec: Long = 0,
    val favorite: Boolean = false,
    val playCount: Int = 0,
)

@Serializable
data class BackupPlaylist(
    val name: String,
    val description: String? = null,
    val videoIds: List<String>,
)

@Serializable
data class Backup(
    val app: String = "Tunz",
    val version: Int = 1,
    val exportedAt: Long = System.currentTimeMillis(),
    val tracks: List<BackupTrack>,
    val playlists: List<BackupPlaylist>,
)

data class ImportReport(
    val playlists: Int,
    val missing: List<BackupTrack>,
    /** Pour chaque morceau manquant : playlists cibles et positions. */
    val missingTargets: Map<String, List<Pair<Long, Int>>>,
)

/** Export / import de la bibliothèque et des playlists (fichier JSON). */
@Singleton
class BackupRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val tracks: TrackRepository,
    private val playlists: PlaylistRepository,
    private val downloads: DownloadRepository,
) {
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true }

    suspend fun export(uri: Uri): Int = withContext(Dispatchers.IO) {
        val all = tracks.getAll()
        val pls = playlists.getAll().map { p ->
            BackupPlaylist(p.name, p.description, playlists.getTracks(p.id).map { it.videoId })
        }
        val backup = Backup(
            tracks = all.map { BackupTrack(it.videoId, it.title, it.artist, it.durationSec, it.favorite, it.playCount) },
            playlists = pls,
        )
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(json.encodeToString(Backup.serializer(), backup).toByteArray()) }
            ?: throw UserFacingException("Impossible d'écrire le fichier d'export.")
        pls.size
    }

    suspend fun import(uri: Uri): ImportReport = withContext(Dispatchers.IO) {
        val text = context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }
            ?: throw UserFacingException("Impossible de lire le fichier.")
        val backup = runCatching { json.decodeFromString(Backup.serializer(), text) }
            .getOrElse { throw UserFacingException("Ce fichier n'est pas une sauvegarde Tunz valide.") }

        val local = tracks.getAll().associateBy { it.videoId }
        backup.tracks.forEach { t -> if (local.containsKey(t.videoId)) tracks.mergeStats(t.videoId, t.favorite, t.playCount) }

        val missingTargets = mutableMapOf<String, MutableList<Pair<Long, Int>>>()
        backup.playlists.forEach { bp ->
            val id = playlists.findOrCreate(bp.name)
            if (bp.description != null) {
                val current = playlists.get(id)
                if (current?.description.isNullOrBlank()) playlists.updateInfo(id, current?.name ?: bp.name, bp.description)
            }
            val existing = playlists.getTracks(id).map { it.videoId }.toSet()
            val present = bp.videoIds.filter { local.containsKey(it) && it !in existing }
            playlists.addTracks(id, present)
            bp.videoIds.forEachIndexed { index, vid ->
                if (!local.containsKey(vid)) missingTargets.getOrPut(vid) { mutableListOf() } += id to (10_000 + index)
            }
        }
        val known = backup.tracks.associateBy { it.videoId }
        val missing = (backup.tracks.map { it.videoId } + missingTargets.keys).distinct()
            .filter { !local.containsKey(it) }
            .map { known[it] ?: BackupTrack(it, it, "Artiste inconnu") }
        ImportReport(backup.playlists.size, missing, missingTargets)
    }

    /** Télécharge les morceaux de la sauvegarde absents du téléphone, et les range dans leurs playlists. */
    suspend fun downloadMissing(report: ImportReport): Int {
        var n = 0
        report.missing.filter { !it.videoId.startsWith("local_") }.forEach { t ->
            val targets = report.missingTargets[t.videoId].orEmpty()
            downloads.enqueue(
                DownloadRequest(
                    videoId = t.videoId,
                    title = t.title,
                    artist = t.artist,
                    thumbnailUrl = YoutubeLinks.thumbnail(t.videoId),
                    durationSec = t.durationSec,
                    playlistIds = targets.map { it.first },
                    position = targets.firstOrNull()?.second,
                ),
                notify = false,
            )
            n++
        }
        return n
    }
}
