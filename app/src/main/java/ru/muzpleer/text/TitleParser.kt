package ru.muzpleer.text

/** Разбор строки вида «03. Кино - Группа крови [1988] (Official Video)». */
object TitleParser {
    private val EXT = Regex(
        """\.(mp3|flac|ogg|oga|opus|m4a|aac|wav|wma|ape|aiff?|mka|webm|mp4|amr|3gp)$""",
        RegexOption.IGNORE_CASE,
    )
    private val JUNK = Regex(
        """\s*[(\[](?:official\s*(?:music\s*|lyric\s*)?(?:video|audio|clip)|lyrics?(?:\s*video)?|audio|video|hq|hd|4k|\d{2,3}\s*kbps|mp3|flac|клип|official|премьера(?:\s*клипа|\s*песни)?(?:\s*\d{4})?)[)\]]""",
        RegexOption.IGNORE_CASE,
    )
    private val SITE = Regex(
        """\s*[(\[]?(?:https?://)?(?:www\.)?[\p{L}\d-]+\.(?:ru|com|net|org|su|fm|me|info|biz|cc|to|ua|by|kz)\b[)\]]?""",
        RegexOption.IGNORE_CASE,
    )
    private val YEAR = Regex("""\s*[(\[]((?:19|20)\d{2})[)\]]""")
    private val TRACK = listOf(
        Regex("""^\s*(\d{1,3})\s*[.)\]]\s*(?=\D)"""), // «03. », «3) »
        Regex("""^\s*(\d{1,3})\s*[-–—]\s+"""),        // «03 - »
        Regex("""^\s*(0\d)\s+"""),                     // «03 »
    )
    private val SEP = Regex("""\s+(?:-{1,2}|[–—~|])\s+""")
    private val SEP_LOOSE = Regex("""\s*[–—]\s*|\s+-\s*|\s*-\s+""")
    private val QUOTED = Regex("""^(.+?)\s*[«"„“]([^«»"„“”]+)[»"”“]\s*$""")
    private val NUMBER = Regex("""\d{1,3}""")
    private val SPACES = Regex("""\s{2,}""")
    private val PLACEHOLDER = Regex("""^(?:track|трек|дорожка|аудио|audio)\s*\d*$""", RegexOption.IGNORE_CASE)
    private val UNKNOWN = setOf(
        "<unknown>", "unknown", "unknown artist", "неизвестен", "неизвестный исполнитель",
        "неизвестный", "va", "various", "various artists", "artist", "исполнитель", "title", "название",
    )

    data class Split(val left: String?, val right: String, val track: Int, val year: Int)

    fun baseName(fileName: String) = EXT.replace(fileName.trim(), "")

    /** Убирает мусор: подчёркивания вместо пробелов, «official video», адреса сайтов. */
    fun clean(s: String): String {
        var t = s
        if ('_' in t && t.count { it == ' ' } <= t.count { it == '_' }) t = t.replace('_', ' ')
        t = SITE.replace(t, " ")
        t = JUNK.replace(t, "")
        return t.replace(SPACES, " ").trim().trim('-', '–', '—', ' ')
    }

    /** Пустое, «<unknown>», «Track 01», «????» и т.п. */
    fun isMissing(s: String?): Boolean {
        if (s.isNullOrBlank()) return true
        val t = s.trim()
        if (t.lowercase() in UNKNOWN) return true
        if (PLACEHOLDER.matches(t)) return true
        return t.count { it == '?' } * 2 >= t.length
    }

    fun split(raw: String): Split {
        var t = clean(raw)
        var track = 0
        var year = 0
        YEAR.find(t)?.let {
            year = it.groupValues[1].toInt()
            t = t.removeRange(it.range).replace(SPACES, " ").trim()
        }
        t = stripTrack(t) { track = it }

        var parts = t.split(SEP).map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size < 2) {
            val loose = t.split(SEP_LOOSE).map { it.trim() }.filter { it.isNotEmpty() }
            if (loose.size == 2) parts = loose
        }
        if (parts.size > 2) {
            val idx = parts.indexOfFirst { NUMBER.matches(it) }
            if (idx >= 0) {
                if (track == 0) track = parts[idx].toInt()
                parts = parts.filterIndexed { i, _ -> i != idx }
            }
        }
        if (parts.size >= 2) {
            val right = stripTrack(parts.drop(1).joinToString(" - ")) { if (track == 0) track = it }
            return Split(parts[0], right, track, year)
        }
        QUOTED.matchEntire(t)?.let { m ->
            return Split(m.groupValues[1].trim(), m.groupValues[2].trim(), track, year)
        }
        return Split(null, t, track, year)
    }

    private inline fun stripTrack(s: String, onTrack: (Int) -> Unit): String {
        for (rx in TRACK) {
            val m = rx.find(s) ?: continue
            val rest = s.substring(m.range.last + 1).trim()
            if (rest.isEmpty()) return s
            onTrack(m.groupValues[1].toInt())
            return rest
        }
        return s
    }
}
