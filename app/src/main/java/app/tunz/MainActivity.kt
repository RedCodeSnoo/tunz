package app.tunz

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.tunz.core.AccessRequester
import app.tunz.core.Messenger
import app.tunz.data.download.DownloadRepository
import app.tunz.data.settings.AppSettings
import app.tunz.data.settings.SettingsRepository
import app.tunz.player.PlayerConnection
import app.tunz.ui.navigation.TunzRoot
import app.tunz.ui.theme.TunzTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var messenger: Messenger
    @Inject lateinit var player: PlayerConnection
    @Inject lateinit var accessRequester: AccessRequester
    @Inject lateinit var downloads: DownloadRepository
    @Inject lateinit var updates: app.tunz.data.update.AppUpdateChecker

    private val links = Channel<String>(Channel.BUFFERED)
    private val openDownloads = Channel<Unit>(Channel.CONFLATED)
    private val openUpdates = Channel<Unit>(Channel.CONFLATED)
    private var pendingAccess: CompletableDeferred<Boolean>? = null

    private val accessLauncher = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        pendingAccess?.complete(result.resultCode == Activity.RESULT_OK)
        pendingAccess = null
    }

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        player.connect()

        setContent {
            val s by settings.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
            val active by downloads.downloads.map { list -> list.count { it.isActive } }.collectAsStateWithLifecycle(initialValue = 0)
            TunzTheme(themeMode = s.themeMode, dynamicColor = s.dynamicColor, backgroundPath = s.backgroundPath, backgroundDim = s.backgroundDim) {
                TunzRoot(
                    messenger = messenger,
                    player = player,
                    incomingLinks = links.receiveAsFlow(),
                    openDownloads = openDownloads.receiveAsFlow(),
                    openUpdates = openUpdates.receiveAsFlow(),
                    activeDownloads = active,
                )
            }
        }

        // Demandes d'accès aux fichiers (renommer / supprimer un MP3 non créé par cette installation)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                accessRequester.requests.collect { req ->
                    pendingAccess?.complete(false)
                    pendingAccess = req.result
                    runCatching { accessLauncher.launch(IntentSenderRequest.Builder(req.sender).build()) }
                        .onFailure { req.result.complete(false) }
                }
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        if (savedInstanceState == null) {
            handleIntent(intent)
            // Vérifie s'il existe une nouvelle version de l'app sur GitHub
            lifecycleScope.launch {
                if (!settings.current().autoCheckAppUpdate || updates.isDebugBuild) return@launch
                val release = updates.check(silent = true) ?: return@launch
                if (release.isNewer) messenger.show("Tunz ${release.version} est disponible", "Mettre à jour") { openUpdates.trySend(Unit) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        when {
            intent.getBooleanExtra(EXTRA_OPEN_DOWNLOADS, false) -> openDownloads.trySend(Unit)
            intent.action == Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)?.let { links.trySend(it) }
            intent.action == Intent.ACTION_VIEW -> intent.dataString?.let { links.trySend(it) }
        }
    }

    companion object {
        const val EXTRA_OPEN_DOWNLOADS = "open_downloads"
    }
}
