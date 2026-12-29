package ru.muzpleer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class RadioTest {
    private fun luminance(color: Long): Double {
        fun c(shift: Int): Double {
            val v = (color shr shift and 0xFF) / 255.0
            return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * c(16) + 0.7152 * c(8) + 0.0722 * c(0)
    }

    @Test fun `у каждой станции свой значок из букв названия`() {
        val all = Radio.STATIONS
        assertEquals(all.size, all.map { it.badge }.toSet().size)
        all.forEach { s ->
            assertTrue(s.name, s.badge.length in 1..2)
            s.badge.forEach { assertTrue("${s.name}: $it", s.name.contains(it, ignoreCase = true)) }
        }
    }

    @Test fun `буквы на значке читаются`() = Radio.STATIONS.forEach { s ->
        val l = luminance(s.color)
        // Та же граница, что в StationBadge: на светлом кружке буквы тёмные (0xFF2A2118), на тёмном — белые.
        val contrast = if (l > 0.21) (l + 0.05) / (luminance(0xFF2A2118) + 0.05) else 1.05 / (l + 0.05)
        assertTrue("${s.name}: $contrast", contrast >= 4.5)
    }
}
