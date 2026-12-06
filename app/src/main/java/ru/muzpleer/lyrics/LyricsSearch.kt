package ru.muzpleer.lyrics

import java.io.IOException

/**
 * Поиск слов в интернете, настойчиво: lrclib.net (точно → без альбома → поиск → варианты запроса →
 * свободный текст) → NetEase (тайминг, много русских песен) → Genius (только текст).
 * Слова с таймингом — сразу итог; обычный текст запоминается, а поиск тайминга продолжается.
 */
object LyricsSearch {
    /** [hit] — лучшее найденное; [offline] — ни один сайт не ответил. */
    data class Result(val hit: Hit?, val source: LyricsSource?, val offline: Boolean)

    private class Done : RuntimeException()

    /** [needSynced] — обычный текст уже есть, нужен только тайминг (Genius не спрашиваем). */
    fun run(artist: String?, title: String, album: String?, durationMs: Long, needSynced: Boolean): Result {
        val sec = (durationMs / 1000).toInt()
        val vars = LyricsQuery.variants(artist, title)
        val down = HashSet<LyricsSource>()
        var answered = false
        var plain: Pair<Hit, LyricsSource>? = null
        var synced: Pair<Hit, LyricsSource>? = null
        val asked = HashSet<String>()

        fun ask(src: LyricsSource, key: String, block: () -> Hit?) {
            if (src in down || !asked.add("$src|$key")) return
            val hit = try {
                block().also { answered = true }
            } catch (e: IOException) {
                down += src // сайт недоступен — в этот раз больше не спрашиваем
                null
            } catch (e: Exception) {
                answered = true
                null
            } ?: return
            if (hit.synced) { synced = hit to src; throw Done() }
            if (plain == null && !needSynced) plain = hit to src
        }

        fun lrclibGet(q: Query, alb: String?) = ask(LyricsSource.LrcLib, "get|$q|$alb") {
            LrcLib.get(q, alb, sec)?.let { LyricsQuery.pick(q, sec, listOf(it)) }
        }
        fun lrclibSearch(q: Query) = ask(LyricsSource.LrcLib, "s|$q") { LyricsQuery.pick(q, sec, LrcLib.search(q)) }
        fun lrclibText(q: Query) = ask(LyricsSource.LrcLib, "q|${q.artist} ${q.title}") {
            LyricsQuery.pick(q, sec, LrcLib.searchText(listOfNotNull(q.artist, q.title).joinToString(" ")))
        }
        fun netease(q: Query) = ask(LyricsSource.NetEase, "${q.artist} ${q.title}") { NetEase.find(q, sec) }

        try {
            val q0 = vars.first()
            val q1 = vars.getOrElse(1) { q0 }
            if (q0.artist != null) {
                if (!album.isNullOrBlank()) lrclibGet(q0, album)
                lrclibGet(q0, null)
            }
            lrclibSearch(q0)
            netease(q0)
            if (q1.artist != null) lrclibGet(q1, null)
            for (q in vars.drop(1)) {
                lrclibSearch(q)
                if (q.artist != null) netease(q)
            }
            vars.filter { it.artist != null }.take(3).forEach { lrclibText(it) }
            if (plain == null && !needSynced) {
                vars.filter { it.artist != null }.take(3).forEach { q ->
                    ask(LyricsSource.Genius, "$q") { Genius.find(q) }
                }
            }
        } catch (e: Done) {
            // нашлись слова с таймингом
        }
        val best = synced ?: plain
        return Result(best?.first, best?.second, offline = !answered)
    }
}
