package ru.muzpleer.playback.fx

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

class FxTest {
    private val fs = 44100.0

    private fun sine(hz: Double, frames: Int, ch: Int, amp: Double = 0.5, side: Boolean = false): FloatArray {
        val b = FloatArray(frames * ch)
        for (i in 0 until frames) {
            val v = (amp * sin(2 * PI * hz * i / fs)).toFloat()
            for (c in 0 until ch) b[i * ch + c] = if (side && c == 1) -v else v
        }
        return b
    }

    /** RMS канала [c] во второй половине (после переходных процессов). */
    private fun rms(b: FloatArray, ch: Int, c: Int = 0): Double {
        val frames = b.size / ch
        var s = 0.0; var n = 0
        for (i in frames / 2 until frames) { val v = b[i * ch + c].toDouble(); s += v * v; n++ }
        return sqrt(s / n)
    }

    private fun db(ratio: Double) = 20 * log10(ratio)

    private fun engine(s: FxSettings, ch: Int = 2) = FxEngine(fs.toInt(), ch).apply { setTarget(s); jumpToTarget() }

    // --- Биквады ---

    @Test fun peakingHitsGainAtCenter() {
        val f = Biquad.peaking(1000.0, fs, 6.0, 1.41)
        assertEquals(6.0, f.responseDb(1000.0, fs), 0.01)
        assertEquals(0.0, f.responseDb(20.0, fs), 0.1)
        assertEquals(0.0, f.responseDb(15000.0, fs), 0.2)
    }

    @Test fun peakingCutIsMirror() {
        val up = Biquad.peaking(250.0, fs, 9.0, 1.41)
        val down = Biquad.peaking(250.0, fs, -9.0, 1.41)
        for (hz in listOf(50.0, 150.0, 250.0, 400.0, 2000.0)) {
            assertEquals(0.0, up.responseDb(hz, fs) + down.responseDb(hz, fs), 0.01)
        }
    }

    @Test fun zeroGainIsIdentity() {
        assertTrue(Biquad.peaking(1000.0, fs, 0.0, 1.41).isIdentity)
        assertTrue(Biquad.lowShelf(100.0, fs, 0.0).isIdentity)
        assertTrue(Biquad.highShelf(11000.0, fs, 0.0).isIdentity)
    }

    @Test fun highShelfLiftsTopOnly() {
        val f = Biquad.highShelf(11000.0, fs, 8.0)
        assertEquals(8.0, f.responseDb(20000.0, fs), 0.5)
        assertEquals(0.0, f.responseDb(1000.0, fs), 0.1)
    }

    @Test fun bassKnobCoversAudibleBass() {
        // Колокол 90 Гц: слышимые 60–200 Гц поднимаются, инфрабас (его не слышно, а запас он ест) — мало.
        val f = FxEngine.bassFilter(fs, 12.0)
        assertEquals(12.0, f.responseDb(90.0, fs), 0.05)
        assertTrue(f.responseDb(60.0, fs) > 8)
        assertTrue(f.responseDb(150.0, fs) > 7)
        assertTrue(f.responseDb(200.0, fs) > 4)
        assertTrue(f.responseDb(25.0, fs) < 3)
        assertTrue(f.responseDb(1000.0, fs) < 0.5)
    }

    @Test fun bandAboveNyquistIsSkipped() {
        assertTrue(Biquad.peaking(16000.0, 22050.0, 6.0, 1.41).isIdentity)
    }

    @Test fun lowShelfLiftsBassOnly() {
        val f = Biquad.lowShelf(100.0, fs, 8.0, 0.8)
        assertEquals(8.0, f.responseDb(20.0, fs), 0.3)
        assertEquals(0.0, f.responseDb(5000.0, fs), 0.1)
    }

    @Test fun lowAndHighPassAreMinus3dbAtCutoff() {
        assertEquals(-3.01, Biquad.lowPass(150.0, fs).responseDb(150.0, fs), 0.05)
        assertEquals(-3.01, Biquad.highPass(7500.0, fs).responseDb(7500.0, fs), 0.05)
        assertEquals(0.0, Biquad.lowPass(150.0, fs).responseDb(20.0, fs), 0.1)
        assertEquals(0.0, Biquad.highPass(7500.0, fs).responseDb(18000.0, fs), 0.2)
    }

    @Test fun processedSineMatchesResponse() {
        val f = Biquad.peaking(1000.0, fs, 6.0, 1.41)
        val st = BiquadState(1)
        val frames = 44100
        var sIn = 0.0; var sOut = 0.0
        for (i in 0 until frames) {
            val x = sin(2 * PI * 1000 * i / fs)
            val y = st.process(f, 0, x)
            if (i > frames / 2) { sIn += x * x; sOut += y * y }
        }
        assertEquals(6.0, 10 * log10(sOut / sIn), 0.05)
    }

    // --- Движок ---

    @Test fun flatSettingsLeaveSoundUntouched() {
        val e = engine(FxSettings(enabled = true))
        assertTrue(e.isIdle)
        val b = sine(440.0, 4096, 2)
        val copy = b.copyOf()
        e.process(b, 4096)
        // Только задержка упреждения, ни один отсчёт не изменён.
        val d = e.latency * 2
        assertTrue(e.latency in 50..120)
        for (i in 0 until d) assertEquals(0f, b[i])
        for (i in d until b.size) assertEquals(copy[i - d], b[i])
    }

    @Test fun disabledEqIsIdleEvenWithGains() {
        val s = FxSettings(enabled = false, preset = "rock", bassDb = 10f)
        assertTrue(engine(s).isIdle)
    }

    /** Итоговое изменение уровня тона [hz] (тихого — ограничитель не вмешивается), дБ. */
    private fun toneGain(s: FxSettings, hz: Double, rate: Double = fs): Double {
        val e = FxEngine(rate.toInt(), 2).apply { setTarget(s); jumpToTarget() }
        val frames = rate.toInt()
        val b = FloatArray(frames * 2)
        for (i in 0 until frames) { val v = (0.05 * sin(2 * PI * hz * i / rate)).toFloat(); b[i * 2] = v; b[i * 2 + 1] = v }
        val inRms = rms(b, 2)
        e.process(b, frames)
        return db(rms(b, 2) / inRms)
    }

    private fun custom(vararg pairs: Pair<Int, Float>, bass: Float = 0f): FxSettings {
        val g = EqPresets.flat().toMutableList()
        pairs.forEach { (i, v) -> g[i] = v }
        return FxSettings(enabled = true, preset = EqPresets.CUSTOM, custom = g, bassDb = bass)
    }

    @Test fun bandBoostShowsUpInOutput() {
        val s = custom(5 to 6f) // 1 кГц
        val head = FxEngine.headroomDb(FxEngine.internalGains(DoubleArray(10).also { it[5] = 6.0 }, fs), 0.0, fs)
        assertTrue("запас $head", head < 1.0) // 1 кГц почти не прибавляет громкости — и опускать почти нечего
        assertEquals(6.0 - head, toneGain(s, 1000.0), 0.2)
        assertEquals(-head, toneGain(s, 60.0), 0.2)
    }

    @Test fun bassBoostIsReallyLouder() {
        // Прежде: «басы +12» опускали всю песню на 10 дБ, и басы выходили +2, середина −10.
        val s = custom(bass = 12f)
        val bass = toneGain(s, 90.0)
        val mid = toneGain(s, 1000.0)
        assertTrue("басы $bass дБ", bass > 5.5)
        assertTrue("середина $mid дБ", mid > -6.5)
        assertEquals(12.0, bass - mid, 0.3) // соотношение — ровно как на движке
    }

    @Test fun everyPresetLiftsItsBoostedBand() {
        // Самая поднятая полоса стиля звучит громче, чем без эквалайзера (раньше бывало тише).
        for (p in EqPresets.all) {
            val top = p.gains.indices.maxBy { p.gains[it] }
            if (p.gains[top] < 4f) continue
            val hz = FxSettings.BANDS_HZ[top].toDouble().coerceAtMost(12000.0)
            val g = toneGain(FxSettings(enabled = true, preset = p.key), hz)
            assertTrue("${p.title}: ${FxSettings.BANDS_HZ[top]} Гц $g дБ", g > p.gains[top] * 0.45)
        }
    }

    // --- Полосы: движок = настоящие дБ ---

    private fun bandResponse(want: DoubleArray, rate: Double): DoubleArray {
        val g = FxEngine.internalGains(want, rate)
        val filters = g.indices.map { FxEngine.bandFilter(it, rate, g[it]) }
        return DoubleArray(want.size) { i -> filters.sumOf { it.responseDb(FxSettings.BANDS_HZ[i].toDouble(), rate) } }
    }

    @Test fun bandsMatchSliders() {
        val patterns = listOf(
            DoubleArray(10) { 6.0 }, DoubleArray(10) { 12.0 }, DoubleArray(10) { -12.0 },
            DoubleArray(10) { if (it % 2 == 0) 6.0 else -6.0 },
            DoubleArray(10).also { it[5] = 12.0 }, DoubleArray(10).also { it[9] = 12.0 },
        ) + EqPresets.all.map { p -> DoubleArray(10) { p.gains[it].toDouble() } }
        for (rate in listOf(44100.0, 48000.0)) for (want in patterns) {
            val got = bandResponse(want, rate)
            for (i in want.indices) assertEquals("${rate.toInt()} ${want.toList()} полоса $i", want[i], got[i], 0.3)
        }
    }

    @Test fun neighbourBandsDoNotLeak() {
        // Одна полоса +12: соседи на своих частотах остаются около нуля (раньше +3…4 дБ).
        val got = bandResponse(DoubleArray(10).also { it[5] = 12.0 }, fs)
        assertEquals(0.0, got[4], 0.3)
        assertEquals(0.0, got[6], 0.3)
    }

    @Test fun equalBandsGiveFlatLine() {
        // Все полосы +6: между полосами 62 Гц … 8 кГц нет горбов и провалов больше 1 дБ.
        for (rate in listOf(44100.0, 48000.0)) {
            val g = FxEngine.internalGains(DoubleArray(10) { 6.0 }, rate)
            val filters = g.indices.map { FxEngine.bandFilter(it, rate, g[it]) }
            var hz = 62.0
            while (hz < 8000) {
                assertEquals("$hz Гц", 6.0, filters.sumOf { it.responseDb(hz, rate) }, 1.0)
                hz *= 1.05
            }
        }
    }

    @Test fun limiterNeverClipsAtMaxBoost() {
        val max = List(10) { FxSettings.MAX_DB }
        val e = engine(FxSettings(enabled = true, preset = EqPresets.CUSTOM, custom = max, bassDb = FxSettings.MAX_BASS_DB))
        val rnd = Random(1)
        val frames = 44100 * 2
        val b = FloatArray(frames * 2)
        for (i in 0 until frames) {
            // Громкий бас + шум на полной шкале.
            val v = 0.7 * sin(2 * PI * 50 * i / fs) + 0.3 * (rnd.nextDouble() * 2 - 1)
            b[i * 2] = v.toFloat(); b[i * 2 + 1] = (-v).toFloat()
        }
        e.process(b, frames)
        val peak = b.maxOf { abs(it) }.toDouble()
        assertTrue("пик $peak", peak <= FxEngine.LIMIT + 1e-6)
    }

    @Test fun limiterDoesNotDistortSteadyTone() {
        // Громкий бас выше порога: упреждение опускает уровень заранее, вершины волны не срезаются.
        val lim = Limiter(1, fs.toInt())
        val frames = 44100
        val out = DoubleArray(frames)
        val x = DoubleArray(1); val y = DoubleArray(1)
        for (i in 0 until frames) { x[0] = sin(2 * PI * 60 * i / fs); lim.process(x, y); out[i] = y[0] }
        assertTrue(out.maxOf { abs(it) } <= FxEngine.LIMIT + 1e-9)
        // Остаток после вычитания чистого 60 Гц (подгонка по второй половине) — искажения.
        var ss = 0.0; var sc = 0.0; var n = 0
        val from = frames / 2
        for (i in from until frames) {
            val t = 2 * PI * 60 * (i - lim.latency) / fs
            ss += out[i] * sin(t); sc += out[i] * kotlin.math.cos(t); n++
        }
        val a = 2 * ss / n; val bc = 2 * sc / n
        var res = 0.0; var sig = 0.0
        for (i in from until frames) {
            val t = 2 * PI * 60 * (i - lim.latency) / fs
            val fit = a * sin(t) + bc * kotlin.math.cos(t)
            res += (out[i] - fit) * (out[i] - fit); sig += fit * fit
        }
        val thd = sqrt(res / sig)
        assertTrue("искажения ${thd * 100} %", thd < 0.01)
    }

    @Test fun turningOnAndOffDoesNotClick() {
        // Включаем и выключаем эквалайзер посреди звука: соседние отсчёты не прыгают сильнее самой волны.
        val e = engine(FxSettings(enabled = false))
        val on = FxSettings(enabled = true, preset = "rock", bassDb = 12f)
        val frames = 44000
        val b = sine(200.0, frames, 2, amp = 0.5)
        val maxStep = 0.5 * 2 * PI * 200 / fs
        val chunk = 1000
        var f = 0
        while (f < frames) {
            if (f == 10000) e.setTarget(on)
            if (f == 30000) e.setTarget(FxSettings(enabled = false))
            val part = b.copyOfRange(f * 2, (f + chunk) * 2)
            e.process(part, chunk)
            part.copyInto(b, f * 2)
            f += chunk
        }
        var worst = 0.0; var at = 0
        for (i in (e.latency + 1) until frames) { val d = abs((b[i * 2] - b[(i - 1) * 2]).toDouble()); if (d > worst) { worst = d; at = i } }
        val amp = (maxOf(0, at - 300) until minOf(frames, at + 300)).maxOf { abs(b[it * 2]) }
        assertTrue("скачок $worst на $at, размах $amp", worst < maxStep * 1.25)
        assertTrue("вернулся в покой", e.isIdle)
    }

    @Test fun drainReturnsTail() {
        val e = engine(FxSettings(enabled = true))
        val b = sine(440.0, 1000, 2)
        val copy = b.copyOf()
        e.process(b, 1000)
        val tail = e.drain()
        assertEquals(e.latency * 2, tail.size)
        for (i in tail.indices) assertEquals(copy[copy.size - tail.size + i], tail[i])
    }

    @Test fun limiterHoldsForEveryPreset() {
        for (p in EqPresets.all) {
            val e = engine(FxSettings(enabled = true, preset = p.key, bassDb = 12f, karaoke = true, karaokeStrength = 1f))
            val b = FloatArray(8192 * 2) { if ((it / 2) % 40 < 20) 1f else -1f } // меандр на полной шкале
            e.process(b, 8192)
            assertTrue(p.title, b.maxOf { abs(it) } <= FxEngine.LIMIT + 1e-6)
        }
    }

    @Test fun headroomFollowsPeak() {
        val flat = DoubleArray(10)
        assertEquals(0.0, FxEngine.peakResponseDb(flat, 0.0, fs), 1e-9)
        assertEquals(0.0, FxEngine.headroomDb(flat, 0.0, fs), 1e-9)
        val one = DoubleArray(10).also { it[3] = 9.0 }
        assertEquals(9.0, FxEngine.peakResponseDb(one, 0.0, fs), 0.15)
        val cut = DoubleArray(10) { -6.0 }
        assertEquals(0.0, FxEngine.peakResponseDb(cut, 0.0, fs), 1e-9)
        assertEquals(0.0, FxEngine.headroomDb(cut, 0.0, fs), 1e-9)
    }

    @Test fun headroomIsModest() {
        // Ровный подъём всего — просто громкость: гасится почти целиком.
        val all = FxEngine.internalGains(DoubleArray(10) { 12.0 }, fs)
        assertTrue(FxEngine.headroomDb(all, 0.0, fs) > 11.0)
        // Басы +12: опускаем на 70 % прибавки энергии (≈ 5.7 дБ), а не на весь пик (было 10 дБ).
        val bass = FxEngine.headroomDb(DoubleArray(10), 12.0, fs)
        assertTrue("басы $bass", bass in 4.5..7.0)
        // Верха почти не прибавляют энергии — и почти не опускаем.
        val treble = FxEngine.internalGains(DoubleArray(10) { if (it >= 7) 8.0 else 0.0 }, fs)
        assertTrue(FxEngine.headroomDb(treble, 0.0, fs) < 1.0)
    }

    @Test fun settingsChangeSmoothly() {
        val e = engine(FxSettings(enabled = true))
        val ref = engine(FxSettings(enabled = true))
        e.setTarget(custom(5 to 12f))
        // Первые блоки после смены почти не отличаются от звука без смены — без скачка.
        val b = sine(1000.0, FxEngine.BLOCK * 2, 2, amp = 0.1)
        val copy = b.copyOf()
        e.process(b, FxEngine.BLOCK * 2)
        ref.process(copy, FxEngine.BLOCK * 2)
        var diff = 0.0
        for (i in b.indices) diff = maxOf(diff, abs((b[i] - copy[i]).toDouble()))
        assertTrue("скачок $diff", diff < 0.01)
    }

    // --- Караоке ---

    private fun karaoke(strength: Float = 1f) = engine(FxSettings(karaoke = true, karaokeStrength = strength))

    @Test fun karaokeRemovesCenteredVoice() {
        val e = karaoke()
        val b = sine(1000.0, 44100, 2, amp = 0.3)
        val inRms = rms(b, 2)
        e.process(b, 44100)
        assertTrue("осталось ${db(rms(b, 2) / inRms)} дБ", db(rms(b, 2) / inRms) < -30)
    }

    @Test fun karaokeKeepsBass() {
        val e = karaoke()
        val b = sine(60.0, 44100, 2, amp = 0.3)
        val inRms = rms(b, 2)
        e.process(b, 44100)
        assertTrue("бас ${db(rms(b, 2) / inRms)} дБ", db(rms(b, 2) / inRms) > -3)
    }

    @Test fun karaokeKeepsSideInstruments() {
        val e = karaoke()
        val b = sine(1000.0, 44100, 2, amp = 0.3, side = true) // L = −R: инструмент по краям
        val inL = rms(b, 2, 0); val inR = rms(b, 2, 1)
        e.process(b, 44100)
        assertTrue(db(rms(b, 2, 0) / inL) > -1)
        assertTrue(db(rms(b, 2, 1) / inR) > -1)
    }

    @Test fun karaokeStrengthIsGradual() {
        val half = karaoke(0.5f)
        val b = sine(1000.0, 44100, 2, amp = 0.3)
        val inRms = rms(b, 2)
        half.process(b, 44100)
        val d = db(rms(b, 2) / inRms)
        assertTrue("половина: $d дБ", d < -3 && d > -10)
    }

    @Test fun karaokeIgnoredForMono() {
        val e = engine(FxSettings(karaoke = true, karaokeStrength = 1f), ch = 1)
        assertTrue(e.isIdle)
    }

    // --- Стили ---

    @Test fun presetsAreComplete() {
        val titles = EqPresets.all.map { it.title }
        for (t in listOf("Громче голос", "Больше низких", "Больше высоких", "Рок", "Поп", "Классика", "Джаз", "Электроника", "Мягкий/ночной", "Ровный")) {
            assertTrue(t, t in titles)
        }
        EqPresets.all.forEach { p ->
            assertEquals(p.title, FxSettings.BANDS_HZ.size, p.gains.size)
            assertTrue(p.title, p.gains.all { abs(it) <= FxSettings.MAX_DB })
        }
    }

    @Test fun customPresetUsesOwnBands() {
        val g = List(10) { it.toFloat() - 5 }
        assertEquals(g, FxSettings(preset = EqPresets.CUSTOM, custom = g).gains)
        assertEquals(EqPresets.byKey["rock"]!!.gains, FxSettings(preset = "rock", custom = g).gains)
    }
}
