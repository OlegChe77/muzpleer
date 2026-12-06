package ru.muzpleer.text

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * Чинит «кракозябры»: текст, записанный в одной кодировке и прочитанный как другая.
 * Примеры: «Êèíî» (cp1251 как latin1), «РљРёРЅРѕ» (UTF-8 как cp1251),
 * «ÐšÐ¸Ð½Ð¾» (UTF-8 как cp1252), «лЙОП» (KOI8-R как cp1251), «è¿¡«» (cp866 как cp437).
 * Правильный текст не трогает.
 */
object TextFix {
    private fun cs(name: String): Charset? = runCatching { Charset.forName(name) }.getOrNull()

    /** Как строку ошибочно прочитали. */
    private val misread = listOfNotNull(
        cs("ISO-8859-1"), cs("windows-1252"), cs("windows-1251"), cs("IBM437"), cs("IBM850"),
    )

    /** В какой кодировке байты были на самом деле. */
    private val actual = listOfNotNull(cs("windows-1251"), cs("KOI8-R"), cs("IBM866"), cs("UTF-8"))

    private const val PUNCT = " .,;:!?'\"()[]{}-–—_&/\\+#№%@*«»„“”‘’…~|=<>$^`"
    private const val EXTRA_CYR = "ёЁіІїЇєЄґҐўЎ"
    private const val COMMON = "оеаинтсрвлкмдпуяыьгзбчйхжшюцщэфъё"
    private val WORD = Regex("[^\\p{L}]+")

    fun fix(input: String?): String {
        val s = input?.trim().orEmpty()
        if (s.isEmpty() || !hasAnomaly(s)) return s
        var best = s
        var bestScore = score(s)
        for (from in misread) {
            if (!from.newEncoder().canEncode(s)) continue
            val bytes = s.toByteArray(from)
            for (to in actual) {
                if (to == from) continue
                val cand = decodeStrict(bytes, to) ?: continue
                if (cand == s || hasAnomaly(cand)) continue
                val sc = score(cand)
                if (sc > bestScore + 0.3) {
                    best = cand
                    bestScore = sc
                }
            }
        }
        return best
    }

    private fun decodeStrict(bytes: ByteArray, cs: Charset): String? = try {
        cs.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    } catch (e: CharacterCodingException) {
        null
    }

    private fun isCyr(c: Char) = c in 'А'..'я' || c in EXTRA_CYR
    private fun isLat(c: Char) = c in 'a'..'z' || c in 'A'..'Z'
    private fun isNormal(c: Char) = isCyr(c) || isLat(c) || c.isDigit() || c in PUNCT

    /** Есть ли в строке признаки неправильной кодировки. */
    fun hasAnomaly(s: String): Boolean {
        if (s.any { !isNormal(it) }) return true
        return s.split(WORD).any(::wordAnomaly)
    }

    private fun wordAnomaly(w: String): Boolean {
        if (w.length < 2) return false
        val cyr = w.count(::isCyr)
        if (cyr == 0) return false
        if (cyr != w.length) return true // кириллица вперемешку с латиницей
        for (i in 1 until w.length) if (w[i].isUpperCase() && w[i - 1].isLowerCase()) return true
        return false
    }

    private fun score(s: String): Double {
        var sc = 0.0
        for (c in s) sc += when {
            c in COMMON -> 2.0 - COMMON.indexOf(c) * 0.03
            isCyr(c) -> 1.0
            isLat(c) -> 1.5
            c.isDigit() || c == ' ' -> 1.0
            c in PUNCT -> 0.5
            Character.isLetter(c) -> 0.2
            else -> -3.0
        }
        return sc / s.length
    }
}
