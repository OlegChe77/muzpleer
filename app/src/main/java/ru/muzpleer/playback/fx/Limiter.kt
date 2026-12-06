package ru.muzpleer.playback.fx

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Ограничитель с упреждением: звук задерживается на [latency] кадров (~2 мс), и громкость успевает
 * плавно опуститься ещё до пика. Выход никогда не выше [LIMIT].
 *
 * Как устроено: нужное усиление каждого кадра (LIMIT / пик) → минимум за окно W кадров → плавный отпуск
 * → скользящее среднее за те же W кадров. Среднее за W кадров минимумов не больше нужного усиления
 * кадра, который как раз выходит из задержки W − 1, — отсюда гарантия без перегруза.
 * Прежний вариант без упреждения резал вершины волны на подъёме (на басах — слышимый хрип).
 */
class Limiter(private val channels: Int, sampleRate: Int) {
    /** Окно упреждения, кадров. */
    private val w = (LOOKAHEAD_S * sampleRate).roundToInt().coerceAtLeast(2)
    /** Задержка звука, кадров. */
    val latency = w - 1

    private val delay = DoubleArray(latency * channels)
    private var dPos = 0

    private val want = DoubleArray(w) { 1.0 }
    private val env = DoubleArray(w) { 1.0 }
    private var pos = 0
    private var holdVal = 1.0
    private var holdAge = 0
    private var envCur = 1.0
    private var envSum = w.toDouble()
    private val release = 1 - exp(-1.0 / (RELEASE_S * sampleRate))

    /** Ничего не убавляет и не собирается — можно только задерживать. */
    val released get() = envCur == 1.0 && holdVal == 1.0 && envSum >= w - 1e-9

    fun reset() {
        delay.fill(0.0); dPos = 0
        want.fill(1.0); env.fill(1.0); pos = 0
        holdVal = 1.0; holdAge = 0; envCur = 1.0; envSum = w.toDouble()
    }

    /** Кадр [x] заходит, в [out] выходит кадр, пришедший [latency] кадров назад, уже ограниченный. */
    fun process(x: DoubleArray, out: DoubleArray) {
        var peak = 0.0
        for (c in 0 until channels) { val a = abs(x[c]); if (a > peak) peak = a }
        val need = if (peak > LIMIT) LIMIT / peak else 1.0
        push(need)
        val g = envSum / w
        swap(x, out, g)
    }

    /** То же без ограничения: только задержка (все усиления на нуле — трогать звук нельзя). */
    fun delayOnly(x: DoubleArray, out: DoubleArray) {
        want[pos] = 1.0; env[pos] = 1.0
        pos = if (pos + 1 == w) 0 else pos + 1
        swap(x, out, 1.0)
    }

    private fun push(need: Double) {
        want[pos] = need
        // Минимум за последние w кадров: держим его, пока не устарел, тогда ищем заново.
        if (need <= holdVal) {
            holdVal = need; holdAge = 0
        } else if (++holdAge >= w) {
            var best = 1.0; var age = 0
            for (k in 0 until w) {
                val v = want[(pos - k + w) % w]
                if (v < best) { best = v; age = k }
            }
            holdVal = best; holdAge = age
        }
        envCur = minOf(holdVal, envCur + (1 - envCur) * release)
        if (envCur > 1 - 1e-9 && holdVal == 1.0) envCur = 1.0
        envSum += envCur - env[pos]
        env[pos] = envCur
        pos = if (pos + 1 == w) 0 else pos + 1
        if (pos == 0) envSum = env.sum() // без накопления ошибки
    }

    private fun swap(x: DoubleArray, out: DoubleArray, g: Double) {
        val base = dPos * channels
        for (c in 0 until channels) {
            out[c] = delay[base + c] * g
            delay[base + c] = x[c]
        }
        dPos = if (dPos + 1 == latency) 0 else dPos + 1
    }

    companion object {
        /** Порог: −0.5 дБ от полной шкалы. */
        val LIMIT = 10.0.pow(-0.5 / 20)
        const val LOOKAHEAD_S = 0.002
        const val RELEASE_S = 0.15
    }
}
