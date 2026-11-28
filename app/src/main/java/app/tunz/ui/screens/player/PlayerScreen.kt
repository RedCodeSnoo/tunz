package app.tunz.ui.screens.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.BedtimeOff
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.media3.common.Player
import app.tunz.core.Format
import app.tunz.ui.components.Artwork
import app.tunz.ui.components.DownloadButton
import app.tunz.ui.components.PlaylistPickerDialog
import app.tunz.ui.components.RenameDialog
import app.tunz.ui.components.SleepTimerDialog
import app.tunz.ui.components.SpeedDialog
import java.util.Locale

@Composable
fun PlayerScreen(viewModel: PlayerViewModel, onClose: () -> Unit, onOpenQueue: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val progress by viewModel.progress.collectAsStateWithLifecycle()
    val local by viewModel.localTrack.collectAsStateWithLifecycle()
    val download by viewModel.currentDownload.collectAsStateWithLifecycle()
    val sleep by viewModel.sleep.collectAsStateWithLifecycle()
    val current = state.current

    var seeking by remember { mutableStateOf(false) }
    var seekValue by remember { mutableFloatStateOf(0f) }
    var showSleep by remember { mutableStateOf(false) }
    var showSpeed by remember { mutableStateOf(false) }
    var showPicker by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 24.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Default.ExpandMore, "Réduire") }
            Text(
                if (current?.isLocal == false) "Écoute en ligne" else "En lecture",
                Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge,
            )
            IconButton(onClick = onOpenQueue) { Icon(Icons.AutoMirrored.Filled.QueueMusic, "File d'attente") }
        }

        if (current == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Rien en lecture.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@Column
        }

        Spacer(Modifier.weight(0.5f))
        Artwork(
            local?.artworkModel ?: current.artwork,
            Modifier.fillMaxWidth().widthIn(max = 420.dp).aspectRatio(1f),
            size = null,
            shape = RoundedCornerShape(16.dp),
        )
        Spacer(Modifier.weight(0.5f))

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(local?.title ?: current.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(local?.artist ?: current.artist, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (local != null) {
                IconButton(onClick = { viewModel.actions.toggleFavorite(local!!) }) {
                    Icon(if (local!!.favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, if (local!!.favorite) "Retirer des favoris" else "Favori", tint = if (local!!.favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                // Bouton ⬇ toujours visible pour télécharger le son en cours s'il plaît
                DownloadButton(downloaded = false, download = download, onDownload = { viewModel.actions.downloadPlayable(current) })
            }
        }

        Spacer(Modifier.size(8.dp))
        val duration = progress.durationMs.coerceAtLeast(1)
        Slider(
            value = if (seeking) seekValue else (progress.positionMs.toFloat() / duration).coerceIn(0f, 1f),
            onValueChange = { seeking = true; seekValue = it },
            onValueChangeFinished = { viewModel.player.seekTo((seekValue * duration).toLong()); seeking = false },
        )
        Row(Modifier.fillMaxWidth()) {
            Text(Format.durationMs(if (seeking) (seekValue * duration).toLong() else progress.positionMs), style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.weight(1f))
            Text(Format.durationMs(progress.durationMs), style = MaterialTheme.typography.labelMedium)
        }

        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = viewModel.player::toggleShuffle) {
                Icon(Icons.Default.Shuffle, if (state.shuffle) "Aléatoire activé" else "Aléatoire désactivé", tint = if (state.shuffle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = viewModel.player::previous, modifier = Modifier.size(56.dp)) { Icon(Icons.Default.SkipPrevious, "Précédent", Modifier.size(36.dp)) }
            FilledIconButton(onClick = viewModel.player::togglePlay, modifier = Modifier.size(72.dp), colors = IconButtonDefaults.filledIconButtonColors()) {
                if (state.isBuffering) CircularProgressIndicator(Modifier.size(32.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 3.dp)
                else Icon(if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, if (state.isPlaying) "Pause" else "Lecture", Modifier.size(40.dp))
            }
            IconButton(onClick = viewModel.player::next, modifier = Modifier.size(56.dp)) { Icon(Icons.Default.SkipNext, "Suivant", Modifier.size(36.dp)) }
            IconButton(onClick = viewModel.player::cycleRepeat) {
                val (icon, label) = when (state.repeatMode) {
                    Player.REPEAT_MODE_ONE -> Icons.Default.RepeatOne to "Répéter un morceau"
                    Player.REPEAT_MODE_ALL -> Icons.Default.Repeat to "Répéter tout"
                    else -> Icons.Default.Repeat to "Répétition désactivée"
                }
                Icon(icon, label, tint = if (state.repeatMode != Player.REPEAT_MODE_OFF) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            IconButton(onClick = { showSleep = true }) {
                Icon(if (sleep.active) Icons.Default.Bedtime else Icons.Default.BedtimeOff, "Minuteur de sommeil", tint = if (sleep.active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = { showSpeed = true }) {
                if (state.speed != 1f) Text(String.format(Locale.FRANCE, "%.2g×", state.speed), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                else Icon(Icons.Default.Speed, "Vitesse de lecture", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = { showPicker = true }, enabled = local != null) { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, "Ajouter à une playlist") }
            IconButton(onClick = { showRename = true }, enabled = local != null) { Icon(Icons.Default.Edit, "Renommer") }
            if (local != null) Icon(Icons.Default.CheckCircle, "Téléchargé", Modifier.padding(12.dp), tint = MaterialTheme.colorScheme.primary)
            else IconButton(onClick = { viewModel.actions.downloadPlayable(current) }) { Icon(Icons.Default.Download, "Télécharger") }
        }
        if (sleep.active) {
            val text = when {
                sleep.endOfTrack -> "Arrêt à la fin du morceau"
                sleep.endsAt != null -> "Arrêt dans ${((sleep.endsAt!! - System.currentTimeMillis()) / 60000 + 1).coerceAtLeast(1)} min"
                else -> ""
            }
            Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.size(8.dp))
    }

    if (showSleep) {
        SleepTimerDialog(
            active = sleep.active,
            onPick = { m -> if (m != null) viewModel.startSleep(m) },
            onEndOfTrack = viewModel::sleepEndOfTrack,
            onCancel = viewModel::cancelSleep,
            onDismiss = { showSleep = false },
        )
    }
    if (showSpeed) SpeedDialog(state.speed, onPick = viewModel.player::setSpeed, onDismiss = { showSpeed = false })
    local?.let { t ->
        if (showPicker) PlaylistPickerDialog(onDismiss = { showPicker = false }, onPicked = { viewModel.actions.addToPlaylists(listOf(t.videoId), it) })
        if (showRename) RenameDialog(initialTitle = t.title, initialArtist = t.artist, onConfirm = { a, b -> viewModel.actions.rename(t, a, b) }, onDismiss = { showRename = false })
    }
}
