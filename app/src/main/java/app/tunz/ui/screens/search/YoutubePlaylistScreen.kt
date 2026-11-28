package app.tunz.ui.screens.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.tunz.core.ErrorMessages
import app.tunz.core.Format
import app.tunz.core.Messenger
import app.tunz.data.download.DownloadRepository
import app.tunz.data.download.DownloadRequest
import app.tunz.data.library.TrackRepository
import app.tunz.data.playlist.PlaylistRepository
import app.tunz.data.youtube.YoutubePlaylist
import app.tunz.data.youtube.YoutubeRepository
import app.tunz.ui.TrackActions
import app.tunz.ui.components.Artwork
import app.tunz.ui.components.MenuAction
import app.tunz.ui.components.VideoRow
import app.tunz.ui.navigation.YoutubePlaylistRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class YtPlaylistState(
    val loading: Boolean = true,
    val playlist: YoutubePlaylist? = null,
    val error: String? = null,
)

@HiltViewModel
class YoutubePlaylistViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val youtube: YoutubeRepository,
    private val playlists: PlaylistRepository,
    private val downloads: DownloadRepository,
    private val messenger: Messenger,
    tracks: TrackRepository,
    val actions: TrackActions,
) : ViewModel() {
    private val playlistId = savedStateHandle.toRoute<YoutubePlaylistRoute>().playlistId
    private val _state = MutableStateFlow(YtPlaylistState())
    val state = _state.asStateFlow()
    val downloaded = tracks.downloadedIds.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())
    val activeDownloads = downloads.active.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    init { load() }

    fun load() {
        _state.value = YtPlaylistState(loading = true)
        viewModelScope.launch {
            _state.value = try {
                YtPlaylistState(loading = false, playlist = youtube.playlist(playlistId))
            } catch (t: Throwable) {
                YtPlaylistState(loading = false, error = ErrorMessages.from(t))
            }
        }
    }

    /** Télécharge toute la playlist et crée une playlist locale du même nom, dans le même ordre. */
    fun downloadAll() {
        val pl = _state.value.playlist ?: return
        viewModelScope.launch {
            try {
                val localId = playlists.findOrCreate(pl.name)
                pl.videos.forEachIndexed { index, v ->
                    downloads.enqueue(DownloadRequest.of(v, listOf(localId), position = index), notify = false)
                }
                messenger.show("${Format.trackCount(pl.videos.size)} en file · playlist « ${pl.name} » créée")
            } catch (t: Throwable) {
                messenger.error(t)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YoutubePlaylistScreen(viewModel: YoutubePlaylistViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val downloaded by viewModel.downloaded.collectAsStateWithLifecycle()
    val active by viewModel.activeDownloads.collectAsStateWithLifecycle()
    val context = LocalContext.current

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(state.playlist?.name ?: "Playlist YouTube", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") } },
        )
        when {
            state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            state.error != null -> ErrorBox(state.error!!, viewModel::load)
            state.playlist != null -> {
                val pl = state.playlist!!
                LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
                    item {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Artwork(pl.thumbnailUrl, size = 96.dp)
                            Spacer(Modifier.width(16.dp))
                            Column {
                                Text(pl.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text("${pl.uploader} · ${Format.trackCount(pl.videos.size)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = viewModel::downloadAll, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Default.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Tout télécharger")
                            }
                            FilledTonalButton(onClick = { viewModel.actions.playVideos(pl.videos, 0, shuffle = false) }) {
                                Icon(Icons.Default.PlayArrow, "Écouter")
                            }
                            FilledTonalButton(onClick = { viewModel.actions.playVideos(pl.videos, 0, shuffle = true) }) {
                                Icon(Icons.Default.Shuffle, "Aléatoire")
                            }
                        }
                        Spacer(Modifier.size(8.dp))
                    }
                    itemsIndexed(pl.videos, key = { _, v -> v.videoId }) { index, v ->
                        VideoRow(
                            video = v,
                            downloaded = v.videoId in downloaded,
                            download = active[v.videoId],
                            onPlay = { viewModel.actions.playVideos(pl.videos, index) },
                            onDownload = { viewModel.actions.download(v) },
                            actions = listOf(
                                MenuAction("Lire ensuite") { viewModel.actions.playVideoNext(v) },
                                MenuAction("Ajouter à la file d'attente") { viewModel.actions.addVideoToQueue(v) },
                                MenuAction("Ouvrir sur YouTube") { viewModel.actions.openOnYoutube(context, v.videoId) },
                            ),
                        )
                    }
                }
            }
        }
    }
}
