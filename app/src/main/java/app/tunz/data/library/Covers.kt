package app.tunz.data.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min

/** Pochettes : téléchargement de la miniature YouTube, recadrage carré, stockage local. */
@Singleton
class Covers @Inject constructor(
    @ApplicationContext private val context: Context,
    private val client: OkHttpClient,
) {
    private val dir: File get() = File(context.filesDir, "covers").apply { mkdirs() }
    private val playlistDir: File get() = File(context.filesDir, "playlist_covers").apply { mkdirs() }

    fun fileFor(videoId: String): File = File(dir, "${videoId.replace(Regex("[^A-Za-z0-9_-]"), "_")}.jpg")

    /** Télécharge la meilleure miniature disponible et renvoie un JPEG carré (ou null). */
    suspend fun fetchSquareCover(videoId: String): ByteArray? = withContext(Dispatchers.IO) {
        val candidates = listOf("maxresdefault", "sddefault", "hqdefault", "mqdefault")
        for (name in candidates) {
            val bytes = runCatching {
                client.newCall(Request.Builder().url("https://i.ytimg.com/vi/$videoId/$name.jpg").build()).execute().use { r ->
                    if (r.isSuccessful) r.body.bytes() else null
                }
            }.getOrNull() ?: continue
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: continue
            // L'image « pas disponible » de YouTube fait 120x90 : on l'ignore
            if (bmp.width <= 120) continue
            return@withContext toSquareJpeg(bmp)
        }
        null
    }

    /**
     * Recadre au centre en carré. Les miniatures 4:3 (hq/sd) contiennent des bandes noires
     * autour d'une image 16:9 : on prend un carré de côté largeur × 9/16 pour les éviter.
     */
    fun toSquareJpeg(src: Bitmap, maxSize: Int = 720): ByteArray {
        val side = min(src.height, src.width * 9 / 16).coerceAtLeast(1)
        val x = (src.width - side) / 2
        val y = (src.height - side) / 2
        var square = Bitmap.createBitmap(src, x, y, side, side)
        if (side > maxSize) square = Bitmap.createScaledBitmap(square, maxSize, maxSize, true)
        val out = ByteArrayOutputStream()
        square.compress(Bitmap.CompressFormat.JPEG, 90, out)
        return out.toByteArray()
    }

    fun save(videoId: String, jpeg: ByteArray): String {
        val f = fileFor(videoId)
        f.writeBytes(jpeg)
        return f.absolutePath
    }

    fun delete(videoId: String) {
        fileFor(videoId).delete()
    }

    /** Copie l'image de fond choisie dans la galerie (redimensionnée), renvoie son chemin. */
    suspend fun saveBackground(uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching null
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            var sample = 1
            while (maxOf(opts.outWidth, opts.outHeight) / (sample * 2) >= 2000) sample *= 2
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
                ?: return@runCatching null
            context.filesDir.listFiles { f -> f.name.startsWith("background_") }?.forEach { it.delete() }
            val f = File(context.filesDir, "background_${System.currentTimeMillis()}.jpg")
            f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            f.absolutePath
        }.getOrNull()
    }

    fun deleteBackgrounds() {
        context.filesDir.listFiles { f -> f.name.startsWith("background_") }?.forEach { it.delete() }
    }

    /** Copie une image choisie par l'utilisateur comme pochette de playlist. */
    suspend fun savePlaylistCover(playlistId: Long, uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching null
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@runCatching null
            val side = min(bmp.width, bmp.height)
            var square = Bitmap.createBitmap(bmp, (bmp.width - side) / 2, (bmp.height - side) / 2, side, side)
            if (side > 800) square = Bitmap.createScaledBitmap(square, 800, 800, true)
            val f = File(playlistDir, "pl_${playlistId}_${System.currentTimeMillis()}.jpg")
            playlistDir.listFiles { file -> file.name.startsWith("pl_${playlistId}_") }?.forEach { it.delete() }
            f.outputStream().use { square.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            f.absolutePath
        }.getOrNull()
    }
}
