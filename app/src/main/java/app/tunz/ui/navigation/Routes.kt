package app.tunz.ui.navigation

import kotlinx.serialization.Serializable

@Serializable data object SearchRoute
@Serializable data object LibraryRoute
@Serializable data object PlaylistsRoute
@Serializable data object DownloadsRoute
@Serializable data object SettingsRoute
@Serializable data object PlayerRoute
@Serializable data object QueueRoute
@Serializable data object UpdateRoute

/** id > 0 : playlist locale. id < 0 : playlist automatique (voir [AutoPlaylist]). */
@Serializable data class PlaylistDetailRoute(val id: Long)

@Serializable data class YoutubePlaylistRoute(val playlistId: String)

@Serializable data class AddTracksRoute(val playlistId: Long)

enum class AutoPlaylist(val id: Long, val title: String) {
    FAVORITES(-1, "Favoris"),
    MOST_PLAYED(-2, "Les plus écoutés"),
    RECENT(-3, "Ajouts récents");

    companion object {
        fun of(id: Long) = entries.firstOrNull { it.id == id }
    }
}
