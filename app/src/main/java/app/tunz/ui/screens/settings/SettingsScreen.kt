package app.tunz.ui.screens.settings

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tunz.data.settings.ThemeMode
import app.tunz.ui.components.ChoiceDialog
import app.tunz.ui.components.ConfirmDialog
import app.tunz.ui.components.TextInputDialog
import app.tunz.ui.components.rememberAudioPermissionAction
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(viewModel: SettingsViewModel, onBack: () -> Unit, onOpenUpdates: () -> Unit) {
    val s by viewModel.settings.collectAsStateWithLifecycle()
    val version by viewModel.ytDlpVersion.collectAsStateWithLifecycle()
    val updating by viewModel.ytDlpUpdating.collectAsStateWithLifecycle()
    val storage by viewModel.storageUsed.collectAsStateWithLifecycle()
    val importReport by viewModel.importReport.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var dialog by remember { mutableStateOf<String?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> uri?.let(viewModel::export) }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(viewModel::import) }
    val pickBackground = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(viewModel::setBackground) }
    val rescan = rememberAudioPermissionAction(onDenied = viewModel::rescan, onGranted = viewModel::rescan)

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Paramètres") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") } },
            actions = { if (busy) CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp), strokeWidth = 2.dp) },
        )
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Section("Téléchargement")
            Item("Qualité MP3", "${s.audioQuality} kbit/s") { dialog = "quality" }
            SwitchItem("Wi-Fi seulement", "Les téléchargements attendent une connexion Wi-Fi", s.wifiOnly, viewModel::setWifiOnly)
            Item("Téléchargements simultanés", "${s.maxConcurrentDownloads}") { dialog = "concurrent" }
            SwitchItem("Intégrer la pochette", "Miniature YouTube recadrée en carré dans le MP3", s.embedCover, viewModel::setEmbedCover)

            Section("Stockage")
            Item("Dossier de destination", "Musique/${s.folderName}/") { dialog = "folder" }
            Item("Espace utilisé", storage)
            Item("Rescanner le dossier", "Retrouver les MP3 après une réinstallation", onClick = rescan)
            Item("Vider le cache", "Images et fichiers temporaires") { viewModel.clearCache() }

            Section("Écoute en ligne")
            Item("Qualité du streaming", if (s.streamHighQuality) "Haute" else "Économie de données") { dialog = "stream" }
            SwitchItem("SponsorBlock", "Sauter les intros, sponsors et passages sans musique", s.sponsorBlock, viewModel::setSponsorBlock)

            Section("Lecteur")
            SwitchItem("Normalisation du volume", "Remonte un peu les morceaux trop faibles", s.normalizeVolume, viewModel::setNormalize)
            SwitchItem("Égaliseur", if (s.equalizerEnabled) viewModel.equalizerPresets.getOrNull(s.equalizerPreset) ?: "Activé" else "Désactivé", s.equalizerEnabled, viewModel::setEqualizerEnabled)
            if (s.equalizerEnabled && viewModel.equalizerPresets.isNotEmpty()) {
                Item("Préréglage de l'égaliseur", viewModel.equalizerPresets.getOrNull(s.equalizerPreset) ?: "—") { dialog = "eq" }
            }
            SwitchItem("Reprise auto au branchement des écouteurs", "Relance la lecture quand on branche un casque", s.resumeOnHeadset, viewModel::setResumeOnHeadset)

            Section("Apparence")
            Item("Thème", when (s.themeMode) { ThemeMode.SYSTEM -> "Système"; ThemeMode.LIGHT -> "Clair"; ThemeMode.DARK -> "Sombre" }) { dialog = "theme" }
            SwitchItem("Couleurs dynamiques (Material You)", "Couleurs tirées du fond d'écran", s.dynamicColor, viewModel::setDynamicColor)
            Item("Image de fond", if (s.backgroundPath != null) "Changer l'image (depuis la galerie)" else "Choisir une image dans la galerie") {
                pickBackground.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
            if (s.backgroundPath != null) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                    var dim by remember(s.backgroundDim) { mutableStateOf(s.backgroundDim) }
                    Text("Assombrissement de l'image : ${(dim * 100).toInt()} %", style = MaterialTheme.typography.bodyLarge)
                    androidx.compose.material3.Slider(
                        value = dim,
                        onValueChange = { dim = it },
                        onValueChangeFinished = { viewModel.setBackgroundDim(dim) },
                        valueRange = 0.2f..0.9f,
                    )
                }
                Item("Retirer l'image de fond", onClick = viewModel::removeBackground)
            }

            Section("Moteur")
            Item("Version de yt-dlp", version ?: "Initialisation…")
            Item(
                "Mettre à jour yt-dlp",
                if (updating) "Mise à jour en cours…" else if (s.lastYtDlpUpdateCheck > 0) "Dernière vérification : ${formatDate(s.lastYtDlpUpdateCheck)}" else "Utile si YouTube ne marche plus",
                onClick = { if (!updating) viewModel.updateYtDlp() },
            )
            SwitchItem("Mise à jour auto au lancement", "Vérifie au plus deux fois par jour", s.autoUpdateYtDlp, viewModel::setAutoUpdate)

            Section("Données")
            Item("Exporter bibliothèque et playlists", "Fichier JSON à garder en lieu sûr") { exportLauncher.launch("tunz-sauvegarde-${SimpleDateFormat("yyyy-MM-dd", Locale.FRANCE).format(Date())}.json") }
            Item("Importer une sauvegarde", "Restaure les playlists et favoris") { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }
            Item("Effacer l'historique de recherche") { dialog = "history" }

            Section("Mise à jour de l'app")
            Item("Mises à jour", "Version installée : ${viewModel.appVersion} · télécharger et installer la dernière version", onClick = onOpenUpdates)

            Section("À propos")
            Item("Tunz", "Version ${viewModel.appVersion} · usage personnel uniquement")
            Item("Licences des bibliothèques", "NewPipeExtractor, yt-dlp, youtubedl-android, FFmpeg, QuickJS…") { dialog = "licenses" }
            Spacer(Modifier.size(32.dp))
        }
    }

    when (dialog) {
        "quality" -> ChoiceDialog("Qualité MP3", listOf(128 to "128 kbit/s", 192 to "192 kbit/s (recommandé)", 320 to "320 kbit/s"), s.audioQuality, viewModel::setAudioQuality) { dialog = null }
        "concurrent" -> ChoiceDialog("Téléchargements simultanés", listOf(1 to "1", 2 to "2 (recommandé)", 3 to "3"), s.maxConcurrentDownloads, viewModel::setMaxConcurrent) { dialog = null }
        "stream" -> ChoiceDialog("Qualité du streaming", listOf(true to "Haute", false to "Économie de données"), s.streamHighQuality, viewModel::setStreamHigh) { dialog = null }
        "theme" -> ChoiceDialog("Thème", listOf(ThemeMode.SYSTEM to "Système", ThemeMode.LIGHT to "Clair", ThemeMode.DARK to "Sombre"), s.themeMode, viewModel::setTheme) { dialog = null }
        "eq" -> ChoiceDialog("Préréglage", viewModel.equalizerPresets.mapIndexed { i, n -> i to n }, s.equalizerPreset, viewModel::setEqualizerPreset) { dialog = null }
        "folder" -> TextInputDialog(
            title = "Dossier dans Musique/", label = "Nom du dossier", initial = s.folderName,
            onConfirm = { v, _ -> viewModel.setFolderName(v) }, onDismiss = { dialog = null },
        )
        "history" -> ConfirmDialog("Effacer l'historique ?", "Toutes tes recherches récentes seront oubliées.", "Effacer", viewModel::clearHistory) { dialog = null }
        "licenses" -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text("Licences") },
            text = {
                Text(
                    "• NewPipeExtractor — GPL-3.0\n• yt-dlp — Unlicense\n• youtubedl-android — GPL-3.0\n• FFmpeg — LGPL/GPL\n• QuickJS — MIT\n• Python — PSF\n" +
                        "• AndroidX, Jetpack Compose, Media3, Room, WorkManager, Hilt — Apache-2.0\n• Coil, OkHttp, Kotlin, kotlinx — Apache-2.0\n• Reorderable (Calvin Liang) — Apache-2.0\n• SponsorBlock — données CC BY-NC-SA 4.0\n\n" +
                        "Télécharger depuis YouTube est contraire à ses conditions d'utilisation. Usage privé uniquement."
                )
            },
            confirmButton = { TextButton(onClick = { dialog = null }) { Text("Fermer") } },
        )
    }

    importReport?.let { r ->
        ConfirmDialog(
            title = "Import terminé",
            text = "${r.playlists} playlist(s) restaurée(s). ${r.missing.size} morceau(x) ne sont pas sur ce téléphone : les télécharger maintenant ?",
            confirmLabel = "Télécharger",
            onConfirm = viewModel::downloadMissing,
            onDismiss = viewModel::dismissImport,
        )
    }
}

private fun formatDate(ms: Long): String = SimpleDateFormat("d MMM yyyy, HH:mm", Locale.FRANCE).format(Date(ms))

@Composable
private fun Section(title: String) {
    HorizontalDivider(Modifier.padding(top = 8.dp))
    Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp))
}

@Composable
private fun Item(title: String, subtitle: String? = null, onClick: (() -> Unit)? = null) {
    Column(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        if (!subtitle.isNullOrBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SwitchItem(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (!subtitle.isNullOrBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
