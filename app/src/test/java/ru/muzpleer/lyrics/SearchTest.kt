package ru.muzpleer.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchTest {
    // ---- очистка названия ----

    @Test fun cleanTitleDropsJunk() {
        assertEquals("Группа крови", LyricsQuery.cleanTitle("03. Группа крови (Remastered 2019)"))
        assertEquals("Numb", LyricsQuery.cleanTitle("Numb [Live in Texas]"))
        assertEquals("Song", LyricsQuery.cleanTitle("Song feat. Somebody"))
        assertEquals("Song", LyricsQuery.cleanTitle("Song (ft. A & B)"))
        assertEquals("Лето", LyricsQuery.cleanTitle("Лето - DJ Groove Remix"))
        assertEquals("Лето", LyricsQuery.cleanTitle("Лето Remix"))
        assertEquals("Кукушка", LyricsQuery.cleanTitle("12 - Кукушка"))
        assertEquals("Live", LyricsQuery.cleanTitle("Live")) // всё название — «мусор»: оставить как было
    }

    @Test fun artistCleaning() {
        assertEquals("Кино", LyricsQuery.cleanArtist("Кино feat. Цой"))
        assertEquals("Би-2", LyricsQuery.firstArtist("Би-2 & Сплин"))
        assertEquals("Ленинград", LyricsQuery.firstArtist("Ленинград, Глюк'oZa"))
        assertEquals("ДДТ", LyricsQuery.firstArtist("ДДТ и Шевчук"))
    }

    // ---- варианты запроса ----

    @Test fun variantsOrder() {
        val v = LyricsQuery.variants("Кино feat. X", "05. Группа крови (Live)")
        assertEquals(Query("Кино feat. X", "05. Группа крови (Live)"), v[0])
        assertEquals(Query("Кино", "Группа крови"), v[1])
        assertTrue(Query("Kino", "Gruppa krovi") in v)
        assertTrue(Query("Группа крови", "Кино") in v) // наоборот
        assertEquals(Query(null, "Группа крови"), v.last()) // только название
        assertEquals(v.size, v.map { "${it.artist?.lowercase()}|${it.title.lowercase()}" }.toSet().size)
    }

    @Test fun variantsWithoutArtist() {
        val v = LyricsQuery.variants(null, "Kukushka (live)")
        assertEquals(listOf(Query(null, "Kukushka (live)"), Query(null, "Kukushka"), Query(null, "Кукушка")), v)
    }

    // ---- транслит ----

    @Test fun translitBothWays() {
        assertEquals("Gruppa krovi", LyricsQuery.translit("Группа крови"))
        assertEquals("Shchelkunchik", LyricsQuery.translit("Щелкунчик"))
        assertEquals("Группа крови", LyricsQuery.translit("Gruppa krovi"))
        assertEquals("Кино", LyricsQuery.translit("Kino"))
        assertEquals("Жара", LyricsQuery.translit("Zhara"))
        assertEquals("Это", LyricsQuery.translit("Eto"))
        assertNull(LyricsQuery.translit("Кино Kino")) // смешанный — не трогаем
        assertNull(LyricsQuery.translit("2024"))
    }

    // ---- сравнение ----

    @Test fun matchingAcrossScriptsAndJunk() {
        assertTrue(LyricsQuery.titleMatches("Группа крови", "Gruppa Krovi"))
        assertTrue(LyricsQuery.titleMatches("Группа крови", "Группа крови (Blood Type)"))
        assertTrue(LyricsQuery.titleMatches("Ёлка", "Елка"))
        assertFalse(LyricsQuery.titleMatches("Группа крови", "Кукушка"))
        assertTrue(LyricsQuery.artistMatches("Кино", "КИНО (KINO)"))
        assertTrue(LyricsQuery.artistMatches("Кино", "Группа КИНО"))
        assertTrue(LyricsQuery.artistMatches("Kino", "Кино"))
        assertTrue(LyricsQuery.artistMatches("Сплин", "Би-2, Сплин"))
        assertFalse(LyricsQuery.artistMatches("Кино", "Агата Кристи"))
    }

    private fun c(artist: String, title: String, sec: Int, synced: String? = null, plain: String? = null) =
        Candidate(artist, title, sec, synced, plain)

    @Test fun pickPrefersSyncedWithCloseDuration() {
        val q = Query("Кино", "Группа крови")
        val list = listOf(
            c("Кино", "Группа крови", 236, plain = "Тёплое место"),
            c("Кино", "Группа крови", 280, synced = "[00:01.00]Далеко по времени"),
            c("Кино", "Группа крови", 238, synced = "[00:01.00]Тёплое место"),
            c("Агата Кристи", "Группа крови", 236, synced = "[00:01.00]Чужая"),
        )
        assertEquals(Hit("[00:01.00]Тёплое место", true), LyricsQuery.pick(q, 236, list))
    }

    @Test fun pickPlainWhenNoSynced() {
        val q = Query("Кино", "Группа крови")
        val hit = LyricsQuery.pick(q, 236, listOf(c("Кино", "Группа крови", 250, synced = "[00:01.00]Тёплое место")))
        assertEquals(Hit("Тёплое место", false), hit) // тайминг от другой записи — только как текст
    }

    @Test fun pickRejectsTranslation() {
        val q = Query("Кино", "Группа крови")
        assertNull(LyricsQuery.pick(q, 236, listOf(c("Группа КИНО", "Группа крови", 236, plain = "It's such a warm place"))))
    }

    @Test fun pickWithoutArtistNeedsDuration() {
        val q = Query(null, "Кукушка")
        val list = listOf(c("Кино", "Кукушка", 400, synced = "[00:01.00]Песен"))
        assertNull(LyricsQuery.pick(q, 0, list))
        assertNull(LyricsQuery.pick(q, 300, list))
        assertNotNull(LyricsQuery.pick(q, 401, list))
    }

    // ---- NetEase ----

    @Test fun neteaseDropsCredits() {
        val raw = "[00:00.00] 作词 : Кино\n[00:01.00] 作曲 : Кино\n[00:32.09]Тёплое место\n[00:35.53]отпечатков наших ног."
        val l = Lrc.parse(NetEase.clean(raw))!!
        assertTrue(l.synced)
        assertEquals(listOf("Тёплое место", "отпечатков наших ног."), l.lines.map { it.text })
    }

    @Test fun neteaseInstrumentalIsNothing() {
        assertNull(NetEase.clean("[00:00.00] 纯音乐，请欣赏"))
        assertNull(NetEase.clean(""))
    }

    // ---- Genius ----

    @Test fun geniusPage() {
        val html = """
            <html><body><div id="lyrics-root">
            <div data-lyrics-container="true" class="Lyrics__Container">
              <div data-exclude-from-selection="true" class="Header"><span>42 Contributors</span><div>Перевод</div></div>
              [Куплет 1]<br/>Тёплое место, но улицы ждут<br/><a href="/x"><span>Отпечатков наших ног</span></a><br/><br/>
              [Припев]<br>Группа крови &mdash; на рукаве &amp; &#1046;
            </div>
            <div class="Other">Реклама</div>
            <div data-lyrics-container="true" class="Lyrics__Container"><i>Пожелай мне удачи</i></div>
            </div></body></html>
        """.trimIndent()
        assertEquals(
            "Тёплое место, но улицы ждут\nОтпечатков наших ног\n\nГруппа крови — на рукаве & Ж\nПожелай мне удачи",
            Genius.parse(html),
        )
    }

    @Test fun geniusEmpty() {
        assertNull(Genius.parse("<html><div>ничего</div></html>"))
    }
}
