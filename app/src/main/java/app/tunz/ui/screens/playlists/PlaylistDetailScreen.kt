package app.tunz.ui.screens.playlists

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.tunz.core.Format
import app.tunz.core.Messenger
import app.tunz.data.db.TrackEntity
import app.tunz.data.library.TrackRepository
import app.tunz.data.playlist.PlaylistRepository
import app.tunz.ui.TrackActions
import app.tunz.ui.components.ConfirmDialog
import app.tunz.ui.components.MenuAction
import app.tunz.ui.components.OverflowMenu
import app.tunz.ui.components.PlaylistCover
import app.tunz.ui.components.PlaylistPickerDialog
import app.tunz.ui.components.RenameDialog
import app.tunz.ui.components.TextInputDialog
import app.tunz.ui.components.TrackRow
import app.tunz.ui.navigation.AutoPlaylist
import app.tunz.ui.navigation.PlaylistDetailRoute
import app.tunz.ui.screens.library.trackMenu
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import javax.inject.Inject

data class PlaylistHeader(val name: String, val description: String?, val coverPath: String?, val auto: Boolean)

@HiltViewModel
class PlaylistDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repo: PlaylistRepository,
    tracks: TrackRepository,
    private val messenger: Messenger,
    val actions: TrackActions,
) : ViewModel() {
    val id: Long = savedStateHandle.toRoute<PlaylistDetailRoute>().id
    val auto: AutoPlaylist? = AutoPlaylist.of(id)

    val header = (if (auto != null) flowOf(PlaylistHeader(auto.title, "Playlist automatique", null, true))
    else repo.observe(id).map { p -> p?.let { PlaylistHeader(it.name, it.description, it.coverPath, false) } })
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val source: Flow<List<TrackEntity>> = when (auto) {
        AutoPlaylist.FAVORITES -> tracks.favorites
        AutoPlaylist.MOST_PLAYED -> tracks.mostPlayed
        AutoPlaylist.RECENT -> tracks.recent
        null -> repo.observeTracks(id)
    }
    val tracks = source.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun persistOrder(ids: List<String>) = viewModelScope.launch { repo.reorder(id, ids) }
    fun remove(videoId: String) = viewModelScope.launch {
        repo.removeTracks(id, listOf(videoId))
        messenger.show("Retiré de la playlist")
    }
    fun updateInfo(name: String, description: String) = viewModelScope.launch { repo.updateInfo(id, name, description) }
    fun setCover(uri: android.net.Uri?) = viewModelScope.launch {
        if (!repo.setCover(id, uri)) messenger.show("Impossible d'utiliser cette image")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistDetailScreen(viewModel: PlaylistDetailViewModel, onBack: () -> Unit, onAddTracks: (Long) -> Unit) {
    val header by viewModel.header.collectAsStateWithLifecycle()
    val tracks by viewModel.tracks.collectAsStateWithLifecycle()
    val player by viewModel.actions.player.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val editable = viewModel.auto == null

    var local by remember { mutableStateOf<List<TrackEntity>>(emptyList()) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(tracks) { if (!dragging) local = tracks.orEmpty() }

    var editing by remember { mutableStateOf(false) }
    var pickFor by remember { mutableStateOf<String?>(null) }
    var renameFor by remember { mutableStateOf<TrackEntity?>(null) }
    var deleteFor by remember { mutableStateOf<String?>(null) }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) viewModel.setCover(uri) }

    val listState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        val fromIdx = local.indexOfFirst { it.videoId == from.key }
        val toIdx = local.indexOfFirst { it.videoId == to.key }
        if (fromIdx >= 0 && toIdx >= 0) local = local.toMutableList().apply { add(toIdx, removeAt(fromIdx)) }
    }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(header?.name.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") } },
            actions = {
                if (editable) OverflowMenu(
                    listOf(
                        MenuAction("Ajouter des morceaux…") { onAddTracks(viewModel.id) },
                        MenuAction("Modifier le nom et la description…") { editing = true },
                        MenuAction("Choisir une image de pochette…") { pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        MenuAction("Pochette automatique (mosaïque)") { viewModel.setCover(null) },
                    )
                )
            },
        )
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
            item(key = "header") {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PlaylistCover(header?.coverPath, local.mapNotNull { it.artworkModel }.take(4), size = 112.dp)
                        Spacer(Modifier.width(16.dp))
                        Column {
                            Text(header?.name.orEmpty(), style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            header?.description?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3) }
                            Text(
                                "${Format.trackCount(local.size)} · ${Format.longDuration(local.sumOf { it.durationSec })}",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.size(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { viewModel.actions.play(local, 0, shuffle = false) }, enabled = local.isNotEmpty(), modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Lire")
                        }
                        FilledTonalButton(onClick = { viewModel.actions.play(local, 0, shuffle = true) }, enabled = local.isNotEmpty(), modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.Shuffle, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Aléatoire")
                        }
                    }
                    if (editable) {
                        Spacer(Modifier.size(8.dp))
                        androidx.compose.material3.OutlinedButton(onClick = { onAddTracks(viewModel.id) }, modifier = Modifier.fillMaxWidth()) {
                            Icon(androidx.compose.material.icons.Icons.Default.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                            Text("Ajouter des morceaux")
                        }
                    }
                }
            }
            if (tracks != null && local.isEmpty()) {
                item(key = "empty") {
                    Text(
                        if (editable) "Playlist vide. Appuie sur « Ajouter des morceaux » pour en cocher plusieurs d'un coup." else "Rien ici pour l'instant.",
                        Modifier.fillMaxWidth().padding(32.dp), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(local, key = { it.videoId }) { track ->
                ReorderableItem(reorderState, key = track.videoId, enabled = editable) { isDragging ->
                    Surface(tonalElevation = if (isDragging) 6.dp else 0.dp) {
                        TrackRow(
                            track = track,
                            isCurrent = player.current?.videoId == track.videoId,
                            onClick = { viewModel.actions.play(local, local.indexOf(track), shuffle = null) },
                            actions = trackMenu(
                                track,
                                onAddToPlaylist = { pickFor = track.videoId },
                                onRename = { renameFor = track },
                                onDelete = { deleteFor = track.videoId },
                                onPlayNext = { viewModel.actions.playNext(listOf(track)) },
                                onAddToQueue = { viewModel.actions.addToQueue(listOf(track)) },
                                onFavorite = { viewModel.actions.toggleFavorite(track) },
                                onYoutube = { viewModel.actions.openOnYoutube(context, track.videoId) },
                                extra = if (editable) listOf(MenuAction("Retirer de la playlist") { viewModel.remove(track.videoId) }) else emptyList(),
                            ),
                            trailing = if (editable) {
                                {
                                    IconButton(
                                        onClick = {},
                                        modifier = Modifier.draggableHandle(
                                            onDragStarted = { dragging = true },
                                            onDragStopped = {
                                                dragging = false
                                                viewModel.persistOrder(local.map { it.videoId })
                                            },
                                        ),
                                    ) { Icon(Icons.Default.DragHandle, "Déplacer") }
                                }
                            } else null,
                        )
                    }
                }
            }
        }
    }

    if (editing) {
        TextInputDialog(
            title = "Modifier la playlist", label = "Nom", initial = header?.name.orEmpty(),
            secondLabel = "Description (optionnelle)", secondInitial = header?.description.orEmpty(),
            onConfirm = { n, d -> viewModel.updateInfo(n, d) }, onDismiss = { editing = false },
        )
    }
    pickFor?.let { id -> PlaylistPickerDialog(onDismiss = { pickFor = null }, onPicked = { viewModel.actions.addToPlaylists(listOf(id), it) }) }
    renameFor?.let { t -> RenameDialog(initialTitle = t.title, initialArtist = t.artist, onConfirm = { a, b -> viewModel.actions.rename(t, a, b) }, onDismiss = { renameFor = null }) }
    deleteFor?.let { id ->
        ConfirmDialog(
            title = "Supprimer ce morceau ?", text = "Le fichier MP3 sera effacé du téléphone et retiré de toutes les playlists.",
            confirmLabel = "Supprimer", onConfirm = { viewModel.actions.delete(listOf(id)) }, onDismiss = { deleteFor = null },
        )
    }
}
