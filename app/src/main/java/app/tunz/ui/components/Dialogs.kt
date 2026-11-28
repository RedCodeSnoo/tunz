package app.tunz.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.tunz.core.Format
import app.tunz.data.playlist.PlaylistCard
import app.tunz.data.playlist.PlaylistRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import java.util.Locale

@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirmLabel: String = "Confirmer",
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = { onConfirm(); onDismiss() }) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

@Composable
fun TextInputDialog(
    title: String,
    label: String,
    initial: String = "",
    secondLabel: String? = null,
    secondInitial: String = "",
    confirmLabel: String = "OK",
    onConfirm: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var value by remember { mutableStateOf(initial) }
    var second by remember { mutableStateOf(secondInitial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = value, onValueChange = { value = it }, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (secondLabel != null) {
                    OutlinedTextField(value = second, onValueChange = { second = it }, label = { Text(secondLabel) }, modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            TextButton(enabled = value.isNotBlank(), onClick = { onConfirm(value.trim(), second.trim()); onDismiss() }) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

/** Formulaire titre + artiste (renommer un morceau, ou corriger le nom avant téléchargement). */
@Composable
fun RenameDialog(
    title: String = "Renommer",
    initialTitle: String,
    initialArtist: String,
    confirmLabel: String = "Renommer",
    onConfirm: (title: String, artist: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var t by remember { mutableStateOf(initialTitle) }
    var a by remember { mutableStateOf(initialArtist) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = t, onValueChange = { t = it }, label = { Text("Titre") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = a, onValueChange = { a = it }, label = { Text("Artiste") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text(
                    "Fichier : ${app.tunz.core.FileNames.mp3Name(a.ifBlank { "Artiste" }, t.ifBlank { "Titre" })}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(enabled = t.isNotBlank() && a.isNotBlank(), onClick = { onConfirm(t.trim(), a.trim()); onDismiss() }) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

@HiltViewModel
class PlaylistPickerViewModel @Inject constructor(
    private val repo: PlaylistRepository,
) : ViewModel() {
    val playlists = repo.playlists.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun create(name: String, onCreated: (Long) -> Unit) {
        viewModelScope.launch { onCreated(repo.create(name)) }
    }
}

/** Choix d'une ou plusieurs playlists (avec création à la volée). */
@Composable
fun PlaylistPickerDialog(
    title: String = "Ajouter à une playlist",
    onDismiss: () -> Unit,
    onPicked: (List<Long>) -> Unit,
    viewModel: PlaylistPickerViewModel = hiltViewModel(),
) {
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val selected = remember { mutableStateListOf<Long>() }
    var creating by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { creating = true }
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.Add, null)
                    Spacer(Modifier.width(16.dp))
                    Text("Nouvelle playlist")
                }
                HorizontalDivider()
                if (playlists.isEmpty()) {
                    Text("Aucune playlist pour l'instant.", modifier = Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(playlists, key = { it.summary.id }) { p: PlaylistCard ->
                        val id = p.summary.id
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { if (id in selected) selected.remove(id) else selected.add(id) }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = id in selected, onCheckedChange = { if (it) selected.add(id) else selected.remove(id) })
                            PlaylistCover(p.summary.coverPath, p.mosaic, size = 40.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(p.summary.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(Format.trackCount(p.summary.trackCount), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = selected.isNotEmpty(), onClick = { onPicked(selected.toList()); onDismiss() }) { Text("Ajouter") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )

    if (creating) {
        TextInputDialog(
            title = "Nouvelle playlist",
            label = "Nom",
            confirmLabel = "Créer",
            onConfirm = { name, _ -> viewModel.create(name) { selected.add(it) } },
            onDismiss = { creating = false },
        )
    }
}

@Composable
fun SleepTimerDialog(
    active: Boolean,
    onPick: (Int?) -> Unit,
    onEndOfTrack: () -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Minuteur de sommeil") },
        text = {
            Column {
                listOf(15, 30, 45, 60).forEach { m ->
                    Text(
                        "$m minutes",
                        Modifier
                            .fillMaxWidth()
                            .clickable { onPick(m); onDismiss() }
                            .padding(vertical = 14.dp),
                    )
                }
                Text(
                    "À la fin du morceau",
                    Modifier
                        .fillMaxWidth()
                        .clickable { onEndOfTrack(); onDismiss() }
                        .padding(vertical = 14.dp),
                )
                Text(
                    "Le volume baisse progressivement avant l'arrêt.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            if (active) TextButton(onClick = { onCancel(); onDismiss() }) { Text("Désactiver") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Fermer") } },
    )
}

@Composable
fun SpeedDialog(current: Float, onPick: (Float) -> Unit, onDismiss: () -> Unit) {
    var value by remember { mutableFloatStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Vitesse de lecture") },
        text = {
            Column {
                Text(String.format(Locale.FRANCE, "%.2f×", value), style = MaterialTheme.typography.headlineSmall)
                Slider(value = value, onValueChange = { value = (it * 20).toInt() / 20f }, valueRange = 0.5f..2f, steps = 29)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0.75f, 1f, 1.25f, 1.5f).forEach { v ->
                        TextButton(onClick = { value = v }) { Text(String.format(Locale.FRANCE, "%.2g×", v)) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onPick(value); onDismiss() }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

@Composable
fun <T> ChoiceDialog(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onPick: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            LazyColumn {
                items(options) { (value, label) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onPick(value); onDismiss() }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = value == selected, onClick = { onPick(value); onDismiss() })
                        Text(label)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Fermer") } },
    )
}
