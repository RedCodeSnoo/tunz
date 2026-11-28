package app.tunz.data.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log
import app.tunz.BuildConfig
import app.tunz.core.Messenger
import app.tunz.core.Network
import app.tunz.core.UserFacingException
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class AppRelease(
    val version: String,
    val notes: String,
    val pageUrl: String,
    val apkUrl: String?,
    val apkSize: Long,
    val publishedAt: String,
    val isNewer: Boolean,
)

@Serializable
private data class GhAsset(
    val name: String,
    @SerialName("browser_download_url") val url: String,
    val size: Long = 0,
)

@Serializable
private data class GhRelease(
    @SerialName("tag_name") val tag: String,
    @SerialName("html_url") val htmlUrl: String,
    val body: String? = null,
    @SerialName("published_at") val publishedAt: String? = null,
    val assets: List<GhAsset> = emptyList(),
)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val version: String) : UpdateState
    data class Available(val release: AppRelease) : UpdateState
    data class Downloading(val release: AppRelease, val progress: Float) : UpdateState
    data class Installing(val release: AppRelease) : UpdateState
    data class Error(val message: String, val release: AppRelease? = null) : UpdateState
}

/**
 * Mises à jour de l'app depuis les Releases GitHub : vérification, téléchargement de l'APK
 * de la bonne architecture, puis installation via PackageInstaller.
 * La première installation demande une confirmation ; ensuite (Android 12+), Tunz étant
 * l'installateur de référence, les mises à jour peuvent s'installer sans action.
 */
@Singleton
class AppUpdateChecker @Inject constructor(
    @ApplicationContext private val context: Context,
    private val client: OkHttpClient,
) {
    private val json = Json { ignoreUnknownKeys = true }

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    val repository: String get() = BuildConfig.GITHUB_REPO
    val currentVersion: String get() = BuildConfig.VERSION_NAME
    val isDebugBuild: Boolean get() = BuildConfig.DEBUG

    suspend fun check(silent: Boolean = false): AppRelease? = withContext(Dispatchers.IO) {
        if (!silent) _state.value = UpdateState.Checking
        try {
            if (repository.isBlank()) throw UserFacingException("Dépôt GitHub non configuré dans cette version de l'app.")
            if (!Network.isConnected(context)) throw UserFacingException("Pas de connexion Internet.")
            val req = Request.Builder()
                .url("https://api.github.com/repos/$repository/releases/latest")
                .header("Accept", "application/vnd.github+json")
                .build()
            val release = client.newCall(req).execute().use { r ->
                if (r.code == 404) throw UserFacingException("Aucune version publiée pour l'instant.")
                if (!r.isSuccessful) throw UserFacingException("GitHub ne répond pas (code ${r.code}). Réessaie plus tard.")
                json.decodeFromString(GhRelease.serializer(), r.body.string())
            }
            val abis = Build.SUPPORTED_ABIS.toList()
            val apk = abis.firstNotNullOfOrNull { abi -> release.assets.firstOrNull { it.name.endsWith(".apk") && it.name.contains(abi) } }
                ?: release.assets.firstOrNull { it.name.endsWith(".apk") && it.name.contains("arm64") }
                ?: release.assets.firstOrNull { it.name.endsWith(".apk") }
            val remote = release.tag.removePrefix("v")
            val result = AppRelease(
                version = remote,
                notes = release.body?.trim().orEmpty(),
                pageUrl = release.htmlUrl,
                apkUrl = apk?.url,
                apkSize = apk?.size ?: 0,
                publishedAt = release.publishedAt?.take(10).orEmpty(),
                isNewer = isNewer(remote, currentVersion.removeSuffix("-debug")),
            )
            _state.value = if (result.isNewer) UpdateState.Available(result) else UpdateState.UpToDate(currentVersion)
            result
        } catch (t: Throwable) {
            if (!silent) _state.value = UpdateState.Error(t.message ?: "Vérification impossible.")
            if (silent) Log.w(TAG, "Vérification des mises à jour impossible", t)
            null
        }
    }

    /** Télécharge l'APK puis lance l'installation. */
    suspend fun downloadAndInstall(release: AppRelease) = withContext(Dispatchers.IO) {
        val url = release.apkUrl
        if (url == null) {
            _state.value = UpdateState.Error("Aucun APK trouvé dans cette version.", release)
            return@withContext
        }
        if (isDebugBuild) {
            _state.value = UpdateState.Error("La version de développement (debug) ne peut pas installer une version publiée : installe l'APK depuis GitHub une première fois.", release)
            return@withContext
        }
        try {
            _state.value = UpdateState.Downloading(release, 0f)
            val dir = File(context.cacheDir, "updates").apply { deleteRecursively(); mkdirs() }
            val file = File(dir, "tunz-${release.version}.apk")
            client.newCall(Request.Builder().url(url).build()).execute().use { r ->
                if (!r.isSuccessful) throw UserFacingException("Téléchargement impossible (code ${r.code}).")
                val total = r.body.contentLength().takeIf { it > 0 } ?: release.apkSize
                r.body.byteStream().use { input ->
                    file.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        var last = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            if (total > 0 && done - last > 512 * 1024) {
                                last = done
                                _state.value = UpdateState.Downloading(release, (done.toFloat() / total).coerceIn(0f, 1f))
                            }
                        }
                    }
                }
            }
            _state.value = UpdateState.Installing(release)
            install(file)
        } catch (t: Throwable) {
            Log.e(TAG, "Échec de la mise à jour", t)
            _state.value = UpdateState.Error(app.tunz.core.ErrorMessages.from(t), release)
        }
    }

    private fun install(apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                setRequestUpdateOwnership(true)
            }
        }
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            session.openWrite("tunz.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out, 64 * 1024) }
                session.fsync(out)
            }
            val intent = Intent(context, InstallResultReceiver::class.java).setAction(ACTION_INSTALL_RESULT)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
            val pi = PendingIntent.getBroadcast(context, sessionId, intent, flags)
            session.commit(pi.intentSender)
        }
    }

    internal fun onInstallResult(status: Int, message: String?) {
        val current = _state.value
        val release = (current as? UpdateState.Installing)?.release
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> Unit // confirmation affichée par Android
            PackageInstaller.STATUS_SUCCESS -> _state.value = UpdateState.UpToDate(release?.version ?: currentVersion)
            PackageInstaller.STATUS_FAILURE_ABORTED -> _state.value = UpdateState.Error("Installation annulée.", release)
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                _state.value = UpdateState.Error("Installation refusée : l'APK n'est pas signé avec la même clé que l'app installée.", release)
            PackageInstaller.STATUS_FAILURE_STORAGE -> _state.value = UpdateState.Error("Pas assez d'espace pour installer la mise à jour.", release)
            else -> _state.value = UpdateState.Error("Installation impossible${message?.let { " : $it" } ?: ""}.", release)
        }
    }

    private fun isNewer(remote: String, local: String): Boolean {
        val r = remote.split('.', '-').mapNotNull { it.toIntOrNull() }
        val l = local.split('.', '-').mapNotNull { it.toIntOrNull() }
        for (i in 0 until maxOf(r.size, l.size)) {
            val a = r.getOrElse(i) { 0 }
            val b = l.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return false
    }

    companion object {
        const val ACTION_INSTALL_RESULT = "app.tunz.INSTALL_RESULT"
        private const val TAG = "TunzUpdate"
    }
}

/** Reçoit le résultat de l'installation (et affiche la confirmation d'Android si besoin). */
@dagger.hilt.android.AndroidEntryPoint
class InstallResultReceiver : BroadcastReceiver() {
    @Inject lateinit var checker: AppUpdateChecker
    @Inject lateinit var messenger: Messenger

    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @Suppress("DEPRECATION")
            val confirm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
            } else intent.getParcelableExtra(Intent.EXTRA_INTENT)
            confirm?.let { runCatching { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
        }
        checker.onInstallResult(status, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
    }
}

/** Après une mise à jour, Android ferme l'app : une notification permet de la rouvrir d'un geste. */
class PackageReplacedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val open = PendingIntent.getActivity(
            context, 2,
            Intent(context, app.tunz.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = androidx.core.app.NotificationCompat.Builder(context, app.tunz.TunzApp.CHANNEL_UPDATES)
            .setSmallIcon(app.tunz.R.drawable.ic_notification)
            .setContentTitle("Tunz est à jour")
            .setContentText("Version ${BuildConfig.VERSION_NAME} installée. Touche pour rouvrir l'app.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { androidx.core.app.NotificationManagerCompat.from(context).notify(3001, n) }
    }
}
