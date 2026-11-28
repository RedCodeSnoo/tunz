package app.tunz.ui.screens.search

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.NorthWest
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tunz.data.youtube.SearchFilter
import app.tunz.data.youtube.SearchItem
import app.tunz.ui.components.Artwork
import app.tunz.ui.components.MenuAction
import app.tunz.ui.components.PlaylistPickerDialog
import app.tunz.ui.components.RenameDialog
import app.tunz.ui.components.VideoRow

@Composable
fun SearchScreen(
    viewModel: SearchViewModel,
    onOpenPlaylist: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenUpdates: () -> Unit,
) {
    val availableUpdate by viewModel.availableUpdate.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val downloaded by viewModel.downloadedIds.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val focus = LocalFocusManager.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val context = LocalContext.current
    var focused by remember { mutableStateOf(false) }
    var pickFor by remember { mutableStateOf<SearchItem.Video?>(null) }
    var renameFor by remember { mutableStateOf<SearchItem.Video?>(null) }

    LaunchedEffect(Unit) { viewModel.openPlaylist.collect { onOpenPlaylist(it) } }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextField(
                value = state.query,
                onValueChange = viewModel::onQueryChange,
                modifier = Modifier.weight(1f).onFocusChanged { focused = it.isFocused },
                placeholder = { Text("Titre, artiste, ou lien YouTube") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                trailingIcon = {
                    if (state.query.isNotEmpty()) IconButton(onClick = viewModel::clear) { Icon(Icons.Default.Clear, "Effacer") }
                },
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { viewModel.search(); keyboard?.hide(); focus.clearFocus() }),
            )
            IconButton(onClick = onOpenSettings) { Icon(Icons.Default.Settings, "Paramètres") }
        }

        availableUpdate?.let { v ->
            androidx.compose.material3.Card(
                onClick = onOpenUpdates,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            ) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Tunz $v est disponible", Modifier.weight(1f), color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Text("Mettre à jour", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        val showSuggestions = focused && (state.query != state.submittedQuery || (state.results.isEmpty() && state.error == null && !state.loading))
        if (showSuggestions) {
            SuggestionList(
                query = state.query,
                suggestions = state.suggestions,
                history = history,
                onPick = { viewModel.search(it); keyboard?.hide(); focus.clearFocus() },
                onFill = viewModel::onQueryChange,
                onRemoveHistory = viewModel::removeHistory,
                onClearHistory = viewModel::clearHistory,
            )
            return@Column
        }

        Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = state.filter == SearchFilter.VIDEOS, onClick = { viewModel.setFilter(SearchFilter.VIDEOS) }, label = { Text("Vidéos") })
            FilterChip(selected = state.filter == SearchFilter.PLAYLISTS, onClick = { viewModel.setFilter(SearchFilter.PLAYLISTS) }, label = { Text("Playlists") })
        }

        when {
            state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            state.error != null && state.results.isEmpty() -> ErrorBox(state.error!!) { viewModel.search(state.submittedQuery) }
            state.results.isEmpty() -> EmptySearch()
            else -> {
                val listState = rememberLazyListState()
                val nearEnd by remember {
                    derivedStateOf {
                        val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                        last >= listState.layoutInfo.totalItemsCount - 5
                    }
                }
                LaunchedEffect(nearEnd, state.results.size) { if (nearEnd && state.hasMore) viewModel.loadMore() }

                LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 16.dp), modifier = Modifier.fillMaxSize()) {
                    items(state.results, key = { it.key }) { item ->
                        when (item) {
                            is SearchItem.Video -> VideoRow(
                                video = item,
                                downloaded = item.videoId in downloaded,
                                download = downloads[item.videoId],
                                onPlay = {
                                    val list = viewModel.videos()
                                    viewModel.actions.playVideos(list, list.indexOf(item).coerceAtLeast(0))
                                },
                                onDownload = { viewModel.actions.download(item) },
                                actions = listOf(
                                    MenuAction("Télécharger dans une playlist…") { pickFor = item },
                                    MenuAction("Modifier le nom puis télécharger…") { renameFor = item },
                                    MenuAction("Lire ensuite") { viewModel.actions.playVideoNext(item) },
                                    MenuAction("Ajouter à la file d'attente") { viewModel.actions.addVideoToQueue(item) },
                                    MenuAction("Ouvrir sur YouTube") { viewModel.actions.openOnYoutube(context, item.videoId) },
                                ),
                            )
                            is SearchItem.Playlist -> PlaylistResultRow(item) { onOpenPlaylist(item.playlistId) }
                        }
                    }
                    if (state.loadingMore) {
                        item { Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(28.dp)) } }
                    }
                }
            }
        }
    }

    pickFor?.let { v ->
        PlaylistPickerDialog(
            title = "Télécharger dans…",
            onDismiss = { pickFor = null },
            onPicked = { ids -> viewModel.actions.download(v, ids) },
        )
    }
    renameFor?.let { v ->
        RenameDialog(
            title = "Nom du MP3",
            initialTitle = app.tunz.core.ArtistNames.cleanTitle(v.title, v.artist),
            initialArtist = v.artist,
            confirmLabel = "Télécharger",
            onConfirm = { t, a -> viewModel.actions.download(v, title = t, artist = a) },
            onDismiss = { renameFor = null },
        )
    }
}

@Composable
private fun SuggestionList(
    query: String,
    suggestions: List<String>,
    history: List<String>,
    onPick: (String) -> Unit,
    onFill: (String) -> Unit,
    onRemoveHistory: (String) -> Unit,
    onClearHistory: () -> Unit,
) {
    val filteredHistory = if (query.isBlank()) history else history.filter { it.contains(query, ignoreCase = true) }.take(5)
    LazyColumn(Modifier.fillMaxSize()) {
        if (query.isBlank() && history.isNotEmpty()) {
            item {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Recherches récentes", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = onClearHistory) { Text("Tout effacer") }
                }
            }
        }
        items(filteredHistory, key = { "h:$it" }) { h ->
            Row(Modifier.fillMaxWidth().clickable { onPick(h) }.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.History, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(16.dp))
                Text(h, Modifier.weight(1f).padding(vertical = 14.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                IconButton(onClick = { onRemoveHistory(h) }) { Icon(Icons.Default.Close, "Retirer de l'historique") }
            }
        }
        items(suggestions.filter { it !in filteredHistory }, key = { "s:$it" }) { s ->
            Row(Modifier.fillMaxWidth().clickable { onPick(s) }.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(16.dp))
                Text(s, Modifier.weight(1f).padding(vertical = 14.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                IconButton(onClick = { onFill(s) }) { Icon(Icons.Default.NorthWest, "Compléter") }
            }
        }
    }
}

@Composable
private fun PlaylistResultRow(item: SearchItem.Playlist, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Artwork(item.thumbnailUrl, Modifier.width(96.dp).size(width = 96.dp, height = 54.dp), size = null, shape = RoundedCornerShape(6.dp), placeholderIcon = Icons.Default.QueueMusic)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            Text(
                "Playlist · ${item.uploader}${if (item.count > 0) " · ${item.count} vidéos" else ""}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun ErrorBox(message: String, onRetry: (() -> Unit)?) {
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(message, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (onRetry != null) {
            Spacer(Modifier.size(16.dp))
            OutlinedButton(onClick = onRetry) { Text("Réessayer") }
        }
    }
}

@Composable
private fun EmptySearch() {
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Default.Search, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.size(12.dp))
        Text("Cherche un son, un artiste ou colle un lien YouTube.", textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
