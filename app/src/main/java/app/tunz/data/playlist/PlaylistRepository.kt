package app.tunz.data.playlist

import android.net.Uri
import androidx.room.withTransaction
import app.tunz.data.db.PlaylistDao
import app.tunz.data.db.PlaylistEntity
import app.tunz.data.db.PlaylistSummary
import app.tunz.data.db.PlaylistTrackEntity
import app.tunz.data.db.TrackEntity
import app.tunz.data.db.TunzDatabase
import app.tunz.data.library.Covers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import javax.inject.Inject
import javax.inject.Singleton

data class PlaylistCard(
    val summary: PlaylistSummary,
    /** Jusqu'à 4 pochettes pour la mosaïque automatique. */
    val mosaic: List<String>,
)

@Singleton
class PlaylistRepository @Inject constructor(
    private val db: TunzDatabase,
    private val covers: Covers,
) {
    private val dao: PlaylistDao = db.playlistDao()

    val playlists: Flow<List<PlaylistCard>> = combine(dao.observeSummaries(), dao.observeCoverRows()) { summaries, rows ->
        val byPlaylist = rows.groupBy { it.playlistId }
        summaries.map { s ->
            PlaylistCard(
                summary = s,
                mosaic = byPlaylist[s.id].orEmpty().mapNotNull { it.coverPath ?: it.thumbnailUrl }.take(4),
            )
        }
    }

    fun observe(id: Long): Flow<PlaylistEntity?> = dao.observe(id)
    fun observeTracks(id: Long): Flow<List<TrackEntity>> = dao.observeTracks(id)
    suspend fun getTracks(id: Long): List<TrackEntity> = dao.getTracks(id)
    suspend fun getAll(): List<PlaylistEntity> = dao.getAll()
    suspend fun get(id: Long): PlaylistEntity? = dao.get(id)

    suspend fun create(name: String, description: String? = null): Long =
        dao.insert(PlaylistEntity(name = name.trim().ifBlank { "Nouvelle playlist" }, description = description?.trim()?.ifBlank { null }))

    /** Renvoie la playlist portant ce nom, ou la crée. */
    suspend fun findOrCreate(name: String): Long = dao.findByName(name.trim())?.id ?: create(name)

    suspend fun updateInfo(id: Long, name: String, description: String?) =
        dao.updateInfo(id, name.trim().ifBlank { "Sans nom" }, description?.trim()?.ifBlank { null })

    suspend fun setCover(id: Long, uri: Uri?): Boolean {
        if (uri == null) {
            dao.updateCover(id, null)
            return true
        }
        val path = covers.savePlaylistCover(id, uri) ?: return false
        dao.updateCover(id, path)
        return true
    }

    suspend fun delete(id: Long) = dao.delete(id)

    suspend fun duplicate(id: Long): Long = db.withTransaction {
        val src = dao.get(id) ?: return@withTransaction -1L
        val newId = dao.insert(src.copy(id = 0, name = "${src.name} (copie)", createdAt = System.currentTimeMillis()))
        dao.insertEntries(dao.getEntries(id).map { it.copy(playlistId = newId) })
        newId
    }

    suspend fun addTracks(playlistId: Long, videoIds: List<String>) = dao.addTracks(playlistId, videoIds)

    /** Ajoute un morceau à une position précise (téléchargement d'une playlist YouTube dans l'ordre). */
    suspend fun addTrackAt(playlistId: Long, videoId: String, position: Int?) {
        if (position == null) dao.addTracks(playlistId, listOf(videoId))
        else dao.insertEntries(listOf(PlaylistTrackEntity(playlistId, videoId, position)))
    }

    suspend fun removeTracks(playlistId: Long, videoIds: List<String>) = dao.removeEntries(playlistId, videoIds)

    suspend fun reorder(playlistId: Long, orderedIds: List<String>) = dao.reorder(playlistId, orderedIds)

    suspend fun createWithTracks(name: String, videoIds: List<String>): Long = db.withTransaction {
        val id = create(name)
        dao.addTracks(id, videoIds)
        id
    }
}
