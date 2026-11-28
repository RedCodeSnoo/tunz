package app.tunz.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import java.util.Locale

object Format {
    fun duration(totalSec: Long): String {
        if (totalSec <= 0) return "--:--"
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        return if (h > 0) String.format(Locale.FRANCE, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.FRANCE, "%d:%02d", m, s)
    }

    fun durationMs(ms: Long): String = duration(ms / 1000).let { if (ms in 0..999) "0:00" else it }

    fun longDuration(totalSec: Long): String {
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        return when {
            h > 0 -> "$h h ${m.toString().padStart(2, '0')} min"
            else -> "$m min"
        }
    }

    fun size(bytes: Long): String {
        if (bytes < 1024) return "$bytes o"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format(Locale.FRANCE, "%.0f Ko", kb)
        val mb = kb / 1024.0
        if (mb < 1024) return String.format(Locale.FRANCE, "%.1f Mo", mb)
        return String.format(Locale.FRANCE, "%.2f Go", mb / 1024.0)
    }

    fun trackCount(n: Int): String = if (n <= 1) "$n morceau" else "$n morceaux"
}

object FileNames {
    private val forbidden = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")

    fun clean(part: String): String =
        part.replace(forbidden, " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trim('.')
            .take(90)
            .ifBlank { "Sans titre" }

    fun mp3Name(artist: String, title: String): String = "${clean(artist)} - ${clean(title)}.mp3"
}

/** Nettoie le nom de chaîne pour en faire un nom d'artiste. */
object ArtistNames {
    fun fromChannel(channel: String?): String {
        val c = channel?.trim().orEmpty()
        return c.removeSuffix(" - Topic")
            .removeSuffix("VEVO")
            .trim()
            .ifBlank { "Artiste inconnu" }
    }

    private val noise = Regex(
        """\s*[(\[](official|officiel|clip|lyrics?|paroles|audio|video|vidéo|visualizer|hd|hq|4k|music video)[^)\]]*[)\]]""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Titre propre pour le MP3 : retire « Artiste - » quand il répète l'artiste,
     * et les mentions du type « (Official Video) », « [Lyrics] », « (Clip officiel) ».
     */
    fun cleanTitle(title: String, artist: String): String {
        var t = title.trim()
        val parts = t.split(" - ", " – ", " — ", limit = 2)
        if (parts.size == 2 && parts[0].trim().equals(artist.trim(), ignoreCase = true)) t = parts[1]
        t = t.replace(noise, "").trim()
        return t.ifBlank { title.trim() }
    }
}

sealed interface YoutubeLink {
    data class Video(val id: String) : YoutubeLink
    data class Playlist(val id: String) : YoutubeLink
}

object YoutubeLinks {
    private val idRegex = Regex("^[A-Za-z0-9_-]{11}$")
    private val urlInText = Regex("https?://\\S+")

    /** Extrait un lien YouTube d'un texte (barre de recherche ou partage). */
    fun parse(text: String?): YoutubeLink? {
        if (text.isNullOrBlank()) return null
        val raw = urlInText.find(text)?.value ?: text.trim().takeIf { it.contains("youtu") } ?: return null
        val uri = runCatching { Uri.parse(if (raw.startsWith("http")) raw else "https://$raw") }.getOrNull() ?: return null
        val host = uri.host?.lowercase() ?: return null
        if (!host.contains("youtube.com") && !host.contains("youtu.be")) return null
        val list = uri.getQueryParameter("list")
        val video = when {
            host.contains("youtu.be") -> uri.pathSegments.firstOrNull()
            uri.path?.startsWith("/watch") == true -> uri.getQueryParameter("v")
            uri.pathSegments.size >= 2 && uri.pathSegments[0] in setOf("shorts", "embed", "live", "v") -> uri.pathSegments[1]
            else -> null
        }?.takeIf { idRegex.matches(it) }
        return when {
            video != null -> YoutubeLink.Video(video)
            list != null -> YoutubeLink.Playlist(list)
            else -> null
        }
    }

    fun videoUrl(id: String) = "https://www.youtube.com/watch?v=$id"
    fun playlistUrl(id: String) = "https://www.youtube.com/playlist?list=$id"
    fun thumbnail(id: String) = "https://i.ytimg.com/vi/$id/mqdefault.jpg"

    fun extractVideoId(url: String?): String? {
        val link = parse(url)
        return (link as? YoutubeLink.Video)?.id
    }
}

object Network {
    fun isConnected(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun isUnmetered(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }
}
