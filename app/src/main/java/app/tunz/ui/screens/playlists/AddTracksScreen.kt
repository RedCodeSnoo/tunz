package app.tunz.ui.screens.playlists

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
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
import app.tunz.core.YoutubeLink
import app.tunz.core.YoutubeLinks
import app.tunz.data.db.TrackEntity
import app.tunz.data.download.DownloadRepository
import app.tunz.data.download.DownloadRequest
import app.tunz.data.library.TrackRepository
import app.tunz.data.playlist.PlaylistRepository
import app.tunz.data.youtube.SearchFilter
import app.tunz.data.youtube.SearchItem
import app.tunz.data.youtube.YoutubeRepository
import app.tunz.ui.components.Artwork
import app.tunz.ui.navigation.AddTracksRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.Normalizer
import javax.inject.Inject

data class YtSearchState(
    val query: String = "",
    val loading: Boolean = false,
    val results: List<SearchItem.Video> = emptyList(),
    val error: String? = null,
    /** Nom de la playlist YouTube chargée depuis un lien, le cas échéant. */
    val playlistName: String? = null,
)

/** Ajout de plusieurs morceaux d'un coup dans une playlist : depuis la bibliothèque ou YouTube. */
@HiltViewModel
class AddTracksViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val playlists: PlaylistRepository,
    private val youtube: YoutubeRepository,
    private val downloads: DownloadRepository,
    private val messenger: Messenger,
    tracks: TrackRepository,
) : ViewModel() {
    val playlistId: Long = savedStateHandle.toRoute<AddTracksRoute>().playlistId

    val playlistName = playlists.observe(playlistId).stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val inPlaylist = playlists.observeTracks(playlistId)
    val filter = MutableStateFlow("")
    val selectedLocal = MutableStateFlow<Set<String>>(emptySet())
    val selectedVideos = MutableStateFlow<Set<String>>(emptySet())
    val tab = MutableStateFlow(0)

    /** Morceaux de la bibliothèque, ceux déjà présents dans la playlist sont signalés. */
    val library: StateFlow<List<Pair<TrackEntity, Boolean>>> = combine(tracks.tracks, inPlaylist, filter) { all, current, f ->
        val present = current.map { it.videoId }.toSet()
        val needle = norm(f)
        all.filter { needle.isEmpty() || norm(it.title).contains(needle) || norm(it.artist).contains(needle) }
            .map { it to (it.videoId in present) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val downloaded = tracks.downloadedIds.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())
    val presentIds = combine(inPlaylist, MutableStateFlow(Unit)) { list, _ -> list.map { it.videoId }.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    private val _yt = MutableStateFlow(YtSearchState())
    val yt: StateFlow<YtSearchState> = _yt
    private var searchJob: Job? = null

    private fun norm(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").trim()

    fun toggleLocal(id: String) = selectedLocal.update { if (id in it) it - id else it + id }
    fun toggleVideo(id: String) = selectedVideos.update { if (id in it) it - id else it + id }
    fun selectAllLocal() = selectedLocal.update { library.value.filter { !it.second }.map { it.first.videoId }.toSet() }
    fun selectAllVideos() = selectedVideos.update { _yt.value.results.map { it.videoId }.toSet() - presentIds.value }
    fun clearSelection() {
        if (tab.value == 0) selectedLocal.value = emptySet() else selectedVideos.value = emptySet()
    }

    fun onYtQuery(q: String) = _yt.update { it.copy(query = q) }

    /** Recherche YouTube, ou chargement d'une playlist YouTube si on colle son lien. */
    fun searchYoutube() {
        val q = _yt.value.query.trim()
        if (q.isEmpty()) return
        searchJob?.cancel()
        _yt.update { it.copy(loading = true, error = null, results = emptyList(), playlistName = null) }
        searchJob = viewModelScope.launch {
            try {
                when (val link = YoutubeLinks.parse(q)) {
                    is YoutubeLink.Playlist -> {
                        val pl = youtube.playlist(link.id)
                        _yt.update { it.copy(loading = false, results = pl.videos, playlistName = pl.name) }
                        selectedVideos.value = pl.videos.map { it.videoId }.toSet() - presentIds.value
                    }
                    is YoutubeLink.Video -> _yt.update { it.copy(loading = false, results = listOf(youtube.video(link.id))) }
                    null -> {
                        val page = youtube.search(q, SearchFilter.VIDEOS)
                        _yt.update { it.copy(loading = false, results = page.items.filterIsInstance<SearchItem.Video>()) }
                    }
                }
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                _yt.update { it.copy(loading = false, error = ErrorMessages.from(t)) }
            }
        }
    }

    /** Ajoute la sélection : morceaux locaux tout de suite, vidéos après téléchargement. */
    fun confirm(onDone: () -> Unit) {
        viewModelScope.launch {
            try {
                val local = selectedLocal.value.toList()
                val videos = _yt.value.results.filter { it.videoId in selectedVideos.value }
                // On garde l'ordre d'affichage pour les morceaux locaux
                val ordered = library.value.map { it.first.videoId }.filter { it in local }
                if (ordered.isNotEmpty()) playlists.addTracks(playlistId, ordered)
                var queued = 0
                var already = 0
                videos.forEach { v ->
                    when (downloads.enqueue(DownloadRequest.of(v, listOf(playlistId)), notify = false)) {
                        app.tunz.data.download.EnqueueResult.ALREADY_DOWNLOADED -> already++
                        else -> queued++
                    }
                }
                messenger.show(
                    buildList {
                        val added = ordered.size + already
                        if (added > 0) add("${Format.trackCount(added)} ajouté${if (added > 1) "s" else ""}")
                        if (queued > 0) add("$queued en téléchargement, ajout automatique à la fin")
                    }.joinToString(" · ").ifEmpty { "Rien à ajouter" }
                )
                onDone()
            } catch (t: Throwable) {
                messenger.error(t)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddTracksScreen(viewModel: AddTracksViewModel, onBack: () -> Unit) {
    val playlist by viewModel.playlistName.collectAsStateWithLifecycle()
    val tab by viewModel.tab.collectAsStateWithLifecycle()
    val library by viewModel.library.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val selLocal by viewModel.selectedLocal.collectAsStateWithLifecycle()
    val selVideos by viewModel.selectedVideos.collectAsStateWithLifecycle()
    val yt by viewModel.yt.collectAsStateWithLifecycle()
    val downloaded by viewModel.downloaded.collectAsStateWithLifecycle()
    val present by viewModel.presentIds.collectAsStateWithLifecycle()
    val keyboard = LocalSoftwareKeyboardController.current
    val total = selLocal.size + selVideos.size

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Column {
                    Text("Ajouter des morceaux")
                    playlist?.let { Text("dans « ${it.name} »", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") } },
            actions = {
                TextButton(onClick = { if (tab == 0) viewModel.selectAllLocal() else viewModel.selectAllVideos() }) { Text("Tout") }
                if ((tab == 0 && selLocal.isNotEmpty()) || (tab == 1 && selVideos.isNotEmpty())) {
                    TextButton(onClick = viewModel::clearSelection) { Text("Aucun") }
                }
            },
        )
        PrimaryTabRow(selectedTabIndex = tab, containerColor = Color.Transparent) {
            Tab(selected = tab == 0, onClick = { viewModel.tab.value = 0 }, text = { Text("Bibliothèque${if (selLocal.isNotEmpty()) " (${selLocal.size})" else ""}") })
            Tab(selected = tab == 1, onClick = { viewModel.tab.value = 1 }, text = { Text("YouTube${if (selVideos.isNotEmpty()) " (${selVideos.size})" else ""}") })
        }

        Box(Modifier.weight(1f)) {
            if (tab == 0) {
                Column {
                    OutlinedTextField(
                        value = filter,
                        onValueChange = { viewModel.filter.value = it },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        placeholder = { Text("Filtrer par titre ou artiste") },
                        leadingIcon = { Icon(Icons.Default.Search, null) },
                        trailingIcon = { if (filter.isNotEmpty()) IconButton(onClick = { viewModel.filter.value = "" }) { Icon(Icons.Default.Clear, "Effacer") } },
                        singleLine = true,
                        shape = RoundedCornerShape(24.dp),
                    )
                    if (library.isEmpty()) {
                        Text("Aucun morceau dans la bibliothèque.", Modifier.fillMaxWidth().padding(32.dp), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
                        items(library, key = { it.first.videoId }) { (track, inside) ->
                            SelectRow(
                                artwork = track.artworkModel,
                                title = track.title,
                                subtitle = "${track.artist} · ${Format.duration(track.durationSec)}",
                                checked = inside || track.videoId in selLocal,
                                enabled = !inside,
                                note = if (inside) "Déjà dans la playlist" else null,
                                onToggle = { viewModel.toggleLocal(track.videoId) },
                            )
                        }
                    }
                }
            } else {
                Column {
                    OutlinedTextField(
                        value = yt.query,
                        onValueChange = viewModel::onYtQuery,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        placeholder = { Text("Recherche ou lien de playlist YouTube") },
                        leadingIcon = { Icon(Icons.Default.Search, null) },
                        singleLine = true,
                        shape = RoundedCornerShape(24.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); viewModel.searchYoutube() }),
                    )
                    yt.playlistName?.let {
                        Text("Playlist YouTube : $it (${yt.results.size} vidéos)", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }
                    when {
                        yt.loading -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                        yt.error != null -> Text(yt.error!!, Modifier.fillMaxWidth().padding(32.dp), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.error)
                        yt.results.isEmpty() -> Text(
                            "Cherche des sons, coche-les, puis ajoute-les d'un coup : ils seront téléchargés et rangés dans la playlist.\n\nTu peux aussi coller le lien d'une playlist YouTube.",
                            Modifier.fillMaxWidth().padding(32.dp), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
                        items(yt.results, key = { it.videoId }) { v ->
                            val inside = v.videoId in present
                            SelectRow(
                                artwork = v.thumbnailUrl,
                                title = v.title,
                                subtitle = "${v.channel} · ${Format.duration(v.durationSec)}",
                                checked = inside || v.videoId in selVideos,
                                enabled = !inside,
                                note = when {
                                    inside -> "Déjà dans la playlist"
                                    v.videoId in downloaded -> "Déjà téléchargé"
                                    else -> null
                                },
                                onToggle = { viewModel.toggleVideo(v.videoId) },
                                wide = true,
                            )
                        }
                    }
                }
            }
        }

        Surface(tonalElevation = 3.dp, color = MaterialTheme.colorScheme.surfaceContainer) {
            Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when {
                        total == 0 -> "Coche les morceaux à ajouter"
                        selVideos.isEmpty() -> "${Format.trackCount(total)} sélectionné${if (total > 1) "s" else ""}"
                        else -> "$total sélectionné${if (total > 1) "s" else ""} (dont ${selVideos.size} à télécharger)"
                    },
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Button(enabled = total > 0, onClick = { viewModel.confirm(onBack) }) { Text("Ajouter") }
            }
        }
    }
}

@Composable
private fun SelectRow(
    artwork: String?,
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    note: String?,
    onToggle: () -> Unit,
    wide: Boolean = false,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (checked && enabled) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f) else Color.Transparent)
            .clickable(enabled = enabled, onClick = onToggle)
            .padding(start = 4.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = { onToggle() }, enabled = enabled)
        if (wide) Artwork(artwork, Modifier.width(80.dp).height(45.dp), size = null, shape = RoundedCornerShape(6.dp))
        else Artwork(artwork, size = 44.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (note != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.CheckCircle, null, Modifier.size(12.dp), tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(4.dp))
                    Text(note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}
