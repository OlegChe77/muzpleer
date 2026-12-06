package ru.muzpleer.lyrics

import org.json.JSONObject
import ru.muzpleer.lyrics.Http.enc

/**
 * NetEase Cloud Music (music.163.com): открытый поиск и слова .lrc без ключа.
 * Много русских песен со словами с таймингом.
 */
object NetEase {
    private const val BASE = "https://music.163.com/api"
    private const val REF = "https://music.163.com/"

    /** Найти песню и взять слова. */
    fun find(q: Query, durationSec: Int): Hit? {
        val text = listOfNotNull(q.artist, q.title).joinToString(" ")
        val body = Http.get("$BASE/search/get?s=${enc(text)}&type=1&limit=15", referer = REF) ?: return null
        val songs = JSONObject(body).optJSONObject("result")?.optJSONArray("songs") ?: return null
        val found = ArrayList<Pair<Long, Candidate>>()
        for (i in 0 until songs.length()) {
            val s = songs.optJSONObject(i) ?: continue
            val arts = s.optJSONArray("artists")
            val artist = (0 until (arts?.length() ?: 0)).joinToString(", ") { arts!!.optJSONObject(it)?.optString("name").orEmpty() }
            val c = Candidate(artist, s.optString("name"), (s.optLong("duration") / 1000).toInt(), synced = "x", plain = null)
            if (LyricsQuery.titleMatches(q.title, c.title) && (q.artist == null || LyricsQuery.artistMatches(q.artist, c.artist))) {
                found += s.optLong("id") to c
            }
        }
        // Ближайшие по длительности — первыми; слова берём у первых трёх.
        val order = found.sortedBy { (_, c) -> if (durationSec > 0 && c.durationSec > 0) kotlin.math.abs(c.durationSec - durationSec) else 0 }
        val cands = ArrayList<Candidate>()
        for ((id, c) in order.take(3)) {
            val lrc = lyric(id) ?: continue
            val parsed = Lrc.parse(lrc) ?: continue
            cands += if (parsed.synced) c.copy(synced = lrc) else c.copy(synced = null, plain = lrc)
            if (parsed.synced && (durationSec <= 0 || kotlin.math.abs(c.durationSec - durationSec) <= 3)) break
        }
        return LyricsQuery.pick(q, durationSec, cands)
    }

    private fun lyric(id: Long): String? {
        val body = Http.get("$BASE/song/lyric?id=$id&lv=1&kv=1&tv=-1", referer = REF) ?: return null
        val o = JSONObject(body)
        if (o.optBoolean("nolyric") || o.optBoolean("uncollected")) return null
        val raw = o.optJSONObject("lrc")?.optString("lyric")
        return clean(raw)
    }

    private val CREDIT = Regex("""^\s*(?:\[[\d:.]+])*\s*[\p{IsHan}\s]{1,8}\s*[:：].*$""")
    private val HAN = Regex("""\p{IsHan}""")

    /** Убрать строки с авторами («作词 : Кино»). null — слов нет («纯音乐，请欣赏» — без слов). */
    fun clean(lrc: String?): String? {
        if (lrc.isNullOrBlank()) return null
        val lines = lrc.split("\r\n", "\n", "\r").filterNot { CREDIT.matches(it) }
        val text = lines.joinToString("\n")
        val parsed = Lrc.parse(text) ?: return null
        // Остались одни китайские пометки — слов нет.
        if (parsed.lines.all { it.text.isEmpty() || HAN.containsMatchIn(it.text) }) return null
        return text
    }
}
