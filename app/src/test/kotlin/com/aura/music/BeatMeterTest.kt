package com.aura.music

import androidx.media3.common.C
import com.aura.music.player.BeatDetector
import com.aura.music.player.BeatMeter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

class BeatMeterTest {
    private val rate = 44_100

    /** Reproduce [sample] simulando la cola de audio (0,5 s por delante) y devuelve cuándo hubo golpe. */
    private fun beats(seconds: Int, sample: (Double) -> Double): List<Double> {
        var now = 0L
        val meter = BeatMeter { now }
        val detector = BeatDetector()
        meter.wanted = true
        meter.flush(rate, 2, C.ENCODING_PCM_16BIT)
        meter.setPlaying(true)
        var fed = 0
        val hits = mutableListOf<Double>()
        for (frame in 0 until seconds * 60) {
            val t = frame / 60.0
            now = (t * 1e9).toLong()
            val until = ((t + 0.5) * rate).toInt()
            val buffer = ByteBuffer.allocate((until - fed) * 4).order(ByteOrder.nativeOrder())
            while (fed < until) {
                val v = (sample(fed / rate.toDouble()) * 32767).toInt().toShort()
                buffer.putShort(v).putShort(v); fed++
            }
            buffer.flip()
            meter.handleBuffer(buffer)
            if (detector.update(meter.bassNow(), 1 / 60f)) hits += t
        }
        return hits
    }

    @Test fun `sigue un bombo a 120 por minuto y a tiempo`() {
        val hits = beats(10) { t ->
            val since = t % 0.5
            0.7 * exp(-since / 0.08) * sin(2 * PI * 60 * since) + 0.1 * sin(2 * PI * 3000 * t)
        }.filter { it > 1 }
        assertEquals(18.0, hits.size.toDouble(), 1.0)
        assertTrue(hits.toString(), hits.all { h -> val off = h % 0.5; minOf(off, abs(0.5 - off)) < 0.08 })
    }

    @Test fun `sin graves no hay golpes`() {
        assertEquals(0, beats(5) { 0.0 }.size)
        assertTrue(beats(5) { t -> 0.05 * sin(2 * PI * 5000 * t) }.isEmpty())
    }
}
