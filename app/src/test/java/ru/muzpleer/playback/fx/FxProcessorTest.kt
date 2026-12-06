package ru.muzpleer.playback.fx

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessingPipeline
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import com.google.common.collect.ImmutableList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Стык песен так, как его делает ExoPlayer: конец потока проходит по цепочке звеньев.
 * Звено перед нашим (у ExoPlayer — обрезка тишины MP3/AAC) шлёт нам «конец потока» на каждом проходе.
 */
class FxProcessorTest {
    /** Пропускает звук как есть, но активно — как TrimmingAudioProcessor у MP3 с задержкой кодера. */
    private class PassThrough : BaseAudioProcessor() {
        override fun onConfigure(inputAudioFormat: AudioFormat) = inputAudioFormat
        override fun queueInput(inputBuffer: ByteBuffer) {
            val n = inputBuffer.remaining()
            if (n == 0) return
            replaceOutputBuffer(n).put(inputBuffer).flip()
        }
    }

    private val format = AudioFormat(44100, 2, C.ENCODING_PCM_16BIT)

    private fun pcm(frames: Int): ByteBuffer {
        val b = ByteBuffer.allocateDirect(frames * 4).order(ByteOrder.nativeOrder())
        for (i in 0 until frames * 2) b.putShort(((i * 37) % 2000 - 1000).toShort())
        b.flip()
        return b
    }

    /** Одна песня через цепочку и до конца; число вышедших кадров или -1, если конца не дождались. */
    private fun playSong(pipeline: AudioProcessingPipeline, frames: Int): Int {
        pipeline.configure(format)
        pipeline.flush(AudioProcessor.StreamMetadata.DEFAULT)
        var out = 0
        val input = pcm(frames)
        var guard = 0
        while (input.hasRemaining()) {
            pipeline.queueInput(input)
            val o = pipeline.getOutput(); out += o.remaining(); o.position(o.limit())
            if (++guard > 10_000) return -1
        }
        pipeline.queueEndOfStream()
        guard = 0
        while (!pipeline.isEnded) {
            val o = pipeline.getOutput(); out += o.remaining(); o.position(o.limit())
            if (++guard > 1000) return -1
        }
        return out / 4
    }

    private fun chain(vararg p: AudioProcessor) = AudioProcessingPipeline(ImmutableList.copyOf(p))

    @Test fun songEndsWhenFxIsAlone() {
        val fx = FxProcessor({ FxSettings() })
        val latency = FxEngine(44100, 2).latency
        assertEquals(10_000 + latency, playSong(chain(fx), 10_000))
    }

    /** Было: после первой песни конец потока не наступал — плеер бесконечно писал тишину вместо следующей. */
    @Test fun songEndsBehindAnotherProcessor() {
        val fx = FxProcessor({ FxSettings() })
        val latency = FxEngine(44100, 2).latency
        val pipeline = chain(PassThrough(), fx)
        assertEquals(10_000 + latency, playSong(pipeline, 10_000))
        // Следующая песня в той же цепочке тоже доходит до конца и звучит целиком.
        assertEquals(5_000 + latency, playSong(pipeline, 5_000))
    }

    @Test fun karaokeSongEndsBehindAnotherProcessor() {
        val fx = FxProcessor({ FxSettings(karaoke = true, karaokeStrength = 1f) })
        val out = playSong(chain(PassThrough(), fx), 8_000)
        assertTrue("конец потока не наступил", out > 0)
    }
}
