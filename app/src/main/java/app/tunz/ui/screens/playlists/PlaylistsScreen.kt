package app.tunz.ui.screens.playlists

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.WindowInsets
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.tunz.core.Format
import app.tunz.core.Messenger
import app.tunz.data.playlist.PlaylistCard
import app.tunz.data.playlist.PlaylistRepository
import app.tunz.ui.components.ConfirmDialog
import app.tunz.ui.components.MenuAction
import app.tunz.ui.components.OverflowMenu
import app.tunz.ui.components.PlaylistCover
import app.tunz.ui.components.TextInputDialog
import app.tunz.ui.navigation.AutoPlaylist
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class PlaylistsViewModel @Inject constructor(
    private val repo: PlaylistRepository,
    private val messenger: Messenger,
) : ViewModel() {
    val playlists = repo.playlists.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun create(name: String, description: String, onCreated: (Long) -> Unit = {}) = viewModelScope.launch {
        onCreated(repo.create(name, description))
    }

    fun rename(id: Long, name: String, description: String) = viewModelScope.launch { repo.updateInfo(id, name, description) }

    fun duplicate(id: Long) = viewModelScope.launch {
        repo.duplicate(id)
        messenger.show("Playlist dupliquée")
    }

    fun delete(id: Long) = viewModelScope.launch {
        repo.delete(id)
        messenger.show("Playlist supprimée (les MP3 sont conservés)")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistsScreen(
    viewModel: PlaylistsViewModel,
    onOpen: (Long) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    var creating by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<PlaylistCard?>(null) }
    var deleting by remember { mutableStateOf<PlaylistCard?>(null) }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text("Playlists") },
                actions = { IconButton(onClick = onOpenSettings) { Icon(Icons.Default.Settings, "Paramètres") } },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { creating = true }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("Nouvelle") })
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 88.dp)) {
            item {
                AutoRow(Icons.Default.Favorite, AutoPlaylist.FAVORITES.title) { onOpen(AutoPlaylist.FAVORITES.id) }
                AutoRow(Icons.Default.TrendingUp, AutoPlaylist.MOST_PLAYED.title) { onOpen(AutoPlaylist.MOST_PLAYED.id) }
                AutoRow(Icons.Default.NewReleases, AutoPlaylist.RECENT.title) { onOpen(AutoPlaylist.RECENT.id) }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
            }
            val list = playlists
            if (list != null && list.isEmpty()) {
                item {
                    Text(
                        "Aucune playlist. Crée-en une avec le bouton « Nouvelle ».",
                        Modifier.fillMaxWidth().padding(32.dp), textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(list.orEmpty(), key = { it.summary.id }) { p ->
                Row(
                    Modifier.fillMaxWidth().clickable { onOpen(p.summary.id) }.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlaylistCover(p.summary.coverPath, p.mosaic, size = 56.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p.summary.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${Format.trackCount(p.summary.trackCount)} · ${Format.longDuration(p.summary.totalDurationSec)}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    OverflowMenu(
                        listOf(
                            MenuAction("Renommer…") { editing = p },
                            MenuAction("Dupliquer") { viewModel.duplicate(p.summary.id) },
                            MenuAction("Supprimer…") { deleting = p },
                        )
                    )
                }
            }
        }
    }

    if (creating) {
        TextInputDialog(
            title = "Nouvelle playlist", label = "Nom", secondLabel = "Description (optionnelle)", confirmLabel = "Créer",
            onConfirm = { name, desc -> viewModel.create(name, desc) }, onDismiss = { creating = false },
        )
    }
    editing?.let { p ->
        TextInputDialog(
            title = "Modifier la playlist", label = "Nom", initial = p.summary.name,
            secondLabel = "Description (optionnelle)", secondInitial = p.summary.description.orEmpty(),
            onConfirm = { name, desc -> viewModel.rename(p.summary.id, name, desc) }, onDismiss = { editing = null },
        )
    }
    deleting?.let { p ->
        ConfirmDialog(
            title = "Supprimer « ${p.summary.name} » ?",
            text = "La playlist sera supprimée. Les morceaux restent dans ta bibliothèque.",
            confirmLabel = "Supprimer",
            onConfirm = { viewModel.delete(p.summary.id) },
            onDismiss = { deleting = null },
        )
    }
}

@Composable
private fun AutoRow(icon: ImageVector, title: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(56.dp)) {
            Box(contentAlignment = Alignment.Center) { Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer) }
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title)
            Text("Playlist automatique", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
