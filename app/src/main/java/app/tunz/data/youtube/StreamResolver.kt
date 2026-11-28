package app.tunz.data.youtube

import android.net.Uri
import app.tunz.core.YoutubeLinks
import app.tunz.data.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

data class ResolvedStream(
    val url: String,
    val headers: Map<String, String>,
    val expiresAt: Long,
    val title: String,
    val uploader: String,
    val durationSec: Long,
)

/**
 * Récupère l'URL du flux audio d'une vidéo via NewPipeExtractor, avec un cache.
 * Les URLs YouTube expirent : on lit le paramètre « expire » et on en redemande une
 * nouvelle automatiquement quand elle est périmée ou refusée (403).
 */
@Singleton
class StreamResolver @Inject constructor(
    private val settings: SettingsRepository,
) {
    private val cache = ConcurrentHashMap<String, ResolvedStream>()

    fun invalidate(videoId: String) {
        cache.remove(videoId)
    }

    fun cached(videoId: String): ResolvedStream? = cache[videoId]

    suspend fun resolve(videoId: String, forceRefresh: Boolean = false): ResolvedStream = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            cache[videoId]?.takeIf { it.expiresAt - now > SAFETY_MARGIN_MS }?.let { return@withContext it }
        }
        val info = StreamInfo.getInfo(ServiceList.YouTube, YoutubeLinks.videoUrl(videoId))
        val stream = pickAudio(info.audioStreams, settings.current().streamHighQuality)
            ?: throw IllegalStateException("Aucun flux audio disponible pour cette vidéo.")
        val url = stream.content
        val expire = runCatching { Uri.parse(url).getQueryParameter("expire")?.toLong() }.getOrNull()
        val resolved = ResolvedStream(
            url = url,
            headers = headersFor(url),
            expiresAt = expire?.times(1000) ?: (now + DEFAULT_TTL_MS),
            title = info.name,
            uploader = info.uploaderName.orEmpty(),
            durationSec = info.duration,
        )
        cache[videoId] = resolved
        resolved
    }

    fun resolveBlocking(videoId: String): ResolvedStream = runBlocking { resolve(videoId) }

    private fun pickAudio(streams: List<AudioStream>, high: Boolean): AudioStream? {
        val usable = streams.filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }
            // Évite les pistes doublées automatiquement : on garde la piste originale si elle existe
            .let { list ->
                val original = list.filter { s -> s.audioTrackType == null || s.audioTrackType?.name == "ORIGINAL" }
                original.ifEmpty { list }
            }
        if (usable.isEmpty()) return null
        val m4a = usable.filter { it.format == MediaFormat.M4A }
        val pool = if (high) usable else m4a.ifEmpty { usable }
        return if (high) pool.maxByOrNull { it.averageBitrate.takeIf { b -> b > 0 } ?: it.bitrate }
        else pool.minByOrNull { (it.averageBitrate.takeIf { b -> b > 0 } ?: it.bitrate).let { b -> if (b <= 0) Int.MAX_VALUE else b } }
    }

    private fun headersFor(url: String): Map<String, String> {
        val ua = when {
            url.contains("c=VISIONOS", ignoreCase = true) -> runCatching { YoutubeParsingHelper.getVisionOsUserAgent(Localization.DEFAULT) }.getOrNull()
            else -> null
        } ?: NewPipeDownloader.USER_AGENT
        return mapOf("User-Agent" to ua)
    }

    companion object {
        const val SCHEME = "tunz"
        private const val SAFETY_MARGIN_MS = 10 * 60 * 1000L
        private const val DEFAULT_TTL_MS = 4 * 60 * 60 * 1000L

        fun streamUri(videoId: String): Uri = Uri.parse("$SCHEME://stream/$videoId")
        fun videoIdOf(uri: Uri?): String? =
            if (uri?.scheme == SCHEME) uri.lastPathSegment else null
    }
}
