package ru.muzpleer.playback.fx

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Коэффициенты биквадратного фильтра (формулы RBJ «Audio EQ Cookbook»), уже поделённые на a0.
 * Обработка — транспонированная прямая форма II, состояние хранится отдельно для каждого канала.
 */
class Biquad(
    val b0: Double, val b1: Double, val b2: Double,
    val a1: Double, val a2: Double,
) {
    /** Усиление на частоте [hz] при частоте дискретизации [fs], в дБ. */
    fun responseDb(hz: Double, fs: Double): Double {
        val w = 2 * PI * hz / fs
        val c1 = cos(w); val s1 = sin(w); val c2 = cos(2 * w); val s2 = sin(2 * w)
        val nr = b0 + b1 * c1 + b2 * c2; val ni = -(b1 * s1 + b2 * s2)
        val dr = 1 + a1 * c1 + a2 * c2; val di = -(a1 * s1 + a2 * s2)
        val mag2 = (nr * nr + ni * ni) / (dr * dr + di * di)
        return 10 * log10(mag2.coerceAtLeast(1e-30))
    }

    val isIdentity get() = b0 == 1.0 && b1 == 0.0 && b2 == 0.0 && a1 == 0.0 && a2 == 0.0

    companion object {
        val IDENTITY = Biquad(1.0, 0.0, 0.0, 0.0, 0.0)

        private fun norm(b0: Double, b1: Double, b2: Double, a0: Double, a1: Double, a2: Double) =
            Biquad(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)

        /** Частота у самой границы (или выше) — фильтр не нужен. */
        private fun tooHigh(hz: Double, fs: Double) = hz <= 0 || hz >= fs * 0.47

        /** Колокол: подъём/спад [gainDb] вокруг [hz] с добротностью [q]. */
        fun peaking(hz: Double, fs: Double, gainDb: Double, q: Double): Biquad {
            if (gainDb == 0.0 || tooHigh(hz, fs)) return IDENTITY
            val a = 10.0.pow(gainDb / 40)
            val w = 2 * PI * hz / fs
            val alpha = sin(w) / (2 * q)
            val c = cos(w)
            return norm(1 + alpha * a, -2 * c, 1 - alpha * a, 1 + alpha / a, -2 * c, 1 - alpha / a)
        }

        /** Полка снизу: всё ниже [hz] поднимается на [gainDb]. */
        fun lowShelf(hz: Double, fs: Double, gainDb: Double, slope: Double = 1.0): Biquad {
            if (gainDb == 0.0 || tooHigh(hz, fs)) return IDENTITY
            val a = 10.0.pow(gainDb / 40)
            val w = 2 * PI * hz / fs
            val c = cos(w)
            val alpha = sin(w) / 2 * sqrt((a + 1 / a) * (1 / slope - 1) + 2)
            val sa = 2 * sqrt(a) * alpha
            return norm(
                a * ((a + 1) - (a - 1) * c + sa),
                2 * a * ((a - 1) - (a + 1) * c),
                a * ((a + 1) - (a - 1) * c - sa),
                (a + 1) + (a - 1) * c + sa,
                -2 * ((a - 1) + (a + 1) * c),
                (a + 1) + (a - 1) * c - sa,
            )
        }

        /** Полка сверху: всё выше [hz] поднимается на [gainDb]. */
        fun highShelf(hz: Double, fs: Double, gainDb: Double, slope: Double = 1.0): Biquad {
            if (gainDb == 0.0 || tooHigh(hz, fs)) return IDENTITY
            val a = 10.0.pow(gainDb / 40)
            val w = 2 * PI * hz / fs
            val c = cos(w)
            val alpha = sin(w) / 2 * sqrt((a + 1 / a) * (1 / slope - 1) + 2)
            val sa = 2 * sqrt(a) * alpha
            return norm(
                a * ((a + 1) + (a - 1) * c + sa),
                -2 * a * ((a - 1) + (a + 1) * c),
                a * ((a + 1) + (a - 1) * c - sa),
                (a + 1) - (a - 1) * c + sa,
                2 * ((a - 1) - (a + 1) * c),
                (a + 1) - (a - 1) * c - sa,
            )
        }

        /** Фильтр нижних частот второго порядка (q = 0.7071 — Баттерворт). */
        fun lowPass(hz: Double, fs: Double, q: Double = 0.7071067811865476): Biquad {
            if (tooHigh(hz, fs)) return IDENTITY
            val w = 2 * PI * hz / fs
            val alpha = sin(w) / (2 * q)
            val c = cos(w)
            return norm((1 - c) / 2, 1 - c, (1 - c) / 2, 1 + alpha, -2 * c, 1 - alpha)
        }

        /** Фильтр верхних частот второго порядка. */
        fun highPass(hz: Double, fs: Double, q: Double = 0.7071067811865476): Biquad {
            if (tooHigh(hz, fs)) return Biquad(0.0, 0.0, 0.0, 0.0, 0.0)
            val w = 2 * PI * hz / fs
            val alpha = sin(w) / (2 * q)
            val c = cos(w)
            return norm((1 + c) / 2, -(1 + c), (1 + c) / 2, 1 + alpha, -2 * c, 1 - alpha)
        }
    }
}

/** Состояние одного фильтра для нескольких каналов. */
class BiquadState(channels: Int) {
    private val z1 = DoubleArray(channels)
    private val z2 = DoubleArray(channels)

    fun process(f: Biquad, ch: Int, x: Double): Double {
        val y = f.b0 * x + z1[ch]
        z1[ch] = f.b1 * x - f.a1 * y + z2[ch]
        z2[ch] = f.b2 * x - f.a2 * y
        return y
    }

    fun clear() { z1.fill(0.0); z2.fill(0.0) }
}
