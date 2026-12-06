package ru.muzpleer.playback.fx

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow

/**
 * Обработка звука: караоке → предусилитель → 10 полос → басы → ограничитель с упреждением.
 * Работает с float-отсчётами (−1..1), каналы чередуются. Без Android — проверяется обычными тестами.
 * Звук всегда задержан на [latency] кадров (~2 мс, упреждение ограничителя) — и при ровных настройках,
 * чтобы включение и выключение не давали скачка.
 *
 * Новые настройки не применяются скачком: усиления подтягиваются к цели блоками по [BLOCK] кадров,
 * поэтому ползунки и смена стиля не щёлкают.
 */
class FxEngine(val sampleRate: Int, val channels: Int) {
    private val fs = sampleRate.toDouble()
    private val n = FxSettings.BANDS_HZ.size

    private val curGain = DoubleArray(n)
    private val tgtGain = DoubleArray(n)
    private var curBass = 0.0
    private var tgtBass = 0.0
    private var curKar = 0.0
    private var tgtKar = 0.0
    private var curPre = 0.0
    /** Множитель предусилителя на последнем кадре: внутри блока он меняется плавно, по кадрам. */
    private var preLin = 1.0
    private var tgtPre = 0.0

    private val bands = Array(n) { Biquad.IDENTITY }
    private val bandState = Array(n) { BiquadState(channels) }
    private var bass = Biquad.IDENTITY
    private val bassState = BiquadState(channels)

    // Караоке: середина (L+R)/2 делится на низ (< KAR_LOW), верх (> KAR_HIGH) и голос между ними.
    // Низ и верх — Линквиц–Райли 4-го порядка (два Баттерворта подряд).
    private val karLow = Biquad.lowPass(KAR_LOW, fs)
    private val karHigh = Biquad.highPass(KAR_HIGH, fs)
    private val karState = Array(4) { BiquadState(1) }

    private val limiter = Limiter(channels, sampleRate)
    val latency get() = limiter.latency

    private val frame = DoubleArray(channels)
    private val outFrame = DoubleArray(channels)
    private val active = IntArray(n)

    /** Взаимное влияние полос (для [internalGains]) — своё для частоты дискретизации. */
    private val interaction = interactionMatrix(fs)

    /** Ничего не делает: всё на нуле и ограничитель отпущен. Тогда звук только задерживается. */
    val isIdle: Boolean
        get() = curPre == 0.0 && tgtPre == 0.0 && curBass == 0.0 && tgtBass == 0.0 &&
            curKar == 0.0 && tgtKar == 0.0 && limiter.released &&
            curGain.all { it == 0.0 } && tgtGain.all { it == 0.0 }

    /** Подавлять голос можно только в стерео. */
    val karaokePossible get() = channels == 2

    fun setTarget(s: FxSettings) {
        val g = s.gains
        val want = DoubleArray(n) { i ->
            if (s.enabled) (g.getOrNull(i) ?: 0f).toDouble().coerceIn(-MAX, MAX) else 0.0
        }
        internalGains(want, fs, interaction).copyInto(tgtGain)
        tgtBass = if (s.enabled) s.bassDb.toDouble().coerceIn(0.0, FxSettings.MAX_BASS_DB.toDouble()) else 0.0
        tgtKar = if (s.karaoke && karaokePossible) s.karaokeStrength.toDouble().coerceIn(0.0, 1.0) else 0.0
        tgtPre = -headroomDb(tgtGain, tgtBass, fs)
    }

    /** Сразу встать на цель, без плавного перехода (для начала песни и тестов). */
    fun jumpToTarget() {
        tgtGain.copyInto(curGain)
        curBass = tgtBass; curKar = tgtKar; curPre = tgtPre
        preLin = preTarget()
        rebuild()
    }

    fun reset() {
        bandState.forEach { it.clear() }
        bassState.clear()
        karState.forEach { it.clear() }
        limiter.reset()
    }

    /** Обрабатывает [frames] кадров в [buf] на месте. */
    fun process(buf: FloatArray, frames: Int) {
        var f = 0
        while (f < frames) {
            if (step()) rebuild()
            val end = minOf(frames, f + BLOCK)
            if (isIdle) delayBlock(buf, f, end) else processBlock(buf, f, end)
            f = end
        }
    }

    /** Выдаёт хвост, застрявший в задержке ([latency] кадров), — в конце потока. */
    fun drain(): FloatArray {
        val tail = FloatArray(latency * channels)
        process(tail, latency)
        return tail
    }

    private fun delayBlock(buf: FloatArray, from: Int, to: Int) {
        for (fr in from until to) {
            val base = fr * channels
            for (c in 0 until channels) frame[c] = buf[base + c].toDouble()
            limiter.delayOnly(frame, outFrame)
            for (c in 0 until channels) buf[base + c] = outFrame[c].toFloat()
        }
    }

    /** Подтягивает текущие значения к цели. true — что-то изменилось. */
    private fun step(): Boolean {
        var changed = false
        for (i in 0 until n) {
            val v = approach(curGain[i], tgtGain[i], DB_STEP)
            if (v != curGain[i]) { curGain[i] = v; changed = true }
        }
        approach(curBass, tgtBass, DB_STEP).let { if (it != curBass) { curBass = it; changed = true } }
        curPre = approach(curPre, tgtPre, DB_STEP)
        curKar = approach(curKar, tgtKar, KAR_STEP)
        return changed
    }

    private fun rebuild() {
        for (i in 0 until n) {
            bands[i] = bandFilter(i, fs, curGain[i])
        }
        bass = bassFilter(fs, curBass)
    }

    private fun preTarget() = 10.0.pow((curPre + KAR_MAKEUP_DB * curKar) / 20)

    private fun processBlock(buf: FloatArray, from: Int, to: Int) {
        val preEnd = preTarget()
        val preStep = (preEnd - preLin) / (to - from)
        var pre = preLin
        preLin = preEnd
        val kar = curKar
        var nActive = 0
        for (i in 0 until n) if (!bands[i].isIdentity) active[nActive++] = i
        val useBass = !bass.isIdentity
        for (fr in from until to) {
            val base = fr * channels
            for (c in 0 until channels) frame[c] = buf[base + c].toDouble()

            if (kar > 0.0) {
                val mid = (frame[0] + frame[1]) * 0.5
                val lo = karState[1].process(karLow, 0, karState[0].process(karLow, 0, mid))
                val hi = karState[3].process(karHigh, 0, karState[2].process(karHigh, 0, mid))
                val voice = mid - lo - hi
                frame[0] -= kar * voice
                frame[1] -= kar * voice
            }

            pre += preStep
            for (c in 0 until channels) {
                var y = frame[c] * pre
                for (j in 0 until nActive) { val i = active[j]; y = bandState[i].process(bands[i], c, y) }
                if (useBass) y = bassState.process(bass, c, y)
                frame[c] = y
            }

            limiter.process(frame, outFrame)
            for (c in 0 until channels) {
                buf[base + c] = outFrame[c].coerceIn(-1.0, 1.0).toFloat()
            }
        }
    }

    companion object {
        /** Блок сглаживания, кадров. Было 256 с шагом 0.4 дБ — ступеньки по 5 % громкости были слышны как треск. */
        const val BLOCK = 64
        /** Шаг сглаживания: 0.1 дБ за блок ≈ 12 дБ за 0.17 с при 44.1 кГц. */
        private const val DB_STEP = 0.1
        private const val KAR_STEP = 0.0075
        private val MAX = FxSettings.MAX_DB.toDouble()
        val LIMIT = Limiter.LIMIT
        /**
         * Какую долю прибавки громкости гасить предусилителем; остальное (до ~1–1.5 дБ на громких записях)
         * забирает ограничитель. Прежде гасился весь пик АЧХ − 2 дБ: «басы +12» опускали всю песню на 10 дБ,
         * и басы выходили не громче исходных — подъём был не слышен, всё просто становилось тише.
         */
        const val HEADROOM_SHARE = 0.7
        /** Без центра звук тише — немного добавляем. */
        private const val KAR_MAKEUP_DB = 2.0
        const val KAR_LOW = 150.0
        const val KAR_HIGH = 7500.0
        /** Наибольшее внутреннее усиление полосы при выравнивании, дБ. */
        private const val INTERNAL_MAX = 18.0

        /**
         * Средний спектр музыки (доля энергии по третям октавы, дБ; снят с 7 песен разных лет и жанров).
         * Нужен, чтобы оценить, насколько настройка прибавит громкости на деле: подъём басов прибавляет
         * много (в них основная энергия), подъём 8 кГц — почти ничего.
         */
        private val MUSIC_HZ = doubleArrayOf(
            22.0, 28.0, 35.0, 44.0, 56.0, 70.0, 89.0, 112.0, 141.0, 178.0, 224.0, 282.0, 355.0, 447.0, 563.0,
            709.0, 893.0, 1124.0, 1415.0, 1782.0, 2244.0, 2825.0, 3556.0, 4477.0, 5636.0, 7096.0, 8933.0,
            11246.0, 14158.0, 17825.0,
        )
        private val MUSIC_DB = doubleArrayOf(
            -24.5, -19.1, -7.7, -4.7, -2.3, 0.0, -0.8, -2.6, -4.8, -5.4, -5.6, -5.5, -6.2, -7.2, -6.8,
            -6.5, -8.4, -8.3, -10.1, -10.6, -10.9, -11.2, -13.0, -13.8, -15.1, -15.3, -15.6,
            -17.1, -20.4, -31.5,
        )

        private fun approach(cur: Double, tgt: Double, step: Double) = when {
            cur < tgt -> minOf(tgt, cur + step)
            cur > tgt -> maxOf(tgt, cur - step)
            else -> cur
        }

        /** Фильтр полосы [i]: колокол, верхняя — полка. */
        fun bandFilter(i: Int, fs: Double, gainDb: Double): Biquad =
            if (i == FxSettings.BANDS_HZ.lastIndex) Biquad.highShelf(FxSettings.TOP_SHELF_HZ, fs, gainDb)
            else Biquad.peaking(FxSettings.BANDS_HZ[i].toDouble(), fs, gainDb, FxSettings.BAND_Q)

        fun bassFilter(fs: Double, gainDb: Double): Biquad =
            Biquad.peaking(FxSettings.BASS_HZ, fs, gainDb, FxSettings.BASS_Q)

        /** m[i][j] — сколько дБ даёт полоса j на частоте полосы i на каждый свой дБ. */
        fun interactionMatrix(fs: Double): Array<DoubleArray> {
            val hz = FxSettings.BANDS_HZ
            val m = Array(hz.size) { DoubleArray(hz.size) }
            for (j in hz.indices) {
                val f = bandFilter(j, fs, 12.0)
                if (f.isIdentity) { m[j][j] = 1.0; continue } // полоса выше границы частот — не участвует
                for (i in hz.indices) m[i][j] = f.responseDb(hz[i].toDouble(), fs) / 12.0
            }
            return m
        }

        /**
         * Усиления фильтров, при которых АЧХ на частоте каждой полосы равна [want] (как на движках).
         * Соседние полосы перекрываются: без этого «всё +6» давало +8…+9, а одна полоса +12 поднимала
         * соседей на 3–4 дБ. Решаем линейную систему и уточняем три раза (форма колокола от усиления
         * зависит не строго линейно).
         */
        fun internalGains(want: DoubleArray, fs: Double, m: Array<DoubleArray> = interactionMatrix(fs)): DoubleArray {
            val k = want.size
            if (want.all { it == 0.0 }) return DoubleArray(k)
            val hz = FxSettings.BANDS_HZ
            val g = solve(m, want)
            repeat(3) {
                for (i in 0 until k) g[i] = g[i].coerceIn(-INTERNAL_MAX, INTERNAL_MAX)
                val filters = List(k) { bandFilter(it, fs, g[it]) }
                val err = DoubleArray(k) { i ->
                    if (filters[i].isIdentity && bandFilter(i, fs, 12.0).isIdentity) 0.0
                    else want[i] - filters.sumOf { it.responseDb(hz[i].toDouble(), fs) }
                }
                val d = solve(m, err)
                for (i in 0 until k) g[i] += d[i]
            }
            for (i in 0 until k) g[i] = g[i].coerceIn(-INTERNAL_MAX, INTERNAL_MAX)
            return g
        }

        /** Гаусс с выбором главного элемента; [a] не меняется. */
        private fun solve(a: Array<DoubleArray>, b: DoubleArray): DoubleArray {
            val k = b.size
            val m = Array(k) { r -> DoubleArray(k + 1) { c -> if (c < k) a[r][c] else b[r] } }
            for (col in 0 until k) {
                var p = col
                for (r in col + 1 until k) if (abs(m[r][col]) > abs(m[p][col])) p = r
                val t = m[p]; m[p] = m[col]; m[col] = t
                for (r in 0 until k) {
                    if (r == col) continue
                    val f = m[r][col] / m[col][col]
                    if (f != 0.0) for (c in col..k) m[r][c] -= f * m[col][c]
                }
            }
            return DoubleArray(k) { m[it][k] / m[it][it] }
        }

        private fun chain(gains: DoubleArray, bassDb: Double, fs: Double) =
            gains.mapIndexed { i, g -> bandFilter(i, fs, g) } + bassFilter(fs, bassDb)

        /** Наибольший подъём АЧХ всей цепочки (полосы + басы) по сетке 20 Гц … 20 кГц. */
        fun peakResponseDb(gains: DoubleArray, bassDb: Double, fs: Double): Double {
            if (gains.all { it <= 0.0 } && bassDb <= 0.0) return 0.0
            val filters = chain(gains, bassDb, fs)
            val top = minOf(20000.0, fs * 0.47)
            var best = 0.0
            val steps = 240
            for (k in 0..steps) {
                val hz = exp(ln(20.0) + (ln(top) - ln(20.0)) * k / steps)
                val db = filters.sumOf { it.responseDb(hz, fs) }
                if (db > best) best = db
            }
            return best
        }

        /** Насколько громче станет обычная музыка (энергия по среднему спектру), дБ; может быть < 0. */
        fun energyGainDb(gains: DoubleArray, bassDb: Double, fs: Double): Double {
            val filters = chain(gains, bassDb, fs)
            var sumW = 0.0; var sumOut = 0.0
            for (k in MUSIC_HZ.indices) {
                val hz = MUSIC_HZ[k]
                if (hz >= fs * 0.47) break
                val w = 10.0.pow(MUSIC_DB[k] / 10)
                sumW += w
                sumOut += w * 10.0.pow(filters.sumOf { it.responseDb(hz, fs) } / 10)
            }
            return 10 * log10(sumOut / sumW)
        }

        /**
         * Запас (насколько опустить общий уровень), дБ ≥ 0. Ровный подъём всего спектра — это просто
         * громкость, его гасим целиком; прибавку сверх него — на [HEADROOM_SHARE], остальное ловит ограничитель.
         * Не больше пика АЧХ − 1 дБ: сильнее опускать незачем.
         */
        fun headroomDb(gains: DoubleArray, bassDb: Double, fs: Double): Double {
            val peak = peakResponseDb(gains, bassDb, fs)
            if (peak <= 0.0) return 0.0
            val filters = chain(gains, bassDb, fs)
            // Общий подъём: наименьшая АЧХ в слышимой полосе 40 Гц … 12 кГц.
            var floor = Double.MAX_VALUE
            for (k in 0..60) {
                val hz = exp(ln(40.0) + (ln(minOf(12000.0, fs * 0.45)) - ln(40.0)) * k / 60)
                floor = minOf(floor, filters.sumOf { it.responseDb(hz, fs) })
            }
            floor = floor.coerceAtLeast(0.0)
            val e = energyGainDb(gains, bassDb, fs).coerceAtLeast(floor)
            val h = floor + HEADROOM_SHARE * (e - floor)
            return h.coerceIn(0.0, (peak - 1.0).coerceAtLeast(0.0))
        }
    }
}
