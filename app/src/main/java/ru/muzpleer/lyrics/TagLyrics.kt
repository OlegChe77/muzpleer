package ru.muzpleer.lyrics

import ru.muzpleer.text.TextFix
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.Charset

/** Откуда читать байты файла: с любого места (у M4A заголовок бывает в конце). */
interface ByteSource {
    val size: Long
    /** До [len] байт с [pos]; меньше — если файл кончился. */
    fun read(pos: Long, len: Int): ByteArray
}

class ArraySource(private val b: ByteArray) : ByteSource {
    override val size get() = b.size.toLong()
    override fun read(pos: Long, len: Int): ByteArray {
        if (pos < 0 || pos >= b.size) return ByteArray(0)
        return b.copyOfRange(pos.toInt(), minOf(b.size.toLong(), pos + len).toInt())
    }
}

class ChannelSource(private val ch: FileChannel) : ByteSource {
    override val size: Long = ch.size()
    override fun read(pos: Long, len: Int): ByteArray {
        if (pos < 0 || pos >= size || len <= 0) return ByteArray(0)
        val buf = ByteBuffer.allocate(minOf(len.toLong(), size - pos).toInt())
        var p = pos
        while (buf.hasRemaining()) {
            val n = ch.read(buf, p)
            if (n <= 0) break
            p += n
        }
        return buf.array().copyOf(buf.position())
    }
}

/**
 * Слова, встроенные в теги: ID3v2 (USLT, SYLT, TXXX:LYRICS) в MP3, Vorbis-комментарий LYRICS
 * во FLAC и OGG/Opus, атом ©lyr в M4A.
 */
object TagLyrics {
    private const val MAX_TAG = 32 shl 20
    private val LYRIC_KEYS = listOf("LYRICS", "UNSYNCEDLYRICS", "UNSYNCED LYRICS", "SYNCEDLYRICS")

    fun read(src: ByteSource): Lyrics? {
        val head = src.read(0, 12)
        if (head.size < 4) return null
        return when {
            head.startsWith("ID3") -> {
                val id3 = id3(src)
                id3 ?: run {
                    // FLAC с ID3 впереди
                    val end = id3End(head)
                    if (src.read(end, 4).startsWith("fLaC")) flac(src, end) else null
                }
            }
            head.startsWith("fLaC") -> flac(src, 0)
            head.startsWith("OggS") -> ogg(src)
            head.size >= 8 && String(head, 4, 4, Charsets.ISO_8859_1) == "ftyp" -> mp4(src)
            else -> null
        }
    }

    private fun ByteArray.startsWith(s: String) =
        size >= s.length && s.indices.all { this[it] == s[it].code.toByte() }

    private fun u8(b: ByteArray, i: Int) = b[i].toInt() and 0xFF
    private fun be32(b: ByteArray, i: Int) = (u8(b, i) shl 24) or (u8(b, i + 1) shl 16) or (u8(b, i + 2) shl 8) or u8(b, i + 3)
    private fun le32(b: ByteArray, i: Int) = u8(b, i) or (u8(b, i + 1) shl 8) or (u8(b, i + 2) shl 16) or (u8(b, i + 3) shl 24)
    private fun syncsafe(b: ByteArray, i: Int) =
        (u8(b, i) and 0x7F shl 21) or (u8(b, i + 1) and 0x7F shl 14) or (u8(b, i + 2) and 0x7F shl 7) or (u8(b, i + 3) and 0x7F)

    // ---------- ID3v2 ----------

    private fun id3End(head: ByteArray): Long = 10L + syncsafe(head, 6) + if (u8(head, 5) and 0x10 != 0) 10 else 0

    private fun id3(src: ByteSource): Lyrics? {
        val h = src.read(0, 10)
        if (h.size < 10) return null
        val ver = u8(h, 3)
        if (ver !in 2..4) return null
        val flags = u8(h, 5)
        val size = syncsafe(h, 6)
        if (size <= 0 || size > MAX_TAG) return null
        var tag = src.read(10, size)
        if (ver < 4 && flags and 0x80 != 0) tag = unsync(tag)
        var p = 0
        if (ver >= 3 && flags and 0x40 != 0 && tag.size >= 4) {
            p = if (ver == 3) 4 + be32(tag, 0) else syncsafe(tag, 0)
        }

        var sylt: Lyrics? = null
        var uslt: String? = null
        var txxx: String? = null
        val idLen = if (ver == 2) 3 else 4
        val hdrLen = if (ver == 2) 6 else 10
        while (p + hdrLen <= tag.size) {
            if (tag[p] == 0.toByte()) break // дальше пустое место
            val id = String(tag, p, idLen, Charsets.ISO_8859_1)
            val len = when (ver) {
                2 -> (u8(tag, p + 3) shl 16) or (u8(tag, p + 4) shl 8) or u8(tag, p + 5)
                3 -> be32(tag, p + 4)
                else -> syncsafe(tag, p + 4)
            }
            if (len < 0 || p + hdrLen + len > tag.size) break
            var data = tag.copyOfRange(p + hdrLen, p + hdrLen + len)
            p += hdrLen + len
            if (ver == 4) {
                val ff = u8(tag, p - len - 1)
                if (ff and 0x0C != 0) continue // сжато или зашифровано
                if (ff and 0x01 != 0 && data.size >= 4) data = data.copyOfRange(4, data.size)
                if (ff and 0x02 != 0) data = unsync(data)
            } else if (ver == 3) {
                val ff = u8(tag, p - len - 1)
                if (ff and 0xC0 != 0) continue
            }
            runCatching {
                when (id) {
                    "USLT", "ULT" -> if (uslt == null) uslt = usltText(data)
                    "SYLT", "SLT" -> if (sylt == null) sylt = syltLyrics(data)
                    "TXXX", "TXX" -> if (txxx == null) txxx = txxxLyrics(data)
                }
            }
        }
        return sylt ?: Lrc.parse(uslt) ?: Lrc.parse(txxx)
    }

    private fun unsync(b: ByteArray): ByteArray {
        val out = java.io.ByteArrayOutputStream(b.size)
        var i = 0
        while (i < b.size) {
            out.write(b[i].toInt())
            if (b[i] == 0xFF.toByte() && i + 1 < b.size && b[i + 1] == 0.toByte()) i++
            i++
        }
        return out.toByteArray()
    }

    private fun charset(enc: Int): Charset = when (enc) {
        1 -> Charsets.UTF_16
        2 -> Charsets.UTF_16BE
        3 -> Charsets.UTF_8
        else -> Charsets.ISO_8859_1
    }

    /** Конец строки с [from] в кодировке [enc]: индекс нуля-окончания (или конец данных). */
    private fun term(b: ByteArray, from: Int, enc: Int): Int {
        if (enc == 1 || enc == 2) {
            var i = from
            while (i + 1 < b.size) {
                if (b[i] == 0.toByte() && b[i + 1] == 0.toByte()) return i
                i += 2
            }
            return b.size
        }
        var i = from
        while (i < b.size && b[i] != 0.toByte()) i++
        return i
    }

    private fun termLen(enc: Int) = if (enc == 1 || enc == 2) 2 else 1

    private fun str(b: ByteArray, from: Int, to: Int, enc: Int): String {
        if (to <= from) return ""
        val s = String(b, from, to - from, charset(enc))
        // Старые теги часто записаны в cp1251, а помечены как Latin-1.
        return if (enc == 0) s.split('\n').joinToString("\n") { TextFix.fix(it) } else s.removePrefix("﻿")
    }

    private fun usltText(d: ByteArray): String? {
        if (d.size < 5) return null
        val enc = u8(d, 0)
        val descEnd = term(d, 4, enc)
        val start = minOf(d.size, descEnd + termLen(enc))
        return str(d, start, term(d, start, enc), enc).takeIf { it.isNotBlank() }
    }

    private fun txxxLyrics(d: ByteArray): String? {
        if (d.size < 2) return null
        val enc = u8(d, 0)
        val descEnd = term(d, 1, enc)
        val desc = str(d, 1, descEnd, enc).trim().uppercase()
        if (desc !in LYRIC_KEYS) return null
        val start = minOf(d.size, descEnd + termLen(enc))
        return str(d, start, term(d, start, enc), enc).takeIf { it.isNotBlank() }
    }

    /** SYLT с метками в миллисекундах. */
    private fun syltLyrics(d: ByteArray): Lyrics? {
        if (d.size < 7) return null
        val enc = u8(d, 0)
        if (u8(d, 4) != 2) return null // время в кадрах MPEG — не берём
        var p = term(d, 6, enc) + termLen(enc)
        val lines = ArrayList<LyricLine>()
        // UTF-16 с меткой порядка байт: метка бывает только у первой строки.
        var cs = charset(enc)
        while (p < d.size) {
            val e = term(d, p, enc)
            if (e + termLen(enc) + 4 > d.size) break
            var text: String
            if (enc == 1 && e - p >= 2 && (d[p] == 0xFF.toByte() || d[p] == 0xFE.toByte())) {
                cs = if (d[p] == 0xFF.toByte()) Charsets.UTF_16LE else Charsets.UTF_16BE
                text = String(d, p + 2, e - p - 2, cs)
            } else if (enc == 1) {
                text = String(d, p, e - p, cs)
            } else {
                text = str(d, p, e, enc)
            }
            val t = be32(d, e + termLen(enc)).toLong() and 0xFFFFFFFFL
            text = text.replace('\r', '\n').trim()
            lines += LyricLine(t, text)
            p = e + termLen(enc) + 4
        }
        if (lines.none { it.text.isNotEmpty() }) return null
        return Lyrics(lines.sortedBy { it.timeMs }, synced = true)
    }

    // ---------- Vorbis-комментарии (FLAC, OGG) ----------

    private fun vorbisLyrics(b: ByteArray, start: Int): Lyrics? {
        var p = start
        if (p + 4 > b.size) return null
        p += 4 + le32(b, p) // производитель
        if (p + 4 > b.size || p < 0) return null
        val n = le32(b, p)
        p += 4
        val found = HashMap<String, String>()
        repeat(n) {
            if (p + 4 > b.size) return@repeat
            val len = le32(b, p)
            p += 4
            if (len < 0 || p + len > b.size) return@repeat
            val kv = String(b, p, len, Charsets.UTF_8)
            p += len
            val eq = kv.indexOf('=')
            if (eq > 0) {
                val k = kv.substring(0, eq).uppercase()
                if (k in LYRIC_KEYS && k !in found) found[k] = kv.substring(eq + 1)
            }
        }
        val all = LYRIC_KEYS.mapNotNull { found[it] }.mapNotNull { Lrc.parse(it) }
        return all.firstOrNull { it.synced } ?: all.firstOrNull()
    }

    private fun flac(src: ByteSource, start: Long): Lyrics? {
        var p = start + 4
        repeat(128) {
            val h = src.read(p, 4)
            if (h.size < 4) return null
            val last = u8(h, 0) and 0x80 != 0
            val type = u8(h, 0) and 0x7F
            val len = (u8(h, 1) shl 16) or (u8(h, 2) shl 8) or u8(h, 3)
            if (type == 4) return vorbisLyrics(src.read(p + 4, len), 0)
            if (last) return null
            p += 4 + len
        }
        return null
    }

    private fun ogg(src: ByteSource): Lyrics? {
        var p = 0L
        var serial = -1
        val packet = java.io.ByteArrayOutputStream()
        var packets = 0
        while (p < src.size && p < MAX_TAG) {
            val h = src.read(p, 27)
            if (h.size < 27 || !h.startsWith("OggS")) return null
            val nseg = u8(h, 26)
            val segs = src.read(p + 27, nseg)
            if (segs.size < nseg) return null
            val s = le32(h, 14)
            var body = p + 27 + nseg
            if (serial == -1) serial = s
            if (s != serial) {
                p = body + segs.sumOf { it.toInt() and 0xFF }
                continue
            }
            for (i in 0 until nseg) {
                val l = u8(segs, i)
                if (packets == 1) packet.write(src.read(body, l))
                body += l
                if (l < 255) {
                    packets++
                    if (packets == 2) {
                        val b = packet.toByteArray()
                        return when {
                            b.startsWith("\u0003vorbis") -> vorbisLyrics(b, 7)
                            b.startsWith("OpusTags") -> vorbisLyrics(b, 8)
                            else -> null
                        }
                    }
                }
            }
            p = body
        }
        return null
    }

    // ---------- MP4 / M4A ----------

    private class Atom(val type: String, val body: Long, val end: Long)

    private fun atoms(src: ByteSource, from: Long, to: Long): List<Atom> {
        val list = ArrayList<Atom>()
        var p = from
        while (p + 8 <= to && list.size < 512) {
            val h = src.read(p, 16)
            if (h.size < 8) break
            var size = be32(h, 0).toLong() and 0xFFFFFFFFL
            val type = String(h, 4, 4, Charsets.ISO_8859_1)
            var hdr = 8
            if (size == 1L && h.size >= 16) {
                size = ((be32(h, 8).toLong() and 0xFFFFFFFFL) shl 32) or (be32(h, 12).toLong() and 0xFFFFFFFFL)
                hdr = 16
            } else if (size == 0L) size = to - p
            if (size < hdr) break
            list += Atom(type, p + hdr, minOf(to, p + size))
            p += size
        }
        return list
    }

    private fun mp4(src: ByteSource): Lyrics? {
        val moov = atoms(src, 0, src.size).firstOrNull { it.type == "moov" } ?: return null
        val udta = atoms(src, moov.body, moov.end).firstOrNull { it.type == "udta" } ?: return null
        val meta = atoms(src, udta.body, udta.end).firstOrNull { it.type == "meta" } ?: return null
        // meta — «полный» атом (4 байта версии), но у части программ без них.
        val probe = src.read(meta.body + 4, 4)
        val metaBody = if (probe.startsWith("hdlr") || probe.startsWith("ilst")) meta.body else meta.body + 4
        val ilst = atoms(src, metaBody, meta.end).firstOrNull { it.type == "ilst" } ?: return null
        val lyr = atoms(src, ilst.body, ilst.end).firstOrNull { it.type == "©lyr" } ?: return null
        val data = atoms(src, lyr.body, lyr.end).firstOrNull { it.type == "data" } ?: return null
        val len = (data.end - data.body - 8).toInt()
        if (len <= 0 || len > MAX_TAG) return null
        return Lrc.parse(String(src.read(data.body + 8, len), Charsets.UTF_8))
    }
}
