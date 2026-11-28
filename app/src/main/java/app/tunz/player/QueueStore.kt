package app.tunz.player

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class SavedQueue(
    val items: List<Playable>,
    val index: Int,
    val positionMs: Long,
)

/** Sauvegarde de la file d'attente et de la position, pour reprendre au relancement. */
@Singleton
class QueueStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val file: File get() = File(context.filesDir, "queue.json")
    private val lock = Any()

    fun save(queue: SavedQueue) {
        synchronized(lock) {
            runCatching {
                val tmp = File(context.filesDir, "queue.json.tmp")
                tmp.writeText(json.encodeToString(SavedQueue.serializer(), queue))
                tmp.renameTo(file)
            }
        }
    }

    fun load(): SavedQueue? = synchronized(lock) {
        runCatching { json.decodeFromString(SavedQueue.serializer(), file.readText()) }.getOrNull()
            ?.takeIf { it.items.isNotEmpty() }
    }
}

/**
 * Les MediaItems envoyés par le MediaController à la session perdent leurs métadonnées :
 * le service (même processus) retrouve ici l'élément complet à partir de son ID.
 */
@Singleton
class PlayableRegistry @Inject constructor() {
    private val byId = java.util.concurrent.ConcurrentHashMap<String, Playable>()
    private val byUri = java.util.concurrent.ConcurrentHashMap<String, Playable>()

    fun register(items: List<Playable>) = items.forEach {
        byId[it.videoId] = it
        byUri[it.uri] = it
    }

    fun get(id: String): Playable? = if (id.isEmpty()) null else byId[id]
    fun byUri(uri: String?): Playable? = uri?.let { byUri[it] }
}
