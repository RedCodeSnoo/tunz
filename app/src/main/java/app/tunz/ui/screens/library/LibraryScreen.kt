package app.tunz.ui.screens.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tunz.core.Format
import app.tunz.data.db.TrackEntity
import app.tunz.data.settings.LibrarySort
import app.tunz.ui.components.Artwork
import app.tunz.ui.components.ConfirmDialog
import app.tunz.ui.components.MenuAction
import app.tunz.ui.components.PlaylistPickerDialog
import app.tunz.ui.components.RenameDialog
import app.tunz.ui.components.TrackRow
import app.tunz.ui.components.rememberAudioPermissionAction

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(viewModel: LibraryViewModel, onOpenSettings: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val rescanning by viewModel.rescanning.collectAsStateWithLifecycle()
    val player by viewModel.actions.player.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val selecting = state.selection.isNotEmpty()

    var menuOpen by remember { mutableStateOf(false) }
    var sortOpen by remember { mutableStateOf(false) }
    var pickFor by remember { mutableStateOf<List<String>?>(null) }
    var renameFor by remember { mutableStateOf<TrackEntity?>(null) }
    var deleteFor by remember { mutableStateOf<List<String>?>(null) }

    val rescan = rememberAudioPermissionAction(
        // Sans la permission, seuls les fichiers créés par l'app sont visibles : on scanne quand même
        onDenied = { viewModel.rescan(onNeedPermission = {}) },
        onGranted = { viewModel.rescan(onNeedPermission = {}) },
    )

    BackHandler(enabled = selecting) { viewModel.clearSelection() }
    BackHandler(enabled = !selecting && state.artist != null) { viewModel.openArtist(null) }

    Column(Modifier.fillMaxSize()) {
        if (selecting) {
            TopAppBar(
                title = { Text("${state.selection.size} sélectionné(s)") },
                navigationIcon = { IconButton(onClick = viewModel::clearSelection) { Icon(Icons.Default.Close, "Annuler la sélection") } },
                actions = {
                    IconButton(onClick = viewModel::selectAll) { Icon(Icons.Default.SelectAll, "Tout sélectionner") }
                    IconButton(onClick = { pickFor = state.selection.toList() }) { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, "Ajouter à une playlist") }
                    IconButton(onClick = { viewModel.actions.addToQueue(viewModel.selectedTracks()); viewModel.clearSelection() }) { Icon(Icons.Default.QueueMusic, "Ajouter à la file") }
                    IconButton(onClick = { deleteFor = state.selection.toList() }) { Icon(Icons.Default.Delete, "Supprimer") }
                },
            )
        } else {
            TopAppBar(
                title = {
                    if (state.artist != null) Text(state.artist!!, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    else Text("Bibliothèque")
                },
                navigationIcon = {
                    if (state.artist != null) IconButton(onClick = { viewModel.openArtist(null) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") }
                },
                actions = {
                    Box {
                        IconButton(onClick = { sortOpen = true }) { Icon(Icons.AutoMirrored.Filled.Sort, "Trier") }
                        DropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }) {
                            LibrarySort.entries.forEach { s ->
                                DropdownMenuItem(
                                    text = { Text((if (s == state.sort) "✓ " else "    ") + s.label) },
                                    onClick = { sortOpen = false; viewModel.setSort(s) },
                                )
                            }
                        }
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) { Icon(Icons.Default.MoreVert, "Plus") }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(text = { Text("Rescanner le dossier") }, onClick = { menuOpen = false; rescan() })
                            DropdownMenuItem(text = { Text("Paramètres") }, leadingIcon = { Icon(Icons.Default.Settings, null) }, onClick = { menuOpen = false; onOpenSettings() })
                        }
                    }
                },
            )
        }

        OutlinedTextField(
            value = state.filter,
            onValueChange = viewModel::setFilter,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            placeholder = { Text("Rechercher dans la bibliothèque") },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = { if (state.filter.isNotEmpty()) IconButton(onClick = { viewModel.setFilter("") }) { Icon(Icons.Default.Clear, "Effacer") } },
            singleLine = true,
            shape = RoundedCornerShape(24.dp),
        )

        if (state.artist == null) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LibraryView.entries.forEach { v ->
                    FilterChip(selected = state.view == v, onClick = { viewModel.setView(v) }, label = { Text(v.label) })
                }
            }
        }

        Row(Modifier.padding(horizontal = 16.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${Format.trackCount(state.stats.count)} · ${Format.longDuration(state.stats.totalSec)} · ${Format.size(state.stats.totalBytes)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (rescanning) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
        }

        if (state.loaded && state.stats.count == 0) {
            EmptyLibrary(onRescan = rescan)
            return@Column
        }

        if (state.view == LibraryView.ARTISTS && state.artist == null) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
                items(state.artists, key = { it.name }) { a ->
                    Row(
                        Modifier.fillMaxWidth().clickable { viewModel.openArtist(a.name) }.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Artwork(a.artwork, size = 48.dp, shape = CircleShape, placeholderIcon = Icons.Default.Person)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(a.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(Format.trackCount(a.count), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            return@Column
        }

        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
            item {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { viewModel.actions.play(state.tracks, 0, shuffle = false) }, enabled = state.tracks.isNotEmpty(), modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Tout lire")
                    }
                    FilledTonalButton(onClick = { viewModel.actions.play(state.tracks, 0, shuffle = true) }, enabled = state.tracks.isNotEmpty(), modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.Shuffle, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Aléatoire")
                    }
                }
            }
            if (state.tracks.isEmpty()) {
                item { Text("Aucun morceau ici.", Modifier.fillMaxWidth().padding(32.dp), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            items(state.tracks, key = { it.videoId }) { track ->
                TrackRow(
                    track = track,
                    isCurrent = player.current?.videoId == track.videoId,
                    selected = if (selecting) track.videoId in state.selection else null,
                    onClick = {
                        if (selecting) viewModel.toggleSelect(track.videoId)
                        else viewModel.actions.play(state.tracks, state.tracks.indexOf(track), shuffle = null)
                    },
                    onLongClick = { viewModel.toggleSelect(track.videoId) },
                    actions = trackMenu(
                        track,
                        onAddToPlaylist = { pickFor = listOf(track.videoId) },
                        onRename = { renameFor = track },
                        onDelete = { deleteFor = listOf(track.videoId) },
                        onPlayNext = { viewModel.actions.playNext(listOf(track)) },
                        onAddToQueue = { viewModel.actions.addToQueue(listOf(track)) },
                        onFavorite = { viewModel.actions.toggleFavorite(track) },
                        onYoutube = { viewModel.actions.openOnYoutube(context, track.videoId) },
                    ),
                )
            }
        }
    }

    pickFor?.let { ids ->
        PlaylistPickerDialog(onDismiss = { pickFor = null }, onPicked = { pls -> viewModel.actions.addToPlaylists(ids, pls); viewModel.clearSelection() })
    }
    renameFor?.let { t ->
        RenameDialog(initialTitle = t.title, initialArtist = t.artist, onConfirm = { title, artist -> viewModel.actions.rename(t, title, artist) }, onDismiss = { renameFor = null })
    }
    deleteFor?.let { ids ->
        ConfirmDialog(
            title = "Supprimer ${if (ids.size == 1) "ce morceau" else "${ids.size} morceaux"} ?",
            text = "Le fichier MP3 sera effacé du téléphone et retiré de toutes les playlists.",
            confirmLabel = "Supprimer",
            onConfirm = { viewModel.actions.delete(ids) { viewModel.clearSelection() } },
            onDismiss = { deleteFor = null },
        )
    }
}

fun trackMenu(
    track: TrackEntity,
    onAddToPlaylist: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onFavorite: () -> Unit,
    onYoutube: () -> Unit,
    extra: List<MenuAction> = emptyList(),
): List<MenuAction> = buildList {
    add(MenuAction("Ajouter à une playlist…", onAddToPlaylist))
    add(MenuAction("Lire ensuite", onPlayNext))
    add(MenuAction("Ajouter à la file d'attente", onAddToQueue))
    add(MenuAction(if (track.favorite) "Retirer des favoris" else "Ajouter aux favoris ♥", onFavorite))
    add(MenuAction("Renommer…", onRename))
    addAll(extra)
    if (!track.videoId.startsWith("local_")) add(MenuAction("Ouvrir la vidéo sur YouTube", onYoutube))
    add(MenuAction("Supprimer…", onDelete))
}

@Composable
private fun EmptyLibrary(onRescan: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Default.LibraryMusic, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.size(12.dp))
        Text("Ta bibliothèque est vide.\nTélécharge des morceaux depuis l'onglet Recherche.", textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.size(16.dp))
        FilledTonalButton(onClick = onRescan) { Text("Rescanner le dossier Musique/Tunz") }
    }
}
