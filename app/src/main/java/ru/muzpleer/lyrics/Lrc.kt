package ru.muzpleer.lyrics

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** Строка слов. [timeMs] = -1 — время не указано. */
data class LyricLine(val timeMs: Long, val text: String)

/** Слова песни. [synced] — у строк есть время (как в караоке). */
data class Lyrics(val lines: List<LyricLine>, val synced: Boolean)

/** Разбор .lrc и обычного текста слов. */
object Lrc {
    private val TIME = Regex("""^\s*\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    private val META = Regex("""^\s*\[([A-Za-z#]+):(.*)]\s*$""")
    private val WORD_TIME = Regex("""<\d{1,3}:\d{1,2}(?:[.:]\d{1,3})?>""")

    /**
     * Текст .lrc или просто слова. Если хоть у одной строки есть время — слова синхронизированы,
     * строки без времени отбрасываются. Иначе — обычный текст. null — слов нет.
     */
    fun parse(text: String?): Lyrics? {
        if (text.isNullOrBlank()) return null
        val synced = ArrayList<LyricLine>()
        val plain = ArrayList<String>()
        var offset = 0L
        for (raw in text.removePrefix("﻿").split("\r\n", "\n", "\r")) {
            var rest = raw
            val times = ArrayList<Long>()
            while (true) {
                val m = TIME.find(rest) ?: break
                val min = m.groupValues[1].toLong()
                val sec = m.groupValues[2].toLong()
                val frac = m.groupValues[3].padEnd(3, '0').toLongOrNull() ?: 0
                times += (min * 60 + sec) * 1000 + frac
                rest = rest.substring(m.range.last + 1)
            }
            if (times.isNotEmpty()) {
                val line = rest.replace(WORD_TIME, "").replace(Regex("\\s+"), " ").trim()
                times.forEach { synced += LyricLine(it, line) }
                continue
            }
            val meta = META.matchEntire(raw)
            if (meta != null) {
                if (meta.groupValues[1].equals("offset", true)) {
                    offset = meta.groupValues[2].trim().removePrefix("+").toLongOrNull() ?: 0
                }
                continue
            }
            plain += raw.replace(WORD_TIME, "").trim()
        }

        if (synced.isNotEmpty()) {
            // Положительный offset — слова раньше.
            val lines = synced
                .map { it.copy(timeMs = (it.timeMs - offset).coerceAtLeast(0)) }
                .sortedBy { it.timeMs }
                .dropLastWhile { it.text.isEmpty() }
            if (lines.none { it.text.isNotEmpty() }) return null
            return Lyrics(lines.dropWhile { it.text.isEmpty() }, synced = true)
        }

        val out = ArrayList<LyricLine>()
        for (l in plain) {
            if (l.isEmpty() && (out.isEmpty() || out.last().text.isEmpty())) continue
            out += LyricLine(-1, l)
        }
        while (out.isNotEmpty() && out.last().text.isEmpty()) out.removeAt(out.lastIndex)
        return if (out.isEmpty()) null else Lyrics(out, synced = false)
    }

    /** Номер строки, которая звучит в [posMs]; -1 — ещё до первой. */
    fun currentIndex(lines: List<LyricLine>, posMs: Long): Int {
        var lo = 0
        var hi = lines.size - 1
        var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].timeMs <= posMs) { ans = mid; lo = mid + 1 } else hi = mid - 1
        }
        return ans
    }

    /** Обратно в .lrc — для кэша. */
    fun format(l: Lyrics): String = l.lines.joinToString("\n") {
        if (l.synced) {
            val t = it.timeMs
            "[%02d:%02d.%02d]%s".format(t / 60000, (t / 1000) % 60, (t % 1000) / 10, it.text)
        } else it.text
    }

    /** Байты текстового файла: UTF-8/UTF-16 по метке, иначе UTF-8, если он правильный, иначе cp1251. */
    fun decode(b: ByteArray): String {
        if (b.size >= 3 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte() && b[2] == 0xBF.toByte())
            return String(b, 3, b.size - 3, Charsets.UTF_8)
        if (b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte()) return String(b, 2, b.size - 2, Charsets.UTF_16LE)
        if (b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte()) return String(b, 2, b.size - 2, Charsets.UTF_16BE)
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(b)).toString()
        } catch (e: CharacterCodingException) {
            String(b, Charset.forName("windows-1251"))
        }
    }
}
