package ru.muzpleer.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.muzpleer.playback.AudioFx
import ru.muzpleer.playback.fx.EqPresets
import ru.muzpleer.playback.fx.FxSettings
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun EqSheet(onDismiss: () -> Unit) {
    val fx by AudioFx.state.collectAsState()
    val channels by AudioFx.channels.collectAsState()
    TapeSheet(onDismiss, "Эквалайзер") {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Включён", Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.Medium)
                TapeSwitch(fx.enabled, AudioFx::setEnabled)
            }

            Spacer(Modifier.height(10.dp))
            FlowRow(
                Modifier.padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val chips = EqPresets.all.map { it.key to it.title } + (EqPresets.CUSTOM to "Свой")
                chips.forEach { (key, title) ->
                    val on = fx.enabled && fx.preset == key
                    Text(
                        title,
                        Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (on) Tape.Ink else Tape.PaperLine)
                            .clickable { AudioFx.usePreset(key) }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        color = if (on) Tape.Paper else Tape.Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                    )
                }
            }

            // Пульт: десять движков на корпусе кассеты. Двойное касание — в ноль.
            Spacer(Modifier.height(14.dp))
            Column(
                Modifier
                    .padding(horizontal = 16.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Tape.Shell)
                    .padding(horizontal = 6.dp, vertical = 10.dp)
                    .alpha(if (fx.enabled) 1f else 0.55f),
            ) {
                val gains = fx.gains
                Row(Modifier.fillMaxWidth()) {
                    gains.forEachIndexed { i, g ->
                        Text(db(g), Modifier.weight(1f), color = Tape.Cream, fontSize = 11.sp, textAlign = TextAlign.Center)
                    }
                }
                Row(Modifier.fillMaxWidth().height(190.dp)) {
                    gains.forEachIndexed { i, g ->
                        TapeFader(
                            value = g, min = -FxSettings.MAX_DB, max = FxSettings.MAX_DB, step = 0.5f, center = 0f,
                            vertical = true, label = "${hzLabel(FxSettings.BANDS_HZ[i])}: ${db(g)} дБ",
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        ) { AudioFx.setBand(i, it) }
                    }
                }
                Row(Modifier.fillMaxWidth()) {
                    FxSettings.BANDS_HZ.forEach { hz ->
                        Text(
                            hzShort(hz), Modifier.weight(1f), fontFamily = Hand, fontWeight = FontWeight.Bold,
                            color = Tape.Cream, fontSize = 17.sp, textAlign = TextAlign.Center,
                        )
                    }
                }
                Text(
                    "Гц  ·  ±12 дБ", Modifier.fillMaxWidth(), color = Tape.CreamLine.copy(alpha = 0.7f),
                    fontSize = 11.sp, textAlign = TextAlign.Center,
                )
            }

            Spacer(Modifier.height(14.dp))
            FaderRow("Басы", "${db(fx.bassDb)} дБ", Modifier.alpha(if (fx.enabled) 1f else 0.55f)) {
                TapeFader(
                    value = fx.bassDb, min = 0f, max = FxSettings.MAX_BASS_DB, step = 0.5f, center = 0f,
                    vertical = false, label = "Басы: ${db(fx.bassDb)} дБ", modifier = Modifier.weight(1f),
                ) { AudioFx.setBass(it) }
            }

            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 10.dp)) {
                    Text("Убрать голос", fontSize = 16.sp, fontWeight = FontWeight.Medium)
                    Text(
                        if (channels == 2) "Убирает голос из середины записи, басы остаются."
                        else "Эта запись моно — голос не отделить.",
                        fontSize = 13.sp, color = Tape.Brown,
                    )
                }
                TapeSwitch(fx.karaoke, AudioFx::setKaraoke)
            }
            if (fx.karaoke) {
                val pct = (fx.karaokeStrength * 100).roundToInt()
                FaderRow("Сила", "$pct%") {
                    TapeFader(
                        value = fx.karaokeStrength, min = 0f, max = 1f, step = 0.05f, center = 0f,
                        vertical = false, label = "Сила подавления голоса: $pct%", modifier = Modifier.weight(1f),
                    ) { AudioFx.setKaraokeStrength(it) }
                }
            }
        }
    }
}

@Composable
private fun FaderRow(title: String, value: String, modifier: Modifier = Modifier, fader: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(
        modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Tape.Shell)
            .padding(horizontal = 14.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.width(58.dp), fontFamily = Hand, fontWeight = FontWeight.Bold, fontSize = 21.sp, color = Tape.Cream)
        fader()
        Text(value, Modifier.width(52.dp), fontSize = 13.sp, color = Tape.Cream, textAlign = TextAlign.End)
    }
}

/**
 * Движок, как на магнитофонном пульте: прорезь, оранжевая полоса от [center] до движка, кремовая ручка.
 * Тянуть — плавно, касание — поставить сюда, двойное касание — вернуть в [center].
 */
@Composable
fun TapeFader(
    value: Float,
    min: Float,
    max: Float,
    step: Float,
    center: Float,
    vertical: Boolean,
    label: String,
    modifier: Modifier = Modifier,
    thickness: Dp = 44.dp,
    onChange: (Float) -> Unit,
) {
    val current by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    fun snap(v: Float) = ((v / step).roundToInt() * step).coerceIn(min, max)
    fun emit(v: Float) { val s = snap(v); if (s != current) change(s) }
    // Доля 0..1 вдоль движка (у вертикального — снизу вверх) с учётом полей под ручку.
    fun fraction(pos: Float, len: Float, pad: Float): Float {
        val f = ((pos - pad) / (len - 2 * pad).coerceAtLeast(1f)).coerceIn(0f, 1f)
        return if (vertical) 1f - f else f
    }
    // Вертикальный — на всю высоту блока (без fillMaxHeight Canvas получал высоту 0 и ручка ходила у верхнего края).
    val sizeMod = if (vertical) Modifier.width(thickness).fillMaxHeight() else Modifier.height(thickness)
    val slot = Color(0xFF121114)
    val fill = Tape.Orange
    val knob = Tape.Cream
    val knobLine = Tape.CreamInk
    val tick = Tape.CreamLine.copy(alpha = 0.35f)
    Canvas(
        modifier
            .then(sizeMod)
            .semantics {
                contentDescription = label
                stateDescription = label
                setProgress { v -> change(snap(v)); true }
            }
            .pointerInput(vertical, min, max) {
                val pad = 9.dp.toPx()
                detectTapGestures(
                    onDoubleTap = { change(center) },
                    onTap = { o ->
                        val len = if (vertical) size.height.toFloat() else size.width.toFloat()
                        emit(min + (max - min) * fraction(if (vertical) o.y else o.x, len, pad))
                    },
                )
            }
            .pointerInput(vertical, min, max) {
                val pad = 9.dp.toPx()
                var v = 0f
                if (vertical) {
                    detectVerticalDragGestures(onDragStart = { v = current }) { ch, dy ->
                        ch.consume()
                        v -= dy / (size.height - 2 * pad).coerceAtLeast(1f) * (max - min)
                        v = v.coerceIn(min, max); emit(v)
                    }
                } else {
                    detectHorizontalDragGestures(onDragStart = { v = current }) { ch, dx ->
                        ch.consume()
                        v += dx / (size.width - 2 * pad).coerceAtLeast(1f) * (max - min)
                        v = v.coerceIn(min, max); emit(v)
                    }
                }
            },
    ) {
        val pad = 9.dp.toPx()
        val len = (if (vertical) size.height else size.width) - 2 * pad
        val across = if (vertical) size.width else size.height
        fun posOf(v: Float): Float {
            val f = (v - min) / (max - min)
            return pad + len * (if (vertical) 1f - f else f)
        }
        val mid = across / 2
        val slotW = 5.dp.toPx()
        fun rect(a: Float, b: Float, w: Float, c: Color) {
            val s = minOf(a, b); val e = maxOf(a, b)
            if (vertical) drawRoundRect(c, Offset(mid - w / 2, s), Size(w, e - s), CornerRadius(w / 2))
            else drawRoundRect(c, Offset(s, mid - w / 2), Size(e - s, w), CornerRadius(w / 2))
        }
        // Риски каждые 3 дБ (полосы ±12 — 8 делений, басы 0…12 — 4), иначе 10 делений; у нуля — длиннее.
        val span = max - min
        val ticks = if (span >= 6f && abs(span / 3f - (span / 3f).roundToInt()) < 1e-3f) (span / 3f).roundToInt() else 10
        for (k in 0..ticks) {
            val p = pad + len * k / ticks
            val long = abs(min + (max - min) * k / ticks - center) < 1e-3f
            val half = if (long) across * 0.36f else across * 0.2f
            val w = 1.dp.toPx()
            if (vertical) drawLine(tick, Offset(mid - half, p), Offset(mid + half, p), w)
            else drawLine(tick, Offset(p, mid - half), Offset(p, mid + half), w)
        }
        rect(pad, pad + len, slotW, slot)
        val pv = posOf(current.coerceIn(min, max))
        rect(posOf(center), pv, slotW, fill)
        // Ручка: прямоугольник поперёк прорези с чертой посередине.
        val kw = minOf(across * 0.62f, 30.dp.toPx())
        val kh = 13.dp.toPx()
        val r = CornerRadius(3.dp.toPx())
        if (vertical) {
            drawRoundRect(Color.Black.copy(alpha = 0.35f), Offset(mid - kw / 2, pv - kh / 2 + 2.dp.toPx()), Size(kw, kh), r)
            drawRoundRect(knob, Offset(mid - kw / 2, pv - kh / 2), Size(kw, kh), r)
            drawLine(knobLine, Offset(mid - kw / 2 + 3.dp.toPx(), pv), Offset(mid + kw / 2 - 3.dp.toPx(), pv), 2.dp.toPx())
        } else {
            drawRoundRect(Color.Black.copy(alpha = 0.35f), Offset(pv - kh / 2, mid - kw / 2 + 2.dp.toPx()), Size(kh, kw), r)
            drawRoundRect(knob, Offset(pv - kh / 2, mid - kw / 2), Size(kh, kw), r)
            drawLine(knobLine, Offset(pv, mid - kw / 2 + 3.dp.toPx()), Offset(pv, mid + kw / 2 - 3.dp.toPx()), 2.dp.toPx())
        }
    }
}

private fun db(v: Float): String {
    val r = (v * 2).roundToInt() / 2f
    val s = if (r % 1f == 0f) r.roundToInt().toString() else "%.1f".format(r).replace('.', ',')
    return when {
        r > 0 -> "+$s"
        r < 0 -> s.replace("-", "−")
        else -> "0"
    }
}

private fun hzShort(hz: Int) = if (hz >= 1000) "${hz / 1000}к" else "$hz"
private fun hzLabel(hz: Int) = if (hz >= 1000) "${hz / 1000} кГц" else "$hz Гц"
