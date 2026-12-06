package ru.muzpleer.text

import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.charset.Charset

class TextFixTest {
    private fun misread(s: String, real: String, shownAs: String) =
        String(s.toByteArray(Charset.forName(real)), Charset.forName(shownAs))

    @Test fun cp1251AsLatin1() = assertEquals("Кино - Группа крови", TextFix.fix("Êèíî - Ãðóïïà êðîâè"))

    @Test fun utf8AsCp1252() = assertEquals("Кино", TextFix.fix(misread("Кино", "UTF-8", "windows-1252")))

    @Test fun utf8AsCp1251() = assertEquals("Земфира", TextFix.fix(misread("Земфира", "UTF-8", "windows-1251")))

    @Test fun koi8AsCp1251() = assertEquals("Сплин", TextFix.fix(misread("Сплин", "KOI8-R", "windows-1251")))

    @Test fun cp866AsCp437() = assertEquals("Кино", TextFix.fix(misread("Кино", "IBM866", "IBM437")))

    @Test fun keepsGoodText() {
        for (s in listOf("ДДТ", "Кино", "АРИЯ", "Radiohead", "Beyoncé", "Motörhead", "Sigur Rós", "Би-2", "Океан Ельзи", "McCartney", "t.A.T.u."))
            assertEquals(s, TextFix.fix(s))
    }
}
