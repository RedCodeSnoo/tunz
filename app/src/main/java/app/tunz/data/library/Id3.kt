package app.tunz.data.library

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.charset.Charset

/**
 * Lecture / écriture minimale de tags ID3v2 pour les MP3 produits par l'app.
 * On écrit de l'ID3v2.3 (le plus compatible : Windows, voitures, autres lecteurs).
 */
object Id3 {
    const val TUNZ_ID_DESC = "TUNZ_ID"

    data class Tags(
        val title: String? = null,
        val artist: String? = null,
        val album: String? = null,
        val durationMs: Long? = null,
        val cover: ByteArray? = null,
        val coverMime: String = "image/jpeg",
        val tunzId: String? = null,
    )

    /** Lit les tags ID3v2 en tête de flux (titre, artiste, pochette, identifiant Tunz). */
    fun read(input: InputStream): Tags {
        val header = ByteArray(10)
        if (input.readNBytesCompat(header) < 10) return Tags()
        if (header[0] != 'I'.code.toByte() || header[1] != 'D'.code.toByte() || header[2] != '3'.code.toByte()) return Tags()
        val major = header[3].toInt()
        val flags = header[5].toInt()
        val size = syncsafe(header, 6)
        if (size <= 0 || size > 64 * 1024 * 1024) return Tags()
        var body = ByteArray(size)
        if (input.readNBytesCompat(body) < size) return Tags()
        if (flags and 0x80 != 0 && major < 4) body = deUnsync(body)
        var pos = 0
        if (flags and 0x40 != 0) {
            val extSize = if (major >= 4) syncsafe(body, 0) else int32(body, 0) + 4
            pos += extSize
        }
        var tags = Tags()
        while (pos + 10 <= body.size) {
            val id = String(body, pos, 4, Charsets.ISO_8859_1)
            if (id[0] == '\u0000') break
            val frameSize = if (major >= 4) syncsafe(body, pos + 4) else int32(body, pos + 4)
            val dataStart = pos + 10
            if (frameSize <= 0 || dataStart + frameSize > body.size) break
            val data = body.copyOfRange(dataStart, dataStart + frameSize)
            when (id) {
                "TIT2" -> tags = tags.copy(title = decodeText(data))
                "TPE1" -> tags = tags.copy(artist = decodeText(data))
                "TALB" -> tags = tags.copy(album = decodeText(data))
                "TLEN" -> tags = tags.copy(durationMs = decodeText(data)?.toLongOrNull())
                "TXXX" -> {
                    val (desc, value) = decodeTxxx(data)
                    if (desc == TUNZ_ID_DESC) tags = tags.copy(tunzId = value)
                }
                "APIC" -> if (tags.cover == null) decodeApic(data)?.let { (mime, bytes) -> tags = tags.copy(cover = bytes, coverMime = mime) }
            }
            pos = dataStart + frameSize
        }
        return tags
    }

    fun read(file: File): Tags = file.inputStream().buffered().use { read(it) }

    /**
     * Réécrit [source] dans [output] avec de nouveaux tags : l'ancien tag ID3v2 (et un éventuel
     * ID3v1 en fin de fichier) est retiré, l'audio est copié tel quel.
     */
    fun rewrite(source: File, output: OutputStream, tags: Tags) {
        RandomAccessFile(source, "r").use { raf ->
            val length = raf.length()
            var audioStart = 0L
            // Saute tous les tags ID3v2 consécutifs en tête
            while (true) {
                if (audioStart + 10 > length) break
                raf.seek(audioStart)
                val h = ByteArray(10)
                raf.readFully(h)
                if (h[0] == 'I'.code.toByte() && h[1] == 'D'.code.toByte() && h[2] == '3'.code.toByte()) {
                    val footer = if (h[5].toInt() and 0x10 != 0) 10 else 0
                    audioStart += 10 + syncsafe(h, 6) + footer
                } else break
            }
            var audioEnd = length
            if (length - 128 > audioStart) {
                raf.seek(length - 128)
                val t = ByteArray(3)
                raf.readFully(t)
                if (t[0] == 'T'.code.toByte() && t[1] == 'A'.code.toByte() && t[2] == 'G'.code.toByte()) audioEnd = length - 128
            }
            output.write(build(tags))
            raf.seek(audioStart)
            val buf = ByteArray(64 * 1024)
            var remaining = audioEnd - audioStart
            while (remaining > 0) {
                val n = raf.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                if (n < 0) break
                output.write(buf, 0, n)
                remaining -= n
            }
        }
        output.flush()
    }

    /** Construit un tag ID3v2.3 complet (en-tête + frames + bourrage). */
    fun build(tags: Tags): ByteArray {
        val frames = ByteArrayOutputStream()
        tags.title?.let { frames.write(textFrame("TIT2", it)) }
        tags.artist?.let { frames.write(textFrame("TPE1", it)) }
        tags.album?.let { frames.write(textFrame("TALB", it)) }
        tags.durationMs?.takeIf { it > 0 }?.let { frames.write(textFrame("TLEN", it.toString())) }
        tags.tunzId?.let { frames.write(txxxFrame(TUNZ_ID_DESC, it)) }
        tags.cover?.let { frames.write(apicFrame(tags.coverMime, it)) }
        val padding = 1024
        val bodySize = frames.size() + padding
        val out = ByteArrayOutputStream(bodySize + 10)
        out.write(byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 3, 0, 0))
        out.write(toSyncsafe(bodySize))
        out.write(frames.toByteArray())
        out.write(ByteArray(padding))
        return out.toByteArray()
    }

    private val UTF16: Charset = Charsets.UTF_16LE

    private fun utf16WithBom(s: String): ByteArray = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + s.toByteArray(UTF16)

    private fun textFrame(id: String, value: String): ByteArray =
        frame(id, byteArrayOf(1) + utf16WithBom(value))

    private fun txxxFrame(desc: String, value: String): ByteArray =
        frame("TXXX", byteArrayOf(1) + utf16WithBom(desc) + byteArrayOf(0, 0) + utf16WithBom(value))

    private fun apicFrame(mime: String, data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(0) // ISO-8859-1
        out.write(mime.toByteArray(Charsets.ISO_8859_1))
        out.write(0)
        out.write(3) // couverture (recto)
        out.write(0) // description vide
        out.write(data)
        return frame("APIC", out.toByteArray())
    }

    private fun frame(id: String, data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(data.size + 10)
        out.write(id.toByteArray(Charsets.ISO_8859_1))
        out.write(byteArrayOf((data.size ushr 24).toByte(), (data.size ushr 16).toByte(), (data.size ushr 8).toByte(), data.size.toByte()))
        out.write(byteArrayOf(0, 0))
        out.write(data)
        return out.toByteArray()
    }

    private fun charsetFor(enc: Int): Charset = when (enc) {
        0 -> Charsets.ISO_8859_1
        1 -> Charsets.UTF_16
        2 -> Charsets.UTF_16BE
        else -> Charsets.UTF_8
    }

    private fun decodeText(data: ByteArray): String? {
        if (data.isEmpty()) return null
        val enc = data[0].toInt()
        return String(data, 1, data.size - 1, charsetFor(enc)).trimEnd('\u0000').trim().ifEmpty { null }
    }

    private fun terminatorIndex(data: ByteArray, from: Int, wide: Boolean): Int {
        var i = from
        if (wide) {
            while (i + 1 < data.size) {
                if (data[i] == 0.toByte() && data[i + 1] == 0.toByte()) return i
                i += 2
            }
        } else {
            while (i < data.size) {
                if (data[i] == 0.toByte()) return i
                i++
            }
        }
        return -1
    }

    private fun decodeTxxx(data: ByteArray): Pair<String?, String?> {
        if (data.isEmpty()) return null to null
        val enc = data[0].toInt()
        val wide = enc == 1 || enc == 2
        val end = terminatorIndex(data, 1, wide)
        if (end < 0) return null to null
        val cs = charsetFor(enc)
        val desc = String(data, 1, end - 1, cs).trimEnd('\u0000')
        val valueStart = end + if (wide) 2 else 1
        val value = if (valueStart < data.size) String(data, valueStart, data.size - valueStart, cs).trimEnd('\u0000') else ""
        return desc to value
    }

    private fun decodeApic(data: ByteArray): Pair<String, ByteArray>? {
        if (data.size < 4) return null
        val enc = data[0].toInt()
        val mimeEnd = terminatorIndex(data, 1, false)
        if (mimeEnd < 0) return null
        val mime = String(data, 1, mimeEnd - 1, Charsets.ISO_8859_1).ifBlank { "image/jpeg" }
        val descStart = mimeEnd + 2 // octet de type d'image
        if (descStart >= data.size) return null
        val wide = enc == 1 || enc == 2
        val descEnd = terminatorIndex(data, descStart, wide)
        if (descEnd < 0) return null
        val imgStart = descEnd + if (wide) 2 else 1
        if (imgStart >= data.size) return null
        return mime to data.copyOfRange(imgStart, data.size)
    }

    private fun syncsafe(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0x7F) shl 21) or ((b[off + 1].toInt() and 0x7F) shl 14) or
            ((b[off + 2].toInt() and 0x7F) shl 7) or (b[off + 3].toInt() and 0x7F)

    private fun int32(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 24) or ((b[off + 1].toInt() and 0xFF) shl 16) or
            ((b[off + 2].toInt() and 0xFF) shl 8) or (b[off + 3].toInt() and 0xFF)

    private fun toSyncsafe(v: Int): ByteArray = byteArrayOf(
        ((v shr 21) and 0x7F).toByte(), ((v shr 14) and 0x7F).toByte(),
        ((v shr 7) and 0x7F).toByte(), (v and 0x7F).toByte(),
    )

    private fun deUnsync(b: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(b.size)
        var i = 0
        while (i < b.size) {
            out.write(b[i].toInt())
            if (b[i] == 0xFF.toByte() && i + 1 < b.size && b[i + 1] == 0.toByte()) i++
            i++
        }
        return out.toByteArray()
    }

    private fun InputStream.readNBytesCompat(buf: ByteArray): Int {
        var total = 0
        while (total < buf.size) {
            val n = read(buf, total, buf.size - total)
            if (n < 0) break
            total += n
        }
        return total
    }
}
