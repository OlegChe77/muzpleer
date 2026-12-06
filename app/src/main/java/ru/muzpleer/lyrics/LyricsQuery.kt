package ru.muzpleer.lyrics

import kotlin.math.abs

/** Что ищем: исполнитель (может не быть) и название. */
data class Query(val artist: String?, val title: String)

/** Песня из ответа сайта. [durationSec] = 0 — неизвестно. */
data class Candidate(
    val artist: String,
    val title: String,
    val durationSec: Int,
    val synced: String?,
    val plain: String?,
    val instrumental: Boolean = false,
)

/** Найденные слова: текст .lrc или обычный, [synced] — с таймингом. */
data class Hit(val text: String, val synced: Boolean)

/** Варианты запроса, сравнение названий, транслит. Без Android — проверяется тестами. */
object LyricsQuery {
    private val BRACKETS = Regex("""\s*[(\[{【][^)\]}】]*[)\]}】]""")
    private val FEAT = Regex("""\s*\b(?:feat\.?|ft\.?|featuring|при\s+уч\.?|при\s+участии)\s.*$""", RegexOption.IGNORE_CASE)
    private val TAIL = Regex(
        """\s*[-–—/]\s*(?:\S+\s+){0,3}(?:remix|rmx|mix|live|edit|version|remaster(?:ed)?(?:\s*\d{4})?|radio\s*edit|acoustic|ремикс|лайв|концерт|акустика)\b.*$""",
        RegexOption.IGNORE_CASE,
    )
    private val WORDS = Regex(
        """\s+\b(?:remix|rmx|live|remastered|remaster|radio\s+edit|ремикс|лайв)\b.*$""",
        RegexOption.IGNORE_CASE,
    )
    private val TRACK = Regex("""^\s*\d{1,3}\s*(?:[.)\]]|[-–—]\s)\s*(?=\D)""")
    private val ARTIST_SPLIT = Regex("""\s*(?:,|&|\+|/|;|\s+x\s+|\s+и\s+|\s+and\s+|\s+vs\.?\s+)\s*""", RegexOption.IGNORE_CASE)
    private val SPACES = Regex("""\s{2,}""")
    private val CYR = Regex("""[а-яё]""", RegexOption.IGNORE_CASE)
    private val LAT = Regex("""[a-z]""", RegexOption.IGNORE_CASE)

    /** Название без скобок, «feat.», «remix», «live» и номера трека. */
    fun cleanTitle(s: String): String {
        var t = TRACK.replace(s, "")
        t = BRACKETS.replace(t, " ")
        t = FEAT.replace(t, "")
        t = TAIL.replace(t, "")
        t = WORDS.replace(t, "")
        return t.replace(SPACES, " ").trim().trim('-', '–', '—', ' ', '.', ',')
            .ifEmpty { s.trim() }
    }

    /** Исполнитель без скобок и «feat.». */
    fun cleanArtist(s: String): String =
        FEAT.replace(BRACKETS.replace(s, " "), "").replace(SPACES, " ").trim().trim(',', '&', ' ')
            .ifEmpty { s.trim() }

    /** Первый из нескольких исполнителей («Кино, Агата Кристи» → «Кино»). */
    fun firstArtist(s: String): String = ARTIST_SPLIT.split(cleanArtist(s)).first { it.isNotBlank() }.trim()

    fun hasCyrillic(s: String) = CYR.containsMatchIn(s)

    /**
     * Запросы от точного к вольному: как есть → без мусора → первый исполнитель →
     * транслит → исполнитель и название наоборот → только название.
     */
    fun variants(artist: String?, title: String): List<Query> {
        val out = LinkedHashMap<String, Query>()
        fun add(a: String?, t: String) {
            val tt = t.trim()
            val aa = a?.trim()?.takeIf { it.isNotEmpty() }
            if (tt.isEmpty()) return
            out.putIfAbsent("${aa?.lowercase()}|${tt.lowercase()}", Query(aa, tt))
        }
        val ct = cleanTitle(title)
        add(artist, title)
        if (artist == null) {
            add(null, ct)
            translit(ct)?.let { add(null, it) }
            return out.values.toList()
        }
        val ca = cleanArtist(artist)
        val fa = firstArtist(artist)
        add(ca, ct)
        add(fa, ct)
        val ta = translit(fa)
        val tt = translit(ct)
        if (ta != null || tt != null) add(ta ?: fa, tt ?: ct)
        val translitSwap = if (ta != null || tt != null) Query(tt ?: ct, ta ?: fa) else null
        if (ta != null) add(ta, ct)
        if (tt != null) add(fa, tt)
        add(ct, fa) // исполнитель и название перепутаны
        translitSwap?.let { add(it.artist, it.title) }
        add(null, ct)
        return out.values.toList()
    }

    // ---- сравнение ----

    /** Ключ для сравнения: строчные латинские буквы и цифры (кириллица — транслитом). */
    fun key(s: String): String {
        val sb = StringBuilder()
        for (ch in s.lowercase()) {
            val c = if (ch == 'ё') 'е' else ch
            val l = CYR2LAT[c]
            when {
                l != null -> sb.append(l)
                c in 'a'..'z' || c in '0'..'9' -> sb.append(c)
                c.isLetterOrDigit() -> sb.append(c)
            }
        }
        return sb.toString()
            .replace("kh", "h").replace("shch", "sch").replace("ks", "x")
            .replace("iy", "y").replace("yy", "y").replace("ij", "y").replace("j", "y")
    }

    /** Равны или одно входит в другое и занимает не меньше 60 % («Kino» ≠ «Glaubst du noch ans Kino»). */
    private fun same(a: String, b: String): Boolean {
        if (a.isEmpty() || b.isEmpty()) return false
        if (a == b) return true
        val (s, l) = if (a.length <= b.length) a to b else b to a
        return s.length >= 4 && s.length * 10 >= l.length * 6 && l.contains(s)
    }

    fun titleMatches(want: String, got: String): Boolean =
        same(key(cleanTitle(want)), key(cleanTitle(got))) || same(key(want), key(got))

    fun artistMatches(want: String, got: String): Boolean {
        val w = key(cleanArtist(want))
        val g = key(cleanArtist(got))
        if (same(w, g) || (w.length >= 3 && g.contains(w)) || (g.length >= 3 && w.contains(g))) return true
        val ws = ARTIST_SPLIT.split(cleanArtist(want)).map { key(it) }.filter { it.length >= 3 }
        val gs = ARTIST_SPLIT.split(cleanArtist(got)).map { key(it) }.filter { it.length >= 3 }
        return ws.any { a -> gs.any { b -> same(a, b) || b.contains(a) || a.contains(b) } }
    }

    /**
     * Лучшее из ответа: название и исполнитель совпадают, слова с таймингом — только если длительность
     * отличается не больше чем на 3 с; без исполнителя — только при известной длительности.
     * Слова на латинице к русскому названию (перевод) отбрасываются.
     */
    fun pick(q: Query, durationSec: Int, list: List<Candidate>): Hit? {
        var best: Pair<Int, Hit>? = null
        val cyr = hasCyrillic(q.title)
        for (c in list) {
            if (!titleMatches(q.title, c.title)) continue
            if (q.artist != null && !artistMatches(q.artist, c.artist)) continue
            val known = durationSec > 0 && c.durationSec > 0
            val diff = if (known) abs(c.durationSec - durationSec) else 0
            if (q.artist == null && (!known || diff > 3)) continue
            fun ok(t: String?) = t != null && t.isNotBlank() && (!cyr || hasCyrillic(t))
            val hit = when {
                ok(c.synced) && (!known || diff <= 3) -> Hit(c.synced!!, true)
                ok(c.plain) && diff <= 30 -> Hit(c.plain!!, false)
                ok(c.synced) && diff <= 30 -> Hit(Lrc.parse(c.synced)?.let { l -> l.lines.joinToString("\n") { it.text } } ?: continue, false)
                c.instrumental && diff <= 3 -> Hit("♪ Песня без слов ♪", false)
                else -> continue
            }
            val score = diff * 10 + if (hit.synced) 0 else 1000
            if (best == null || score < best.first) best = score to hit
        }
        return best?.second
    }

    // ---- транслит ----

    private val CYR2LAT = mapOf(
        'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d", 'е' to "e", 'ж' to "zh", 'з' to "z",
        'и' to "i", 'й' to "y", 'к' to "k", 'л' to "l", 'м' to "m", 'н' to "n", 'о' to "o", 'п' to "p",
        'р' to "r", 'с' to "s", 'т' to "t", 'у' to "u", 'ф' to "f", 'х' to "kh", 'ц' to "ts", 'ч' to "ch",
        'ш' to "sh", 'щ' to "shch", 'ъ' to "", 'ы' to "y", 'ь' to "", 'э' to "e", 'ю' to "yu", 'я' to "ya",
        'і' to "i", 'ї' to "yi", 'є' to "ye", 'ґ' to "g",
    )

    private val LAT2CYR = listOf(
        "shch" to "щ", "sch" to "щ", "yo" to "ё", "zh" to "ж", "kh" to "х", "ts" to "ц", "ch" to "ч",
        "sh" to "ш", "yu" to "ю", "ya" to "я", "ye" to "е", "iy" to "ий", "yy" to "ый",
        "a" to "а", "b" to "б", "v" to "в", "w" to "в", "g" to "г", "d" to "д", "e" to "е", "z" to "з",
        "i" to "и", "y" to "й", "k" to "к", "c" to "к", "q" to "к", "l" to "л", "m" to "м", "n" to "н",
        "o" to "о", "p" to "п", "r" to "р", "s" to "с", "t" to "т", "u" to "у", "f" to "ф", "h" to "х",
        "x" to "кс", "j" to "дж",
    )

    /** Кириллица → латиница, латиница → кириллица; null — переводить нечего или смешанный текст. */
    fun translit(s: String): String? {
        val cyr = hasCyrillic(s)
        val lat = LAT.containsMatchIn(s)
        return when {
            cyr && !lat -> toLatin(s)
            lat && !cyr -> toCyrillic(s)
            else -> null
        }?.takeIf { it != s }
    }

    fun toLatin(s: String): String {
        val sb = StringBuilder()
        for (ch in s) {
            val low = ch.lowercaseChar()
            val l = CYR2LAT[low]
            if (l == null) { sb.append(ch); continue }
            sb.append(if (ch.isUpperCase() && l.isNotEmpty()) l.replaceFirstChar { it.uppercaseChar() } else l)
        }
        return sb.toString()
    }

    fun toCyrillic(s: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (!ch.isLetter() || ch.lowercaseChar() !in 'a'..'z') { sb.append(ch); i++; continue }
            val atWordStart = i == 0 || !s[i - 1].isLetter()
            var done = false
            for ((lat, cyr) in LAT2CYR) {
                if (!s.regionMatches(i, lat, 0, lat.length, ignoreCase = true)) continue
                // «e» в начале слова — «э» (Eto → Это), «ye» там же — «е».
                val c = if (lat == "e" && atWordStart) "э" else cyr
                sb.append(if (ch.isUpperCase()) c.replaceFirstChar { it.uppercaseChar() } else c)
                i += lat.length
                done = true
                break
            }
            if (!done) { sb.append(ch); i++ }
        }
        return sb.toString()
    }
}
