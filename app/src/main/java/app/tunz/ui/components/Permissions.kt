package app.tunz.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

val audioReadPermission: String
    get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.READ_MEDIA_AUDIO
    else Manifest.permission.READ_EXTERNAL_STORAGE

/**
 * Renvoie une fonction qui exécute [onGranted] après avoir obtenu la permission de lire
 * les fichiers audio (nécessaire pour rescanner le dossier après une réinstallation).
 */
@Composable
fun rememberAudioPermissionAction(onDenied: () -> Unit = {}, onGranted: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) onGranted() else onDenied()
    }
    return remember(onGranted) {
        {
            if (ContextCompat.checkSelfPermission(context, audioReadPermission) == PackageManager.PERMISSION_GRANTED) onGranted()
            else launcher.launch(audioReadPermission)
        }
    }
}
