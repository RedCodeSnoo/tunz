package app.tunz.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface TrackDao {
    @Query("SELECT * FROM tracks ORDER BY addedAt DESC")
    fun observeAll(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks")
    suspend fun getAll(): List<TrackEntity>

    @Query("SELECT videoId FROM tracks")
    fun observeIds(): Flow<List<String>>

    @Query("SELECT * FROM tracks WHERE favorite = 1 ORDER BY title COLLATE NOCASE")
    fun observeFavorites(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE playCount > 0 ORDER BY playCount DESC, lastPlayedAt DESC LIMIT 100")
    fun observeMostPlayed(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks ORDER BY addedAt DESC LIMIT 50")
    fun observeRecent(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE videoId = :id")
    suspend fun get(id: String): TrackEntity?

    @Query("SELECT * FROM tracks WHERE videoId = :id")
    fun observe(id: String): Flow<TrackEntity?>

    @Query("SELECT * FROM tracks WHERE videoId IN (:ids)")
    suspend fun getMany(ids: List<String>): List<TrackEntity>

    @Upsert
    suspend fun upsert(track: TrackEntity)

    @Query("DELETE FROM tracks WHERE videoId IN (:ids)")
    suspend fun delete(ids: List<String>)

    @Query("UPDATE tracks SET playCount = playCount + 1, lastPlayedAt = :now WHERE videoId = :id")
    suspend fun incrementPlayCount(id: String, now: Long)

    @Query("UPDATE tracks SET favorite = :favorite WHERE videoId = :id")
    suspend fun setFavorite(id: String, favorite: Boolean)

    @Query("UPDATE tracks SET title = :title, artist = :artist, fileName = :fileName WHERE videoId = :id")
    suspend fun rename(id: String, title: String, artist: String, fileName: String)

    @Query("UPDATE tracks SET favorite = :favorite, playCount = MAX(playCount, :playCount) WHERE videoId = :id")
    suspend fun mergeStats(id: String, favorite: Boolean, playCount: Int)
}

@Dao
interface PlaylistDao {
    @Query(
        """
        SELECT p.id, p.name, p.description, p.coverPath,
               COUNT(t.videoId) AS trackCount,
               COALESCE(SUM(t.durationSec), 0) AS totalDurationSec
        FROM playlists p
        LEFT JOIN playlist_tracks pt ON pt.playlistId = p.id
        LEFT JOIN tracks t ON t.videoId = pt.videoId
        GROUP BY p.id
        ORDER BY p.name COLLATE NOCASE
        """
    )
    fun observeSummaries(): Flow<List<PlaylistSummary>>

    @Query(
        """
        SELECT pt.playlistId, t.coverPath, t.thumbnailUrl
        FROM playlist_tracks pt JOIN tracks t ON t.videoId = pt.videoId
        ORDER BY pt.playlistId, pt.position
        """
    )
    fun observeCoverRows(): Flow<List<PlaylistCoverRow>>

    @Query("SELECT * FROM playlists ORDER BY name COLLATE NOCASE")
    suspend fun getAll(): List<PlaylistEntity>

    @Query("SELECT * FROM playlists WHERE id = :id")
    fun observe(id: Long): Flow<PlaylistEntity?>

    @Query("SELECT * FROM playlists WHERE id = :id")
    suspend fun get(id: Long): PlaylistEntity?

    @Query("SELECT * FROM playlists WHERE name = :name LIMIT 1")
    suspend fun findByName(name: String): PlaylistEntity?

    @Insert
    suspend fun insert(playlist: PlaylistEntity): Long

    @Query("UPDATE playlists SET name = :name, description = :description WHERE id = :id")
    suspend fun updateInfo(id: Long, name: String, description: String?)

    @Query("UPDATE playlists SET coverPath = :coverPath WHERE id = :id")
    suspend fun updateCover(id: Long, coverPath: String?)

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun delete(id: Long)

    @Query(
        """
        SELECT t.* FROM tracks t JOIN playlist_tracks pt ON pt.videoId = t.videoId
        WHERE pt.playlistId = :playlistId ORDER BY pt.position
        """
    )
    fun observeTracks(playlistId: Long): Flow<List<TrackEntity>>

    @Query(
        """
        SELECT t.* FROM tracks t JOIN playlist_tracks pt ON pt.videoId = t.videoId
        WHERE pt.playlistId = :playlistId ORDER BY pt.position
        """
    )
    suspend fun getTracks(playlistId: Long): List<TrackEntity>

    @Query("SELECT * FROM playlist_tracks WHERE playlistId = :playlistId ORDER BY position")
    suspend fun getEntries(playlistId: Long): List<PlaylistTrackEntity>

    @Query("SELECT COALESCE(MAX(position), -1) FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun maxPosition(playlistId: Long): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertEntries(entries: List<PlaylistTrackEntity>)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId AND videoId IN (:videoIds)")
    suspend fun removeEntries(playlistId: Long, videoIds: List<String>)

    @Query("UPDATE playlist_tracks SET position = :position WHERE playlistId = :playlistId AND videoId = :videoId")
    suspend fun setPosition(playlistId: Long, videoId: String, position: Int)

    @Transaction
    suspend fun addTracks(playlistId: Long, videoIds: List<String>) {
        var pos = maxPosition(playlistId) + 1
        insertEntries(videoIds.distinct().map { PlaylistTrackEntity(playlistId, it, pos++) })
    }

    @Transaction
    suspend fun reorder(playlistId: Long, orderedIds: List<String>) {
        orderedIds.forEachIndexed { index, id -> setPosition(playlistId, id, index) }
    }
}

@Dao
interface SearchHistoryDao {
    @Query("SELECT * FROM search_history ORDER BY timestamp DESC LIMIT 30")
    fun observe(): Flow<List<SearchHistoryEntity>>

    @Upsert
    suspend fun upsert(entry: SearchHistoryEntity)

    @Query("DELETE FROM search_history WHERE `query` = :query")
    suspend fun delete(query: String)

    @Query("DELETE FROM search_history")
    suspend fun clear()
}

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE videoId = :id")
    suspend fun get(id: String): DownloadEntity?

    @Upsert
    suspend fun upsert(entity: DownloadEntity)

    @Query("UPDATE downloads SET status = :status, progress = :progress, error = :error WHERE videoId = :id")
    suspend fun updateState(id: String, status: DownloadStatus, progress: Float, error: String?)

    @Query("DELETE FROM downloads WHERE videoId = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM downloads WHERE status IN ('DONE', 'CANCELED')")
    suspend fun clearFinished()

    @Query("SELECT * FROM downloads WHERE status IN ('QUEUED', 'RUNNING', 'CONVERTING')")
    suspend fun getActive(): List<DownloadEntity>
}
