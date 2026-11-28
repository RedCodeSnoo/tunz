package app.tunz.data.update

import android.os.Build
import app.tunz.BuildConfig
import app.tunz.core.UserFacingException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject
import javax.inject.Singleton

data class AppRelease(
    val version: String,
    val pageUrl: String,
    val apkUrl: String?,
    val isNewer: Boolean,
)

@Serializable
private data class GhAsset(val name: String, @SerialName("browser_download_url") val url: String)

@Serializable
private data class GhRelease(
    @SerialName("tag_name") val tag: String,
    @SerialName("html_url") val htmlUrl: String,
    val assets: List<GhAsset> = emptyList(),
)

/** Vérifie s'il existe une version plus récente de l'app dans les Releases GitHub. */
@Singleton
class AppUpdateChecker @Inject constructor(
    private val client: OkHttpClient,
) {
    private val json = Json { ignoreUnknownKeys = true }

    val repository: String get() = BuildConfig.GITHUB_REPO

    suspend fun check(): AppRelease = withContext(Dispatchers.IO) {
        if (repository.isBlank()) throw UserFacingException("Dépôt GitHub non configuré dans cette version de l'app.")
        val req = Request.Builder()
            .url("https://api.github.com/repos/$repository/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .build()
        val release = client.newCall(req).execute().use { r ->
            if (r.code == 404) throw UserFacingException("Aucune version publiée pour l'instant (ou dépôt privé).")
            if (!r.isSuccessful) throw UserFacingException("GitHub ne répond pas (code ${r.code}).")
            json.decodeFromString(GhRelease.serializer(), r.body.string())
        }
        val abi = Build.SUPPORTED_ABIS.firstOrNull { it == "arm64-v8a" || it == "armeabi-v7a" } ?: "arm64-v8a"
        val apk = release.assets.firstOrNull { it.name.endsWith(".apk") && it.name.contains(abi) }
            ?: release.assets.firstOrNull { it.name.endsWith(".apk") }
        val remote = release.tag.removePrefix("v")
        AppRelease(remote, release.htmlUrl, apk?.url, isNewer(remote, BuildConfig.VERSION_NAME.removeSuffix("-debug")))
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
}
