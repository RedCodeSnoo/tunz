package app.tunz.ui.screens.downloads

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.tunz.data.db.DownloadEntity
import app.tunz.data.db.DownloadStatus
import app.tunz.data.download.DownloadRepository
import app.tunz.data.settings.SettingsRepository
import app.tunz.ui.components.Artwork
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class DownloadsViewModel @Inject constructor(
    private val repo: DownloadRepository,
    settings: SettingsRepository,
) : ViewModel() {
    val downloads = repo.downloads.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val wifiOnly = settings.settings.map { it.wifiOnly }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    fun cancel(id: String) = viewModelScope.launch { repo.cancel(id) }
    fun retry(id: String) = viewModelScope.launch { repo.retry(id) }
    fun remove(id: String) = viewModelScope.launch { repo.remove(id) }
    fun clearFinished() = viewModelScope.launch { repo.clearFinished() }
    fun retryAllFailed() = viewModelScope.launch {
        downloads.value.filter { it.status == DownloadStatus.FAILED }.forEach { repo.retry(it.videoId) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(viewModel: DownloadsViewModel, onOpenSettings: () -> Unit) {
    val list by viewModel.downloads.collectAsStateWithLifecycle()
    val wifiOnly by viewModel.wifiOnly.collectAsStateWithLifecycle()
    val active = list.filter { it.isActive }
    val failed = list.filter { it.status == DownloadStatus.FAILED }
    val done = list.filter { it.status == DownloadStatus.DONE || it.status == DownloadStatus.CANCELED }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Téléchargements") },
            actions = { IconButton(onClick = onOpenSettings) { Icon(Icons.Default.Settings, "Paramètres") } },
        )
        if (wifiOnly) {
            Text(
                "Option « Wi-Fi seulement » activée : les téléchargements attendent le Wi-Fi.",
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (list.isEmpty()) {
            Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.DownloadDone, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.size(12.dp))
                Text("Aucun téléchargement.\nAppuie sur ⬇ dans la recherche pour enregistrer un MP3.", textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
            if (active.isNotEmpty()) {
                item { SectionHeader("En cours (${active.size})") }
                items(active, key = { "a" + it.videoId }) { d -> DownloadRow(d, onCancel = { viewModel.cancel(d.videoId) }) }
            }
            if (failed.isNotEmpty()) {
                item { SectionHeader("Échecs (${failed.size})", "Tout réessayer", viewModel::retryAllFailed) }
                items(failed, key = { "f" + it.videoId }) { d ->
                    DownloadRow(d, onRetry = { viewModel.retry(d.videoId) }, onRemove = { viewModel.remove(d.videoId) })
                }
            }
            if (done.isNotEmpty()) {
                item { SectionHeader("Terminés", "Effacer la liste", viewModel::clearFinished) }
                items(done, key = { "d" + it.videoId }) { d ->
                    DownloadRow(d, onRetry = if (d.status == DownloadStatus.CANCELED) ({ viewModel.retry(d.videoId) }) else null, onRemove = { viewModel.remove(d.videoId) })
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
        if (action != null) TextButton(onClick = onAction) { Text(action) }
    }
}

@Composable
private fun DownloadRow(
    d: DownloadEntity,
    onCancel: (() -> Unit)? = null,
    onRetry: (() -> Unit)? = null,
    onRemove: (() -> Unit)? = null,
) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Artwork(d.thumbnailUrl, size = 48.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(d.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val status = when (d.status) {
                DownloadStatus.QUEUED -> "En attente…"
                DownloadStatus.RUNNING -> "Téléchargement… ${(d.progress * 100).toInt()} %"
                DownloadStatus.CONVERTING -> "Conversion en MP3…"
                DownloadStatus.DONE -> "Terminé · ${d.artist}"
                DownloadStatus.FAILED -> d.error ?: "Échec"
                DownloadStatus.CANCELED -> "Annulé"
            }
            Text(
                status,
                style = MaterialTheme.typography.bodySmall,
                color = if (d.status == DownloadStatus.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (d.status == DownloadStatus.FAILED) 4 else 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (d.isActive) {
                Spacer(Modifier.size(4.dp))
                if (d.status == DownloadStatus.RUNNING && d.progress > 0f) LinearProgressIndicator(progress = { d.progress }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        onRetry?.let { IconButton(onClick = it) { Icon(Icons.Default.Refresh, "Réessayer") } }
        onCancel?.let { IconButton(onClick = it) { Icon(Icons.Default.Close, "Annuler") } }
        onRemove?.let { IconButton(onClick = it) { Icon(Icons.Default.DeleteOutline, "Retirer de la liste") } }
    }
}
