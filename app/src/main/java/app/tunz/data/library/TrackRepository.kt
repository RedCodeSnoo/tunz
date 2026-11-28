package app.tunz.data.library

import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import app.tunz.core.AccessRequester
import app.tunz.core.FileNames
import app.tunz.core.UserFacingException
import app.tunz.core.YoutubeLinks
import app.tunz.data.db.TrackDao
import app.tunz.data.db.TrackEntity
import app.tunz.data.settings.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import javax.inject.Inject
import javax.inject.Singleton

data class StoredFile(val uri: Uri, val displayName: String, val size: Long)

@Singleton
class TrackRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: TrackDao,
    private val covers: Covers,
    private val settings: SettingsRepository,
    private val accessRequester: AccessRequester,
) {
    private val resolver get() = context.contentResolver
    private val collection: Uri get() = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    val tracks: Flow<List<TrackEntity>> = dao.observeAll()
    val downloadedIds: Flow<Set<String>> = dao.observeIds().map { it.toSet() }
    val favorites: Flow<List<TrackEntity>> = dao.observeFavorites()
    val mostPlayed: Flow<List<TrackEntity>> = dao.observeMostPlayed()
    val recent: Flow<List<TrackEntity>> = dao.observeRecent()

    fun observe(id: String): Flow<TrackEntity?> = dao.observe(id)
    suspend fun get(id: String): TrackEntity? = dao.get(id)
    suspend fun getMany(ids: List<String>): List<TrackEntity> {
        val map = dao.getMany(ids).associateBy { it.videoId }
        return ids.mapNotNull { map[it] }
    }
    suspend fun getAll(): List<TrackEntity> = dao.getAll()
    suspend fun upsert(track: TrackEntity) = dao.upsert(track)
    suspend fun setFavorite(id: String, favorite: Boolean) = dao.setFavorite(id, favorite)
    suspend fun incrementPlayCount(id: String) = dao.incrementPlayCount(id, System.currentTimeMillis())
    suspend fun mergeStats(id: String, favorite: Boolean, playCount: Int) = dao.mergeStats(id, favorite, playCount)

    // ---------- Écriture dans MediaStore (Musique/Tunz/) ----------

    /** Copie un MP3 préparé dans le dossier public Musique/<dossier>/. */
    suspend fun storeMp3(source: File, artist: String, title: String): StoredFile = withContext(Dispatchers.IO) {
        val relativePath = settings.current().relativePath
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, uniqueName(FileNames.mp3Name(artist, title), relativePath, null))
            put(MediaStore.Audio.Media.MIME_TYPE, "audio/mpeg")
            put(MediaStore.Audio.Media.RELATIVE_PATH, relativePath)
            put(MediaStore.Audio.Media.TITLE, title)
            put(MediaStore.Audio.Media.ARTIST, artist)
            put(MediaStore.Audio.Media.IS_MUSIC, 1)
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values)
            ?: throw UserFacingException("Impossible de créer le fichier dans Musique/. Vérifie l'espace de stockage.")
        try {
            resolver.openOutputStream(uri, "w")?.use { out -> source.inputStream().use { it.copyTo(out, 64 * 1024) } }
                ?: throw UserFacingException("Impossible d'écrire le fichier MP3.")
            resolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw t
        }
        StoredFile(uri, queryDisplayName(uri) ?: FileNames.mp3Name(artist, title), source.length())
    }

    private fun queryDisplayName(uri: Uri): String? =
        resolver.query(uri, arrayOf(MediaStore.Audio.Media.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }

    private fun nameTaken(name: String, relativePath: String, excludeUri: Uri?): Boolean {
        val excludeId = excludeUri?.let { runCatching { ContentUris.parseId(it) }.getOrNull() } ?: -1L
        return resolver.query(
            collection,
            arrayOf(MediaStore.Audio.Media._ID),
            "${MediaStore.Audio.Media.DISPLAY_NAME} = ? AND ${MediaStore.Audio.Media.RELATIVE_PATH} = ? AND ${MediaStore.Audio.Media._ID} != ?",
            arrayOf(name, relativePath, excludeId.toString()),
            null,
        )?.use { it.count > 0 } ?: false
    }

    private fun uniqueName(base: String, relativePath: String, excludeUri: Uri?): String {
        if (!runCatching { nameTaken(base, relativePath, excludeUri) }.getOrDefault(false)) return base
        val stem = base.removeSuffix(".mp3")
        for (i in 2..99) {
            val candidate = "$stem ($i).mp3"
            if (!runCatching { nameTaken(candidate, relativePath, excludeUri) }.getOrDefault(false)) return candidate
        }
        return "$stem (${System.currentTimeMillis()}).mp3"
    }

    private fun relativePathOf(uri: Uri): String? =
        resolver.query(uri, arrayOf(MediaStore.Audio.Media.RELATIVE_PATH), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }

    /** Exécute [block] ; si Android refuse l'écriture (fichier non créé par cette installation), demande l'accès. */
    private suspend fun <T> withWriteAccess(uri: Uri, block: suspend () -> T): T {
        return try {
            block()
        } catch (e: SecurityException) {
            val sender = when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ->
                    MediaStore.createWriteRequest(resolver, listOf(uri)).intentSender
                e is RecoverableSecurityException -> e.userAction.actionIntent.intentSender
                else -> throw e
            }
            if (!accessRequester.request(sender)) throw UserFacingException("Autorisation refusée : le fichier n'a pas été modifié.")
            block()
        }
    }

    // ---------- Renommage ----------

    /**
     * Renomme un morceau : met à jour les tags ID3 du MP3, renomme le fichier
     * en « Artiste - Titre.mp3 » et met à jour la base (les playlists suivent).
     */
    suspend fun rename(videoId: String, newTitle: String, newArtist: String): TrackEntity = withContext(Dispatchers.IO) {
        val track = dao.get(videoId) ?: throw UserFacingException("Morceau introuvable.")
        val title = newTitle.trim().ifBlank { track.title }
        val artist = newArtist.trim().ifBlank { track.artist }
        val uri = Uri.parse(track.contentUri)

        withWriteAccess(uri) {
            // 1. Métadonnées : on réécrit le fichier via une copie temporaire
            val temp = File(context.cacheDir, "rename_${System.nanoTime()}.mp3")
            try {
                resolver.openInputStream(uri)?.use { input -> temp.outputStream().use { input.copyTo(it) } }
                    ?: throw FileNotFoundException()
                val old = runCatching { Id3.read(temp) }.getOrDefault(Id3.Tags())
                val cover = old.cover ?: track.coverPath?.let { p -> File(p).takeIf { it.exists() }?.readBytes() }
                val tags = Id3.Tags(
                    title = title,
                    artist = artist,
                    durationMs = old.durationMs ?: (track.durationSec * 1000),
                    cover = cover,
                    coverMime = if (old.cover != null) old.coverMime else "image/jpeg",
                    tunzId = videoId,
                )
                try {
                    resolver.openOutputStream(uri, "wt")?.use { out -> Id3.rewrite(temp, out, tags) }
                        ?: throw FileNotFoundException()
                } catch (t: Throwable) {
                    if (t is SecurityException) throw t
                    // Restauration du fichier d'origine en cas d'échec en cours d'écriture
                    runCatching { resolver.openOutputStream(uri, "wt")?.use { out -> temp.inputStream().use { it.copyTo(out) } } }
                    throw t
                }
            } finally {
                temp.delete()
            }
        }

        // 2. Nom du fichier
        val relativePath = runCatching { relativePathOf(uri) }.getOrNull() ?: settings.current().relativePath
        val wanted = uniqueName(FileNames.mp3Name(artist, title), relativePath, uri)
        var finalName = track.fileName
        runCatching {
            withWriteAccess(uri) {
                resolver.update(
                    uri,
                    ContentValues().apply {
                        put(MediaStore.Audio.Media.DISPLAY_NAME, wanted)
                        put(MediaStore.Audio.Media.TITLE, title)
                        put(MediaStore.Audio.Media.ARTIST, artist)
                    },
                    null, null,
                )
            }
            finalName = queryDisplayName(uri) ?: wanted
        }.onFailure { if (it is UserFacingException) throw it }

        dao.rename(videoId, title, artist, finalName)
        dao.get(videoId)!!
    }

    // ---------- Suppression ----------

    /** Supprime les MP3 du téléphone et les retire de la bibliothèque (et donc des playlists). */
    suspend fun delete(ids: List<String>): Int = withContext(Dispatchers.IO) {
        val tracks = dao.getMany(ids)
        val denied = mutableListOf<TrackEntity>()
        val deleted = mutableListOf<String>()
        for (t in tracks) {
            val uri = Uri.parse(t.contentUri)
            try {
                resolver.delete(uri, null, null)
                deleted += t.videoId
            } catch (e: SecurityException) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R && e is RecoverableSecurityException) {
                    if (accessRequester.request(e.userAction.actionIntent.intentSender)) {
                        runCatching { resolver.delete(uri, null, null) }
                        deleted += t.videoId
                    }
                } else denied += t
            } catch (_: Exception) {
                deleted += t.videoId // fichier déjà absent
            }
        }
        if (denied.isNotEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val sender = MediaStore.createDeleteRequest(resolver, denied.map { Uri.parse(it.contentUri) }).intentSender
            if (accessRequester.request(sender)) deleted += denied.map { it.videoId }
        }
        deleted.forEach { covers.delete(it) }
        dao.delete(deleted)
        deleted.size
    }

    // ---------- Synchronisation avec le dossier ----------

    /** Retire de la bibliothèque les morceaux dont le MP3 a été supprimé hors de l'app. */
    suspend fun syncWithStorage(): Int = withContext(Dispatchers.IO) {
        val missing = dao.getAll().filter { track ->
            val uri = Uri.parse(track.contentUri)
            val visible = runCatching {
                resolver.query(uri, arrayOf(MediaStore.Audio.Media._ID), null, null, null)?.use { it.count > 0 }
            }.getOrNull()
            if (visible == true) return@filter false
            // Pas visible : on vérifie qu'il est vraiment absent (et pas seulement inaccessible)
            try {
                resolver.openFileDescriptor(uri, "r")?.close()
                false
            } catch (_: FileNotFoundException) {
                true
            } catch (_: IllegalArgumentException) {
                true
            } catch (_: SecurityException) {
                false
            } catch (_: Exception) {
                false
            }
        }
        if (missing.isNotEmpty()) {
            missing.forEach { covers.delete(it.videoId) }
            dao.delete(missing.map { it.videoId })
        }
        missing.size
    }

    /**
     * Parcourt Musique/<dossier>/ et ajoute à la bibliothèque les MP3 qui n'y sont pas
     * (utile après une réinstallation). Nécessite la permission de lecture audio.
     */
    suspend fun rescan(): Int = withContext(Dispatchers.IO) {
        val relativePath = settings.current().relativePath
        val existing = dao.getAll().associateBy { it.videoId }
        val byUri = existing.values.associateBy { it.contentUri }
        var added = 0
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DATE_ADDED,
        )
        val cursor = resolver.query(
            collection, projection,
            "${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?", arrayOf("$relativePath%"),
            null,
        ) ?: return@withContext 0
        cursor.use { c ->
            while (c.moveToNext()) {
                val mediaId = c.getLong(0)
                val uri = ContentUris.withAppendedId(collection, mediaId)
                if (byUri.containsKey(uri.toString())) continue
                val displayName = c.getString(1) ?: continue
                if (!displayName.endsWith(".mp3", ignoreCase = true)) continue
                val tags = runCatching { resolver.openInputStream(uri)?.buffered()?.use { Id3.read(it) } }.getOrNull() ?: Id3.Tags()
                val id = tags.tunzId?.takeIf { it.isNotBlank() } ?: "local_$mediaId"
                val known = existing[id]
                if (known != null) {
                    // Même morceau, nouveau fichier (ex. après réinstallation) : on met l'URI à jour
                    dao.upsert(known.copy(contentUri = uri.toString(), fileName = displayName))
                    continue
                }
                val coverPath = tags.cover?.let { bytes -> runCatching { covers.save(id, bytes) }.getOrNull() }
                val isYoutube = Regex("^[A-Za-z0-9_-]{11}$").matches(id)
                val nameParts = displayName.removeSuffix(".mp3").split(" - ", limit = 2)
                dao.upsert(
                    TrackEntity(
                        videoId = id,
                        title = tags.title ?: c.getString(2)?.takeIf { it.isNotBlank() } ?: nameParts.last(),
                        artist = tags.artist ?: c.getString(3)?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: nameParts.first(),
                        durationSec = c.getLong(4) / 1000,
                        contentUri = uri.toString(),
                        fileName = displayName,
                        sizeBytes = c.getLong(5),
                        thumbnailUrl = if (isYoutube) YoutubeLinks.thumbnail(id) else null,
                        coverPath = coverPath,
                        addedAt = c.getLong(6) * 1000,
                    )
                )
                added++
            }
        }
        added
    }
}
