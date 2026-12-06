package ru.muzpleer.text

import org.junit.Assert.assertEquals
import org.junit.Test

class TrackResolverTest {
    /** Файл без тегов: система ставит имя файла в название и «<unknown>» в исполнителя. */
    private fun noTags(file: String, folder: String = "Music") =
        RawTrack(TitleParser.baseName(file), "<unknown>", folder, file, folder)

    private fun one(r: RawTrack) = TrackResolver.resolveAll(listOf(r)).first()

    @Test fun numberedFile() {
        val r = one(noTags("03. Кино - Группа крови.mp3"))
        assertEquals("Кино", r.artist); assertEquals("Группа крови", r.title); assertEquals(3, r.trackNo)
    }

    @Test fun underscoresAndYear() {
        val r = one(noTags("Земфира_–_Искала_[2000].mp3"))
        assertEquals("Земфира", r.artist); assertEquals("Искала", r.title); assertEquals(2000, r.year)
    }

    @Test fun junkAndSite() {
        val r = one(noTags("Сплин - Выхода нет (Official Video) [www.muzofon.ru].mp3"))
        assertEquals("Сплин", r.artist); assertEquals("Выхода нет", r.title)
    }

    @Test fun quoted() {
        val r = one(noTags("Сплин «Выхода нет».mp3"))
        assertEquals("Сплин", r.artist); assertEquals("Выхода нет", r.title)
    }

    @Test fun reversedByFolder() {
        val r = one(noTags("Группа крови - Кино.mp3", folder = "Кино"))
        assertEquals("Кино", r.artist); assertEquals("Группа крови", r.title)
    }

    @Test fun reversedByFrequency() {
        val list = TrackResolver.resolveAll(
            listOf("Karma Police - Radiohead.mp3", "Creep - Radiohead.mp3", "No Surprises - Radiohead.mp3")
                .map { noTags(it) },
        )
        list.forEach { assertEquals("Radiohead", it.artist) }
        assertEquals("Creep", list[1].title)
    }

    @Test fun mojibakeFileName() {
        val r = one(noTags("Êèíî - Ãðóïïà êðîâè.mp3"))
        assertEquals("Кино", r.artist); assertEquals("Группа крови", r.title)
    }

    @Test fun goodTagsKept() {
        val r = one(RawTrack("Karma Police", "Radiohead", "OK Computer", "06 karma.mp3"))
        assertEquals("Radiohead", r.artist); assertEquals("Karma Police", r.title); assertEquals("OK Computer", r.album)
    }

    @Test fun artistInsideTitleTag() {
        val r = one(RawTrack("Radiohead - Karma Police", "Radiohead", null, "x.mp3"))
        assertEquals("Karma Police", r.title)
    }

    @Test fun brokenTagEncoding() {
        val r = one(RawTrack("Ãðóïïà êðîâè", "Êèíî", null, "track.mp3"))
        assertEquals("Кино", r.artist); assertEquals("Группа крови", r.title)
    }

    @Test fun numberInTitleKept() {
        val r = one(noTags("99 Luftballons.mp3"))
        assertEquals("99 Luftballons", r.title); assertEquals(null, r.artist)
    }

    @Test fun artistTagButNoTitle() {
        val r = one(RawTrack("05 - Кино - Звезда по имени Солнце", "Кино", null, "05 - Кино - Звезда по имени Солнце.mp3"))
        assertEquals("Звезда по имени Солнце", r.title); assertEquals(5, r.trackNo)
    }
}
