package ru.muzpleer.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset

class LrcTest {
    @Test fun syncedBasic() {
        val l = Lrc.parse(
            """
            [ar:Кино]
            [ti:Группа крови]
            [00:12.50]Тёплое место, но улицы ждут
            [00:17.3]Отпечатков наших ног
            [01:02.075]Звёздная пыль
            """.trimIndent(),
        )!!
        assertTrue(l.synced)
        assertEquals(listOf(12500L, 17300L, 62075L), l.lines.map { it.timeMs })
        assertEquals("Тёплое место, но улицы ждут", l.lines[0].text)
    }

    @Test fun severalTimesOnOneLineAreSorted() {
        val l = Lrc.parse("[00:30.00][00:10.00]Припев\n[00:20.00]Куплет")!!
        assertEquals(listOf(10000L to "Припев", 20000L to "Куплет", 30000L to "Припев"), l.lines.map { it.timeMs to it.text })
    }

    @Test fun offsetAndNoFraction() {
        val l = Lrc.parse("[offset:+500]\n[00:10]Раз\n[00:00.20]Два")!!
        assertEquals(listOf(0L, 9500L), l.lines.map { it.timeMs })
    }

    @Test fun wordTimesStripped() {
        val l = Lrc.parse("[00:01.00]<00:01.00>Я <00:01.50>хочу <00:02.00>перемен")!!
        assertEquals("Я хочу перемен", l.lines.single().text)
    }

    @Test fun emptyLinesKeptAsPausesButTrimmedAtEnds() {
        val l = Lrc.parse("[00:00.00]\n[00:05.00]Слово\n[00:09.00]\n[00:12.00]Ещё\n[00:20.00]\n")!!
        assertEquals(listOf("Слово", "", "Ещё"), l.lines.map { it.text })
    }

    @Test fun windowsLineEndsAndBom() {
        val l = Lrc.parse("﻿[00:01.00]А\r\n[00:02.00]Б\r\n")!!
        assertEquals(listOf("А", "Б"), l.lines.map { it.text })
    }

    @Test fun plainText() {
        val l = Lrc.parse("\n\nПервая строка\n\n\n\nВторая\nТретья\n\n")!!
        assertFalse(l.synced)
        assertEquals(listOf("Первая строка", "", "Вторая", "Третья"), l.lines.map { it.text })
        assertTrue(l.lines.all { it.timeMs == -1L })
    }

    @Test fun nothing() {
        assertNull(Lrc.parse(""))
        assertNull(Lrc.parse("   \n  "))
        assertNull(Lrc.parse("[ar:Кто-то]\n[ti:Что-то]"))
        assertNull(Lrc.parse("[00:01.00]\n[00:02.00]"))
    }

    @Test fun currentIndex() {
        val l = Lrc.parse("[00:05.00]А\n[00:10.00]Б\n[00:15.00]В")!!.lines
        assertEquals(-1, Lrc.currentIndex(l, 0))
        assertEquals(0, Lrc.currentIndex(l, 5000))
        assertEquals(0, Lrc.currentIndex(l, 9999))
        assertEquals(1, Lrc.currentIndex(l, 10000))
        assertEquals(2, Lrc.currentIndex(l, 600000))
    }

    @Test fun formatRoundTrip() {
        val l = Lrc.parse("[00:30.00][00:10.00]Припев\n[01:20.45]Куплет")!!
        assertEquals(l, Lrc.parse(Lrc.format(l)))
        val p = Lrc.parse("Раз\n\nДва")!!
        assertEquals(p, Lrc.parse(Lrc.format(p)))
    }

    @Test fun decodeEncodings() {
        val s = "[00:01.00]Привет"
        assertEquals(s, Lrc.decode(s.toByteArray(Charsets.UTF_8)))
        assertEquals(s, Lrc.decode(s.toByteArray(Charset.forName("windows-1251"))))
        assertEquals(s, Lrc.decode(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + s.toByteArray()))
        assertEquals(s, Lrc.decode(byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + s.toByteArray(Charsets.UTF_16LE)))
    }

    // ---------- слова в тегах ----------

    private fun syncsafe(n: Int) = byteArrayOf((n shr 21 and 0x7F).toByte(), (n shr 14 and 0x7F).toByte(), (n shr 7 and 0x7F).toByte(), (n and 0x7F).toByte())
    private fun be(n: Int) = ByteBuffer.allocate(4).putInt(n).array()
    private fun le(n: Int) = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(n).array()
    private fun bytes(vararg parts: Any): ByteArray {
        val o = ByteArrayOutputStream()
        for (p in parts) when (p) {
            is ByteArray -> o.write(p)
            is String -> o.write(p.toByteArray(Charsets.ISO_8859_1))
            is Int -> o.write(p)
        }
        return o.toByteArray()
    }

    private fun id3v24(vararg frames: ByteArray): ByteArray {
        val body = bytes(*frames, ByteArray(64)) // и пустое место в конце
        return bytes("ID3", 4, 0, 0, syncsafe(body.size), body, ByteArray(100) { 0x55 })
    }

    private fun frame24(id: String, data: ByteArray) = bytes(id, syncsafe(data.size), 0, 0, data)

    @Test fun id3Uslt() {
        val text = "[00:01.00]Группа крови\n[00:04.00]На рукаве"
        val uslt = bytes(3, "rus", 0, text.toByteArray(Charsets.UTF_8))
        val apic = bytes("APIC", syncsafe(5000), 0, 0, ByteArray(5000))
        val l = TagLyrics.read(ArraySource(id3v24(apic, frame24("USLT", uslt))))!!
        assertTrue(l.synced)
        assertEquals(listOf("Группа крови", "На рукаве"), l.lines.map { it.text })
    }

    @Test fun id3UsltUtf16WithDescription() {
        val desc = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "d".toByteArray(Charsets.UTF_16LE) + byteArrayOf(0, 0)
        val txt = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "Раз\nДва".toByteArray(Charsets.UTF_16LE)
        val l = TagLyrics.read(ArraySource(id3v24(frame24("USLT", bytes(1, "rus", desc, txt)))))!!
        assertFalse(l.synced)
        assertEquals(listOf("Раз", "Два"), l.lines.map { it.text })
    }

    @Test fun id3Latin1InCp1251() {
        val txt = "Звезда по имени Солнце".toByteArray(Charset.forName("windows-1251"))
        val l = TagLyrics.read(ArraySource(id3v24(frame24("USLT", bytes(0, "rus", 0, txt)))))!!
        assertEquals("Звезда по имени Солнце", l.lines.single().text)
    }

    @Test fun id3SyltMilliseconds() {
        val sylt = bytes(3, "rus", 2, 1, 0, "Раз".toByteArray(), 0, be(1500), "Два".toByteArray(), 0, be(3000))
        val l = TagLyrics.read(ArraySource(id3v24(frame24("SYLT", sylt))))!!
        assertTrue(l.synced)
        assertEquals(listOf(1500L to "Раз", 3000L to "Два"), l.lines.map { it.timeMs to it.text })
    }

    @Test fun id3TxxxLyrics() {
        val txxx = bytes(3, "LYRICS", 0, "Слова".toByteArray())
        val l = TagLyrics.read(ArraySource(id3v24(frame24("TXXX", bytes(3, "OTHER", 0, "x")), frame24("TXXX", txxx))))!!
        assertEquals("Слова", l.lines.single().text)
    }

    @Test fun id3WithoutLyrics() {
        assertNull(TagLyrics.read(ArraySource(id3v24(frame24("TIT2", bytes(3, "Песня".toByteArray()))))))
    }

    private fun vorbisComment(vararg kv: String): ByteArray {
        val vendor = "test".toByteArray()
        val o = ByteArrayOutputStream()
        o.write(le(vendor.size)); o.write(vendor); o.write(le(kv.size))
        for (s in kv) { val b = s.toByteArray(); o.write(le(b.size)); o.write(b) }
        return o.toByteArray()
    }

    @Test fun flacVorbisComment() {
        val streamInfo = ByteArray(34)
        val vc = vorbisComment("TITLE=Песня", "lyrics=[00:02.00]Строка")
        val f = bytes(
            "fLaC", 0x00, 0, 0, 34, streamInfo,
            0x84, vc.size shr 16 and 0xFF, vc.size shr 8 and 0xFF, vc.size and 0xFF, vc, ByteArray(50),
        )
        val l = TagLyrics.read(ArraySource(f))!!
        assertEquals(listOf(2000L to "Строка"), l.lines.map { it.timeMs to it.text })
    }

    private fun oggPage(serial: Int, seq: Int, packet: ByteArray): ByteArray {
        val segs = ArrayList<Int>()
        var left = packet.size
        while (left >= 255) { segs += 255; left -= 255 }
        segs += left
        return bytes("OggS", 0, 0, ByteArray(8), le(serial), le(seq), ByteArray(4), segs.size, segs.map { it.toByte() }.toByteArray(), packet)
    }

    @Test fun oggOpusTags() {
        val head = bytes("OpusHead", ByteArray(11))
        val tags = bytes("OpusTags", vorbisComment("ARTIST=Кто-то", "UNSYNCEDLYRICS=" + "Длинная строка ".repeat(40)))
        val f = bytes(oggPage(7, 0, head), oggPage(9, 0, bytes("other")), oggPage(7, 1, tags))
        val l = TagLyrics.read(ArraySource(f))!!
        assertFalse(l.synced)
        assertTrue(l.lines.single().text.startsWith("Длинная строка"))
    }

    private fun atom(type: String, vararg body: ByteArray): ByteArray {
        val b = bytes(*body)
        return bytes(be(b.size + 8), type, b)
    }

    @Test fun mp4Lyr() {
        val data = atom("data", be(1), be(0), "[00:03.00]Ла-ла".toByteArray())
        val lyr = bytes(be(data.size + 8), byteArrayOf(0xA9.toByte()), "lyr", data)
        val meta = atom("meta", be(0), atom("hdlr", ByteArray(25)), atom("ilst", lyr))
        val f = bytes(atom("ftyp", "M4A ".toByteArray()), atom("mdat", ByteArray(300)), atom("moov", atom("mvhd", ByteArray(20)), atom("udta", meta)))
        val l = TagLyrics.read(ArraySource(f))!!
        assertEquals(listOf(3000L to "Ла-ла"), l.lines.map { it.timeMs to it.text })
    }

    @Test fun unknownFormat() {
        assertNull(TagLyrics.read(ArraySource(ByteArray(100) { 0x11 })))
        assertNull(TagLyrics.read(ArraySource(ByteArray(0))))
    }
}
