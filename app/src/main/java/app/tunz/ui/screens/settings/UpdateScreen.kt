package app.tunz.ui.screens.settings

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.tunz.core.Format
import app.tunz.data.settings.SettingsRepository
import app.tunz.data.update.AppRelease
import app.tunz.data.update.AppUpdateChecker
import app.tunz.data.update.UpdateState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class UpdateViewModel @Inject constructor(
    private val checker: AppUpdateChecker,
    private val settings: SettingsRepository,
) : ViewModel() {
    val state = checker.state
    val currentVersion = checker.currentVersion
    val repository = checker.repository
    val autoCheck = settings.settings.map { it.autoCheckAppUpdate }.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    fun check() = viewModelScope.launch { checker.check() }
    fun install(release: AppRelease) = viewModelScope.launch { checker.downloadAndInstall(release) }
    fun setAutoCheck(v: Boolean) = viewModelScope.launch { settings.setAutoCheckAppUpdate(v) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdateScreen(viewModel: UpdateViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val autoCheck by viewModel.autoCheck.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val canInstall = context.packageManager.canRequestPackageInstalls()

    LaunchedEffect(Unit) {
        if (state is UpdateState.Idle || state is UpdateState.Error) viewModel.check()
    }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Mises à jour") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") } },
        )
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Version installée : ${viewModel.currentVersion}", style = MaterialTheme.typography.bodyLarge)

            when (val s = state) {
                UpdateState.Idle, UpdateState.Checking -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.size(12.dp))
                    Text("Recherche d'une nouvelle version…")
                }
                is UpdateState.UpToDate -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.size(12.dp))
                        Text("Tu as la dernière version.")
                    }
                    OutlinedButton(onClick = viewModel::check) { Text("Vérifier à nouveau") }
                }
                is UpdateState.Available -> ReleaseCard(s.release) {
                    if (!canInstall) InstallPermissionHint(context)
                    Button(onClick = { viewModel.install(s.release) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Télécharger et installer${if (s.release.apkSize > 0) " (${Format.size(s.release.apkSize)})" else ""}")
                    }
                }
                is UpdateState.Downloading -> ReleaseCard(s.release) {
                    Text("Téléchargement… ${(s.progress * 100).toInt()} %")
                    LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth())
                }
                is UpdateState.Installing -> ReleaseCard(s.release) {
                    Text("Installation… Confirme si Android te le demande. L'app redémarre ensuite toute seule.")
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                is UpdateState.Error -> {
                    Text(s.message, color = MaterialTheme.colorScheme.error)
                    if (s.release != null) {
                        ReleaseCard(s.release) {
                            if (!canInstall) InstallPermissionHint(context)
                            Button(onClick = { viewModel.install(s.release) }, modifier = Modifier.fillMaxWidth()) { Text("Réessayer") }
                            TextButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(s.release.pageUrl))) } }) {
                                Text("Ouvrir la page GitHub")
                            }
                        }
                    } else {
                        OutlinedButton(onClick = viewModel::check) { Text("Réessayer") }
                    }
                }
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Vérifier au lancement")
                    Text("Prévient quand une nouvelle version est publiée", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = autoCheck, onCheckedChange = viewModel::setAutoCheck)
            }
            Text(
                "Les versions viennent de github.com/${viewModel.repository}. Ta bibliothèque et tes playlists sont conservées pendant la mise à jour.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ReleaseCard(release: AppRelease, actions: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.NewReleases, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.size(12.dp))
                Column {
                    Text("Tunz ${release.version}", style = MaterialTheme.typography.titleMedium)
                    if (release.publishedAt.isNotBlank()) Text("Publiée le ${release.publishedAt}", style = MaterialTheme.typography.bodySmall)
                }
            }
            if (release.notes.isNotBlank()) {
                Text(release.notes.take(2000), style = MaterialTheme.typography.bodySmall)
            }
            actions()
        }
    }
}

@Composable
private fun InstallPermissionHint(context: android.content.Context) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            "Une seule fois : autorise Tunz à installer des applications (Android le demande pour les mises à jour hors Play Store).",
            style = MaterialTheme.typography.bodySmall,
        )
        TextButton(onClick = {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
            }
        }) { Text("Autoriser l'installation") }
    }
}
