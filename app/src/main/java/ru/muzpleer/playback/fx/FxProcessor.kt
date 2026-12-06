package ru.muzpleer.playback.fx

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Звено ExoPlayer: пропускает PCM через [FxEngine]. Настройки берёт из [settings] на каждом буфере
 * (это StateFlow.value — читать из звукового потока безопасно).
 * Плеер сам приводит любой вход к 16 битам (float-вывод выключен), но float тоже понимаем.
 * Звук всегда идёт через движок (и при ровных настройках): у него постоянная задержка ~2 мс
 * (упреждение ограничителя), и включение/выключение эквалайзера не даёт скачка. При ровных
 * настройках 16-битный звук проходит без изменений, только задержанным.
 */
@OptIn(UnstableApi::class)
class FxProcessor(
    private val settings: () -> FxSettings,
    private val onFormat: (channels: Int) -> Unit = {},
) : BaseAudioProcessor() {
    private var engine: FxEngine? = null
    private var applied: FxSettings? = null
    private var samples = FloatArray(0)
    /** Пришёл конец потока, хвост ещё не выпущен / уже выпущен (до следующего flush). */
    private var tailPending = false
    private var tailDone = false

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        val enc = inputAudioFormat.encoding
        if (enc != C.ENCODING_PCM_16BIT && enc != C.ENCODING_PCM_FLOAT) throw UnhandledAudioFormatException(inputAudioFormat)
        return inputAudioFormat
    }

    override fun onFlush() {
        tailPending = false
        tailDone = false
        val f = inputAudioFormat
        if (f.sampleRate <= 0 || f.channelCount <= 0) return
        val e = engine?.takeIf { it.sampleRate == f.sampleRate && it.channels == f.channelCount }
            ?: FxEngine(f.sampleRate, f.channelCount).also { engine = it; onFormat(f.channelCount) }
        e.reset()
        e.setTarget(settings().also { applied = it })
        e.jumpToTarget()
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) {
            if (tailPending) emitTail()
            return
        }
        val out = replaceOutputBuffer(size)
        val e = engine
        if (e != null) {
            val s = settings()
            if (s !== applied) { e.setTarget(s); applied = s }
        }
        if (e == null) {
            out.put(inputBuffer)
            out.flip()
            return
        }
        val input = inputBuffer.order(ByteOrder.nativeOrder())
        val float = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val count = if (float) size / 4 else size / 2
        if (samples.size < count) samples = FloatArray(count)
        val start = input.position()
        if (float) {
            for (i in 0 until count) samples[i] = input.getFloat(start + i * 4)
        } else {
            for (i in 0 until count) samples[i] = input.getShort(start + i * 2) / 32768f
        }
        input.position(start + size)

        e.process(samples, count / e.channels)
        write(out, samples, count, float)
        out.flip()
    }

    /**
     * Конец потока. ExoPlayer зовёт его повторно на каждом проходе цепочки, если перед нами есть другое
     * звено (обрезка тишины у MP3/AAC). Раньше каждый вызов выпускал новый хвост — конец не наступал
     * никогда, и на стыке песен плеер бесконечно писал тишину: следующая песня «шла» без звука до перемотки.
     * Поэтому хвост — один раз за поток, и выпускается в [queueInput], когда прежний вывод уже забран
     * (здесь его можно затереть).
     */
    override fun onQueueEndOfStream() {
        if (engine != null && !tailDone) tailPending = true
    }

    override fun isEnded(): Boolean = super.isEnded() && !tailPending

    private fun emitTail() {
        tailPending = false
        tailDone = true
        val e = engine ?: return
        val tail = e.drain()
        val float = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val out = replaceOutputBuffer(tail.size * (if (float) 4 else 2))
        write(out, tail, tail.size, float)
        out.flip()
    }

    private fun write(out: ByteBuffer, s: FloatArray, count: Int, float: Boolean) {
        if (float) {
            for (i in 0 until count) out.putFloat(s[i])
        } else {
            // ×32768 — точно обратно делению при чтении: ровные настройки не меняют ни бита.
            for (i in 0 until count) out.putShort(Math.round(s[i] * 32768f).coerceIn(-32768, 32767).toShort())
        }
    }

    override fun onReset() {
        engine = null
        applied = null
        tailPending = false
        tailDone = false
        samples = FloatArray(0)
    }
}
