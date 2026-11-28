package app.tunz.ui.screens.queue

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tunz.core.Format
import app.tunz.player.QueueEntry
import app.tunz.ui.components.Artwork
import app.tunz.ui.components.ConfirmDialog
import app.tunz.ui.components.MenuAction
import app.tunz.ui.components.OverflowMenu
import app.tunz.ui.components.TextInputDialog
import app.tunz.ui.screens.player.PlayerViewModel
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueScreen(viewModel: PlayerViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var local by remember { mutableStateOf<List<QueueEntry>>(emptyList()) }
    var dragFrom by remember { mutableStateOf(-1) }
    var saving by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    LaunchedEffect(state.queue) { if (dragFrom < 0) local = state.queue }

    val listState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        val f = local.indexOfFirst { it.index == from.key }
        val t = local.indexOfFirst { it.index == to.key }
        if (f >= 0 && t >= 0) local = local.toMutableList().apply { add(t, removeAt(f)) }
    }
    LaunchedEffect(Unit) {
        val idx = state.currentIndex
        if (idx > 0) listState.scrollToItem((idx - 1).coerceAtLeast(0))
    }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Column {
                    Text("File d'attente")
                    Text(
                        "${Format.trackCount(state.queue.size)} · ${Format.longDuration(state.queue.sumOf { it.item.durationSec })}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") } },
            actions = {
                OverflowMenu(
                    listOf(
                        MenuAction("Enregistrer comme playlist…") { saving = true },
                        MenuAction("Vider la file…") { clearing = true },
                    )
                )
            },
        )
        if (state.queue.isEmpty()) {
            Text("La file d'attente est vide.", Modifier.fillMaxWidth().padding(32.dp), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Column
        }
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize().navigationBarsPadding(), contentPadding = PaddingValues(bottom = 16.dp)) {
            items(local, key = { it.index }) { entry ->
                ReorderableItem(reorderState, key = entry.index) { isDragging ->
                    val isCurrent = entry.index == state.currentIndex
                    Surface(tonalElevation = if (isDragging) 6.dp else 0.dp) {
                        Row(
                            Modifier.fillMaxWidth().clickable { viewModel.player.skipTo(entry.index) }.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Artwork(entry.item.artwork, size = 44.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    entry.item.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (!entry.item.isLocal) {
                                        Icon(Icons.Default.Cloud, "En ligne", Modifier.size(12.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Spacer(Modifier.width(4.dp))
                                    }
                                    Text(entry.item.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            if (isCurrent) Icon(Icons.Default.GraphicEq, "En cours", tint = MaterialTheme.colorScheme.primary)
                            IconButton(onClick = { viewModel.player.removeAt(entry.index) }) { Icon(Icons.Default.Close, "Retirer de la file") }
                            IconButton(
                                onClick = {},
                                modifier = Modifier.draggableHandle(
                                    onDragStarted = { dragFrom = local.indexOfFirst { it.index == entry.index } },
                                    onDragStopped = {
                                        val to = local.indexOfFirst { it.index == entry.index }
                                        val from = dragFrom
                                        dragFrom = -1
                                        if (from >= 0 && to >= 0 && from != to) viewModel.player.moveItem(from, to)
                                    },
                                ),
                            ) { Icon(Icons.Default.DragHandle, "Déplacer") }
                        }
                    }
                }
            }
        }
    }

    if (saving) {
        TextInputDialog(
            title = "Enregistrer la file", label = "Nom de la playlist", confirmLabel = "Enregistrer",
            onConfirm = { name, _ -> viewModel.actions.saveQueueAsPlaylist(name) }, onDismiss = { saving = false },
        )
    }
    if (clearing) {
        ConfirmDialog(
            title = "Vider la file d'attente ?", text = "La lecture s'arrête et la file est vidée.", confirmLabel = "Vider",
            onConfirm = { viewModel.player.clearQueue(); onBack() }, onDismiss = { clearing = false },
        )
    }
}
