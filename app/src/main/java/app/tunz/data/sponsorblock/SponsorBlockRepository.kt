package app.tunz.data.sponsorblock

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

data class SkipSegment(val startMs: Long, val endMs: Long, val category: String)

@Serializable
private data class SbSegment(val segment: List<Double>, val category: String = "")

/** Segments SponsorBlock (intros, sponsors, passages sans musique…) à sauter en écoute en ligne. */
@Singleton
class SponsorBlockRepository @Inject constructor(
    private val client: OkHttpClient,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val cache = ConcurrentHashMap<String, List<SkipSegment>>()

    suspend fun segments(videoId: String): List<SkipSegment> = withContext(Dispatchers.IO) {
        cache[videoId]?.let { return@withContext it }
        val url = "https://sponsor.ajay.app/api/skipSegments".toHttpUrl().newBuilder()
            .addQueryParameter("videoID", videoId)
            .addQueryParameter("categories", CATEGORIES)
            .build()
        val result = runCatching {
            client.newCall(Request.Builder().url(url).build()).execute().use { r ->
                when {
                    r.code == 404 -> emptyList()
                    !r.isSuccessful -> null
                    else -> json.decodeFromString<List<SbSegment>>(r.body.string())
                        .filter { it.segment.size >= 2 }
                        .map { SkipSegment((it.segment[0] * 1000).toLong(), (it.segment[1] * 1000).toLong(), it.category) }
                        .filter { it.endMs > it.startMs }
                        .sortedBy { it.startMs }
                }
            }
        }.getOrNull()
        if (result != null) cache[videoId] = result
        result.orEmpty()
    }

    companion object {
        private const val CATEGORIES = "[\"sponsor\",\"intro\",\"outro\",\"selfpromo\",\"interaction\",\"music_offtopic\",\"preview\"]"
    }
}
