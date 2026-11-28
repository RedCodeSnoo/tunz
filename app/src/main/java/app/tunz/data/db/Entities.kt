package app.tunz.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** Un morceau téléchargé, identifié par l'ID de la vidéo YouTube (pas de doublons). */
@Entity(tableName = "tracks")
data class TrackEntity(
    @PrimaryKey val videoId: String,
    val title: String,
    val artist: String,
    val durationSec: Long,
    val contentUri: String,
    val fileName: String,
    val sizeBytes: Long,
    val thumbnailUrl: String?,
    val coverPath: String?,
    val addedAt: Long,
    val playCount: Int = 0,
    val lastPlayedAt: Long? = null,
    val favorite: Boolean = false,
) {
    val artworkModel: String? get() = coverPath ?: thumbnailUrl
}

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String? = null,
    val coverPath: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

/** Lien morceau ↔ playlist, avec l'ordre dans la playlist. */
@Entity(
    tableName = "playlist_tracks",
    primaryKeys = ["playlistId", "videoId"],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["videoId"],
            childColumns = ["videoId"],
            onDelete = ForeignKey.CASCADE,
            onUpdate = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("videoId")],
)
data class PlaylistTrackEntity(
    val playlistId: Long,
    val videoId: String,
    val position: Int,
)

@Entity(tableName = "search_history")
data class SearchHistoryEntity(
    @PrimaryKey val query: String,
    val timestamp: Long,
)

enum class DownloadStatus { QUEUED, RUNNING, CONVERTING, DONE, FAILED, CANCELED }

@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey val videoId: String,
    val title: String,
    val artist: String,
    val thumbnailUrl: String?,
    val durationSec: Long,
    val status: DownloadStatus,
    val progress: Float = 0f,
    val error: String? = null,
    /** Playlists locales où ranger le morceau une fois téléchargé, séparées par des virgules. */
    val targetPlaylistIds: String? = null,
    /** Position voulue dans la playlist cible (téléchargement d'une playlist YouTube). */
    val targetPosition: Int? = null,
    val createdAt: Long = System.currentTimeMillis(),
) {
    val isActive: Boolean
        get() = status == DownloadStatus.QUEUED || status == DownloadStatus.RUNNING || status == DownloadStatus.CONVERTING

    val playlistIds: List<Long>
        get() = targetPlaylistIds?.split(',')?.mapNotNull { it.trim().toLongOrNull() }.orEmpty()
}

data class PlaylistSummary(
    val id: Long,
    val name: String,
    val description: String?,
    val coverPath: String?,
    val trackCount: Int,
    val totalDurationSec: Long,
)

data class PlaylistCoverRow(
    val playlistId: Long,
    val coverPath: String?,
    val thumbnailUrl: String?,
)
