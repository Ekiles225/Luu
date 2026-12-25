package com.aura.music.player

import androidx.media3.common.C
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sqrt

/**
 * Mide los graves de lo que Luu está reproduciendo, para que el fantasmita baile a su ritmo. Lee
 * una copia del audio dentro del propio reproductor: no usa el micrófono ni guarda nada.
 *
 * El audio llega aquí unas décimas antes de oírse (queda en la cola de Android). Por eso cada
 * medición se guarda numerada y se consulta la que corresponde a lo que suena en este momento.
 */
class BeatMeter(private val clock: () -> Long = System::nanoTime) : TeeAudioProcessor.AudioBufferSink {
    /** Solo se calcula mientras alguien lo mira. */
    @Volatile var wanted = false

    private val ring = FloatArray(RING)
    private var sampleRate = 44_100
    private var channels = 2
    private var pcm16 = false
    private var lowPass = 0f
    private var energy = 0f
    private var inWindow = 0
    private var fedFrames = 0L

    // Reloj de lo ya escuchado desde el último vaciado.
    private var playing = false
    private var playedNanos = 0L
    private var since = 0L

    @Synchronized
    override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
        sampleRate = sampleRateHz
        channels = channelCount.coerceAtLeast(1)
        pcm16 = encoding == C.ENCODING_PCM_16BIT
        lowPass = 0f; energy = 0f; inWindow = 0; fedFrames = 0
        ring.fill(0f)
        playedNanos = 0; since = clock()
    }

    @Synchronized
    override fun handleBuffer(buffer: ByteBuffer) {
        if (!pcm16) return
        val data = buffer.order(ByteOrder.nativeOrder()).asShortBuffer()
        val frames = data.remaining() / channels
        if (!wanted) {
            // Se sigue contando para no perder el compás, pero sin analizar.
            val before = fedFrames / WINDOW
            fedFrames += frames
            inWindow = (fedFrames % WINDOW).toInt()
            energy = 0f
            for (w in maxOf(before, fedFrames / WINDOW - RING)..fedFrames / WINDOW) ring[(w % RING).toInt()] = 0f
            return
        }
        val k = (2 * PI * BASS_HZ / sampleRate).toFloat()
        val start = data.position()
        for (i in 0 until frames) {
            val x = data.get(start + i * channels) / 32768f
            lowPass += k * (x - lowPass)
            energy += lowPass * lowPass
            if (++inWindow == WINDOW) {
                ring[((fedFrames / WINDOW) % RING).toInt()] = sqrt(energy / WINDOW)
                energy = 0f
                inWindow = 0
            }
            fedFrames++
        }
    }

    @Synchronized
    fun setPlaying(value: Boolean) {
        if (value == playing) return
        val now = clock()
        if (playing) playedNanos += now - since
        since = now
        playing = value
    }

    /** Fuerza de los graves que se oyen ahora mismo. */
    @Synchronized
    fun bassNow(): Float {
        if (!playing || !pcm16) return 0f
        val now = clock()
        playedNanos += now - since
        since = now
        val lead = fedFrames - playedNanos * sampleRate / 1_000_000_000L
        // Si las cuentas no cuadran (corte de red, cambio de canción) se vuelve a un retraso típico.
        if (lead < sampleRate / 20 || lead > sampleRate * 2L) {
            playedNanos = ((fedFrames - sampleRate / 4).coerceAtLeast(0)) * 1_000_000_000L / sampleRate
        }
        val window = playedNanos * sampleRate / 1_000_000_000L / WINDOW
        return if (window < fedFrames / WINDOW) ring[(window % RING).toInt()] else 0f
    }

    companion object {
        private const val WINDOW = 1024
        private const val RING = 128 // unos 3 s
        private const val BASS_HZ = 140.0

        /** El del reproductor; la pantalla vive en el mismo proceso. */
        val shared = BeatMeter()
    }
}

/** Convierte la fuerza de los graves en golpes: subidas claras sobre el nivel reciente de la canción. */
class BeatDetector {
    private var peak = 0f
    private var average = 0f
    private var previous = 0f
    private var sinceBeat = 1f

    /** [dt] en segundos desde la consulta anterior. Devuelve true justo en el golpe. */
    fun update(level: Float, dt: Float): Boolean {
        sinceBeat += dt
        peak = maxOf(level, peak * (1f - 0.25f * dt).coerceAtLeast(0f))
        average += (level - average) * (dt / 0.6f).coerceAtMost(1f)
        val rising = level > previous
        previous = level
        val threshold = average + (peak - average) * 0.35f
        if (rising && level > 0.01f && level > threshold && peak > average * 1.15f && sinceBeat > 0.26f) {
            sinceBeat = 0f
            return true
        }
        return false
    }
}
