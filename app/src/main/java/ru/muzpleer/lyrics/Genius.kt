package ru.muzpleer.lyrics

import org.json.JSONObject
import ru.muzpleer.lyrics.Http.enc

/** Genius (genius.com): обычный текст без тайминга, много русских песен. Запасной источник. */
object Genius {
    fun find(q: Query): Hit? {
        val artist = q.artist ?: return null
        val body = Http.get("https://genius.com/api/search/song?q=${enc("$artist ${q.title}")}&per_page=10") ?: return null
        val sections = JSONObject(body).optJSONObject("response")?.optJSONArray("sections") ?: return null
        for (i in 0 until sections.length()) {
            val hits = sections.optJSONObject(i)?.optJSONArray("hits") ?: continue
            for (j in 0 until hits.length()) {
                val r = hits.optJSONObject(j)?.optJSONObject("result") ?: continue
                val name = r.optJSONObject("primary_artist")?.optString("name").orEmpty()
                // «Genius Romanizations», «Genius Russian Translations» — не сами слова.
                if (name.startsWith("Genius", ignoreCase = true)) continue
                if (!LyricsQuery.titleMatches(q.title, r.optString("title"))) continue
                if (!LyricsQuery.artistMatches(artist, r.optString("artist_names").ifEmpty { name })) continue
                val url = r.optString("url").takeIf { it.startsWith("https://genius.com/") } ?: continue
                val html = Http.get(url, accept = "text/html") ?: continue
                val text = parse(html) ?: continue
                if (LyricsQuery.hasCyrillic(q.title) && !LyricsQuery.hasCyrillic(text)) continue
                return Hit(text, synced = false)
            }
        }
        return null
    }

    private val TAG = Regex("""<(/?)(\w+)\b[^>]*?(/?)>""")
    private val SECTION = Regex("""^\s*\[[^\]]*]\s*$""")

    /** Слова со страницы песни: блоки data-lyrics-container без шапки (data-exclude-from-selection). */
    fun parse(html: String): String? {
        val sb = StringBuilder()
        var from = 0
        while (true) {
            val start = html.indexOf("data-lyrics-container=\"true\"", from)
            if (start < 0) break
            val open = html.lastIndexOf("<div", start)
            val tagEnd = html.indexOf('>', start)
            if (open < 0 || tagEnd < 0) break
            val end = matchingClose(html, open) ?: break
            if (sb.isNotEmpty()) sb.append('\n')
            sb.append(text(html.substring(tagEnd + 1, end)))
            from = end
        }
        val lines = sb.toString().split('\n').map { it.trim() }.filterNot { SECTION.matches(it) }
        val out = ArrayList<String>()
        for (l in lines) {
            if (l.isEmpty() && (out.isEmpty() || out.last().isEmpty())) continue
            out += l
        }
        while (out.isNotEmpty() && out.last().isEmpty()) out.removeAt(out.lastIndex)
        return out.joinToString("\n").takeIf { it.isNotBlank() }
    }

    /** Позиция «</div>», закрывающего div, открытый в [open]. */
    private fun matchingClose(html: String, open: Int): Int? {
        var depth = 0
        var m = TAG.find(html, open)
        while (m != null) {
            if (m.groupValues[2].equals("div", true) && m.groupValues[3].isEmpty()) {
                if (m.groupValues[1].isEmpty()) depth++ else if (--depth == 0) return m.range.first
            }
            m = m.next()
        }
        return null
    }

    /** HTML блока → текст: <br> — перевод строки, шапки (exclude-from-selection) выкинуть. */
    private fun text(part: String): String {
        val sb = StringBuilder()
        var i = 0
        var skipDepth = 0
        var m = TAG.find(part)
        while (m != null) {
            if (skipDepth == 0) sb.append(part.substring(i, m.range.first).replace('\n', ' '))
            val tag = m.value
            val name = m.groupValues[2].lowercase()
            val closing = m.groupValues[1].isNotEmpty()
            val selfClosing = m.groupValues[3].isNotEmpty()
            when {
                name == "div" && !closing && !selfClosing && (skipDepth > 0 || tag.contains("data-exclude-from-selection=\"true\"")) -> skipDepth++
                name == "div" && closing && skipDepth > 0 -> skipDepth--
                name == "br" && skipDepth == 0 -> sb.append('\n')
            }
            i = m.range.last + 1
            m = m.next()
        }
        if (skipDepth == 0) sb.append(part.substring(i).replace('\n', ' '))
        return unescape(sb.toString())
    }

    private val ENTITY = Regex("""&(#x[0-9a-fA-F]+|#\d+|amp|lt|gt|quot|apos|nbsp|mdash|ndash|hellip|laquo|raquo);""")

    private fun unescape(s: String): String = ENTITY.replace(s) {
        when (val e = it.groupValues[1]) {
            "amp" -> "&"; "lt" -> "<"; "gt" -> ">"; "quot" -> "\""; "apos" -> "'"; "nbsp" -> " "; "mdash" -> "—"; "ndash" -> "–"; "hellip" -> "…"; "laquo" -> "«"; "raquo" -> "»"
            else -> {
                val cp = if (e.startsWith("#x")) e.substring(2).toInt(16) else e.substring(1).toInt()
                String(Character.toChars(cp))
            }
        }
    }
}
