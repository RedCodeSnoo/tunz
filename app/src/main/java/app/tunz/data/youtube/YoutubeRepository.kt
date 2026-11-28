package app.tunz.data.youtube

import app.tunz.core.ArtistNames
import app.tunz.core.YoutubeLinks
import app.tunz.data.db.SearchHistoryDao
import app.tunz.data.db.SearchHistoryEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import javax.inject.Inject
import javax.inject.Singleton

enum class SearchFilter { VIDEOS, PLAYLISTS }

sealed interface SearchItem {
    val key: String

    data class Video(
        val videoId: String,
        val title: String,
        val channel: String,
        val durationSec: Long,
        val thumbnailUrl: String,
    ) : SearchItem {
        override val key: String get() = "v:$videoId"
        val artist: String get() = ArtistNames.fromChannel(channel)
    }

    data class Playlist(
        val playlistId: String,
        val url: String,
        val title: String,
        val uploader: String,
        val count: Long,
        val thumbnailUrl: String?,
    ) : SearchItem {
        override val key: String get() = "p:$playlistId"
    }
}

data class SearchPage(
    val items: List<SearchItem>,
    val nextPage: Page?,
)

data class YoutubePlaylist(
    val id: String,
    val name: String,
    val uploader: String,
    val thumbnailUrl: String?,
    val videos: List<SearchItem.Video>,
)

@Singleton
class YoutubeRepository @Inject constructor(
    private val historyDao: SearchHistoryDao,
) {
    private val service = ServiceList.YouTube

    val history: Flow<List<String>> = historyDao.observe().map { list -> list.map { it.query } }

    suspend fun addToHistory(query: String) {
        val q = query.trim()
        if (q.isNotEmpty()) historyDao.upsert(SearchHistoryEntity(q, System.currentTimeMillis()))
    }

    suspend fun removeFromHistory(query: String) = historyDao.delete(query)
    suspend fun clearHistory() = historyDao.clear()

    suspend fun suggestions(query: String): List<String> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        runCatching { service.suggestionExtractor.suggestionList(query) }.getOrDefault(emptyList()).take(8)
    }

    private fun handler(query: String, filter: SearchFilter) =
        service.searchQHFactory.fromQuery(
            query,
            listOf(if (filter == SearchFilter.VIDEOS) YoutubeSearchQueryHandlerFactory.VIDEOS else YoutubeSearchQueryHandlerFactory.PLAYLISTS),
            "",
        )

    suspend fun search(query: String, filter: SearchFilter): SearchPage = withContext(Dispatchers.IO) {
        val info = SearchInfo.getInfo(service, handler(query, filter))
        SearchPage(info.relatedItems.mapNotNull { it.toSearchItem() }, info.nextPage?.takeIf { Page.isValid(it) })
    }

    suspend fun searchMore(query: String, filter: SearchFilter, page: Page): SearchPage = withContext(Dispatchers.IO) {
        val more = SearchInfo.getMoreItems(service, handler(query, filter), page)
        SearchPage(more.items.mapNotNull { it.toSearchItem() }, more.nextPage?.takeIf { Page.isValid(it) })
    }

    suspend fun video(videoId: String): SearchItem.Video = withContext(Dispatchers.IO) {
        val info = StreamInfo.getInfo(service, YoutubeLinks.videoUrl(videoId))
        SearchItem.Video(
            videoId = videoId,
            title = info.name,
            channel = info.uploaderName.orEmpty(),
            durationSec = info.duration,
            thumbnailUrl = YoutubeLinks.thumbnail(videoId),
        )
    }

    /** Récupère une playlist YouTube entière (toutes les pages, limite de sécurité à 1000 vidéos). */
    suspend fun playlist(playlistId: String): YoutubePlaylist = withContext(Dispatchers.IO) {
        val url = YoutubeLinks.playlistUrl(playlistId)
        val info = PlaylistInfo.getInfo(service, url)
        val videos = info.relatedItems.mapNotNull { it.toVideo() }.toMutableList()
        var next = info.nextPage
        while (next != null && Page.isValid(next) && videos.size < 1000) {
            val page = PlaylistInfo.getMoreItems(service, url, next)
            videos += page.items.mapNotNull { it.toVideo() }
            next = page.nextPage
        }
        YoutubePlaylist(
            id = playlistId,
            name = info.name,
            uploader = info.uploaderName.orEmpty(),
            thumbnailUrl = info.thumbnails.maxByOrNull { it.width }?.url ?: videos.firstOrNull()?.thumbnailUrl,
            videos = videos.distinctBy { it.videoId },
        )
    }

    private fun InfoItem.toSearchItem(): SearchItem? = when (this) {
        is StreamInfoItem -> toVideo()
        is PlaylistInfoItem -> {
            val id = runCatching { service.playlistLHFactory.getId(url) }.getOrNull()
            id?.let {
                SearchItem.Playlist(
                    playlistId = it,
                    url = url,
                    title = name,
                    uploader = uploaderName.orEmpty(),
                    count = streamCount,
                    thumbnailUrl = thumbnails.maxByOrNull { img -> img.width }?.url,
                )
            }
        }
        else -> null
    }

    private fun StreamInfoItem.toVideo(): SearchItem.Video? {
        if (streamType == StreamType.LIVE_STREAM || streamType == StreamType.AUDIO_LIVE_STREAM) return null
        val id = runCatching { service.streamLHFactory.getId(url) }.getOrNull() ?: return null
        return SearchItem.Video(
            videoId = id,
            title = name,
            channel = uploaderName.orEmpty(),
            durationSec = duration,
            thumbnailUrl = YoutubeLinks.thumbnail(id),
        )
    }
}
