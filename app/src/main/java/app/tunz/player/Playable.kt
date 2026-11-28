package app.tunz.player

import android.net.Uri
import android.os.Bundle
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import app.tunz.data.db.TrackEntity
import app.tunz.data.youtube.SearchItem
import app.tunz.data.youtube.StreamResolver
import kotlinx.serialization.Serializable
import java.io.File

/** Un élément jouable : morceau local (content://) ou en ligne (tunz://stream/<id>). */
@Serializable
data class Playable(
    val videoId: String,
    val title: String,
    val artist: String,
    val artwork: String?,
    val uri: String,
    val durationSec: Long,
) {
    val isLocal: Boolean get() = !uri.startsWith(StreamResolver.SCHEME + "://")

    fun toMediaItem(): MediaItem {
        val parsed = Uri.parse(uri)
        val artworkUri = artwork?.let { if (it.startsWith("/")) File(it).toUri() else Uri.parse(it) }
        return MediaItem.Builder()
            .setMediaId(videoId)
            .setUri(parsed)
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(parsed).build())
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(artist)
                    .setArtworkUri(artworkUri)
                    .setDurationMs(durationSec.takeIf { it > 0 }?.times(1000))
                    .setIsPlayable(true)
                    .setIsBrowsable(false)
                    .setExtras(Bundle().apply { putString(EXTRA_ARTWORK, artwork) })
                    .build()
            )
            .build()
    }

    companion object {
        const val EXTRA_ARTWORK = "tunz_artwork"

        fun from(track: TrackEntity) = Playable(
            videoId = track.videoId,
            title = track.title,
            artist = track.artist,
            artwork = track.artworkModel,
            uri = track.contentUri,
            durationSec = track.durationSec,
        )

        fun from(video: SearchItem.Video) = Playable(
            videoId = video.videoId,
            title = video.title,
            artist = video.artist,
            artwork = video.thumbnailUrl,
            uri = StreamResolver.streamUri(video.videoId).toString(),
            durationSec = video.durationSec,
        )

        fun from(item: MediaItem): Playable {
            val md = item.mediaMetadata
            val uri = item.localConfiguration?.uri ?: item.requestMetadata.mediaUri
            return Playable(
                videoId = item.mediaId,
                title = md.title?.toString().orEmpty(),
                artist = md.artist?.toString().orEmpty(),
                artwork = md.extras?.getString(EXTRA_ARTWORK) ?: md.artworkUri?.toString(),
                uri = uri?.toString() ?: StreamResolver.streamUri(item.mediaId).toString(),
                durationSec = (md.durationMs ?: 0L) / 1000,
            )
        }
    }
}
