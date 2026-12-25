package com.aura.music.player

import com.metrolist.innertubex.sabr.SabrProtocolException
import com.metrolist.innertubex.sabr.SabrFailureKind
import com.metrolist.innertubex.sabr.ExperimentalSabrApi
import com.metrolist.innertubex.sabr.SabrAudioStream
import com.metrolist.innertubex.sabr.SabrBootstrap
import io.ktor.client.HttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.io.RandomAccessFile
import java.util.TreeMap

/** YouTube cortó esta conexión; la canción puede seguir por otra. */
class StreamRejectedException(cause: Throwable) : IOException("Stream rejected by YouTube", cause)

/**
 * Convierte una sesión SABR en un archivo "con acceso aleatorio" que ExoPlayer puede leer.
 *
 * Cómo funciona SABR (comprobado con InnerTubeX):
 *  - Se pide audio a partir de un tiempo T; el servidor manda la cabecera del archivo y luego
 *    trozos de ~10 s, cada uno con su posición real en bytes dentro del archivo original.
 *  - El servidor solo va ~20–30 s por delante de la posición que le reporta el reproductor.
 *
 * Aquí cada trozo se escribe en un archivo temporal en su posición real. Cuando ExoPlayer pide un
 * byte que no tenemos (p. ej. tras adelantar la canción), se reabre la sesión en el tiempo que
 * corresponde a ese byte.
 */
@OptIn(ExperimentalSabrApi::class)
class SabrSession(
    val videoId: String,
    private val bootstrap: SabrBootstrap,
    private val httpClient: HttpClient,
    cacheDir: File,
    /** Posición actual del reproductor (ms) para esta canción; el servidor marca el ritmo con ella. */
    private val playbackPositionMs: () -> Long,
    /**
     * Para descargas: no hay reproductor, así que el "ritmo" lo marca el propio lector. Se le dice
     * al servidor que la reproducción va por donde va la descarga, y así sigue mandando trozos.
     */
    private val followReader: Boolean = false,
    /** Los fallos, para el reporte de problemas. */
    private val onEvent: (String) -> Unit = {},
) {
    val contentLength: Long = bootstrap.contentLengthBytes
        ?: throw IOException("SABR stream without content length")
    private val durationMs = bootstrap.durationMs.coerceAtLeast(1)

    private val file = File.createTempFile("sabr-", ".part", cacheDir)
    private val raf = RandomAccessFile(file, "rw").apply { setLength(contentLength) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Object()

    // Rangos de bytes ya descargados (fusionados) y tiempo de inicio de cada segmento por byte.
    private val ranges = TreeMap<Long, Long>() // inicio -> fin (exclusivo)
    private val segments = TreeMap<Long, Pair<Long, Long>>() // byte de inicio -> (byte de fin, ms de inicio)

    private var producer: Job? = null
    private var producerGeneration = 0
    private var producerStartMs = 0L
    private var producerFirstByte: Long? = null
    private var producerFrontier = 0L
    private var producerStartedAt = 0L
    private var producerDone = false
    private var failure: Throwable? = null
    private var closed = false

    // Cortes de red: el productor se relanza solo, con espera creciente, antes de dar error.
    private var consecutiveFailures = 0
    private var retryAt = 0L

    /**
     * Lee hasta [length] bytes en [position], esperando a que lleguen si hace falta.
     *
     * Esperar mucho es normal: el servidor solo va ~20–30 s por delante del reproductor, así que
     * con la canción en pausa la lectura queda bloqueada hasta que se reanude. Solo es un error si
     * la sesión SABR falla o no consigue arrancar. La espera se corta si ExoPlayer interrumpe el hilo.
     */
    @Volatile private var readerPosition = 0L

    fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
        if (position >= contentLength) return -1
        readerPosition = position
        synchronized(lock) {
            while (true) {
                if (closed) throw IOException("SABR session closed")
                val end = cachedEndAt(position)
                if (end != null) {
                    val n = minOf(length.toLong(), end - position).toInt()
                    raf.seek(position)
                    raf.readFully(buffer, offset, n)
                    return n
                }
                failure?.let {
                    throw if (it.isRejection()) StreamRejectedException(it) else IOException("SABR stream failed", it)
                }
                if (System.currentTimeMillis() >= retryAt) ensureProducerCovers(position)
                if (producerFirstByte == null && System.currentTimeMillis() - firstAttemptAt(position) > STARTUP_TIMEOUT_MS) {
                    throw IOException("SABR stream did not start for byte $position")
                }
                try {
                    lock.wait(WAIT_SLICE_MS)
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw InterruptedIOException("SABR read interrupted")
                }
            }
        }
    }

    // Momento en que empezamos a esperar un byte sin que ningún productor arrancara.
    private var waitingFor = -1L
    private var waitingSince = 0L

    private fun firstAttemptAt(position: Long): Long {
        if (waitingFor != position) {
            waitingFor = position
            waitingSince = System.currentTimeMillis()
        }
        return waitingSince
    }

    private fun ensureProducerCovers(position: Long) {
        val first = producerFirstByte
        val active = producer?.isActive == true && !producerDone
        val ok = when {
            !active -> false
            // Recién arrancado: aún no sabemos desde qué byte llegará; damos un margen.
            first == null -> System.currentTimeMillis() - producerStartedAt < STARTUP_GRACE_MS
            // Empezó demasiado tarde para este byte: hay que pedir desde antes.
            first > position -> false
            // Va secuencial y el byte está un poco más adelante: solo hay que esperar.
            else -> position - producerFrontier < MAX_FORWARD_GAP_BYTES
        }
        if (ok) return
        val startMs = if (active && first != null && first > position) {
            (producerStartMs - SEGMENT_MS).coerceAtLeast(0)
        } else {
            estimateTimeMs(position)
        }
        startProducer(startMs)
    }

    /** Traduce un byte a un tiempo: exacto si cae en un segmento conocido, si no, proporcional. */
    private fun estimateTimeMs(position: Long): Long {
        segments.floorEntry(position)?.let { (_, segment) ->
            val (end, ms) = segment
            if (position < end) return ms
        }
        return (durationMs * position / contentLength).coerceIn(0, durationMs)
    }

    private fun startProducer(startMs: Long) {
        producer?.cancel()
        val generation = ++producerGeneration
        producerStartMs = startMs
        producerFirstByte = null
        producerFrontier = 0L
        producerDone = false
        producerStartedAt = System.currentTimeMillis()
        failure = null
        producer = scope.launch {
            try {
                SabrAudioStream(
                    httpClient = httpClient,
                    bootstrap = bootstrap,
                    initialPlayerTimeMs = startMs,
                    playbackPositionMs = if (followReader) {
                        { durationMs * readerPosition / contentLength }
                    } else {
                        playbackPositionMs
                    },
                ).chunks().collect { chunk ->
                    synchronized(lock) {
                        if (generation != producerGeneration || closed) throw CancellationException()
                        raf.seek(chunk.startRange)
                        raf.write(chunk.data)
                        addRange(chunk.startRange, chunk.endRangeExclusive)
                        if (!chunk.isInitialization) {
                            chunk.startMs?.let { segments[chunk.startRange] = chunk.endRangeExclusive to it }
                            if (producerFirstByte == null) producerFirstByte = chunk.startRange
                            producerFrontier = chunk.endRangeExclusive
                            // Solo el audio cuenta como avance: la cabecera llega siempre, aunque luego corten.
                            consecutiveFailures = 0
                        }
                        lock.notifyAll()
                    }
                }
                synchronized(lock) {
                    if (generation == producerGeneration) producerDone = true
                    lock.notifyAll()
                }
            } catch (e: CancellationException) {
                // Reemplazado por otro productor o sesión cerrada.
            } catch (e: Throwable) {
                synchronized(lock) {
                    if (generation == producerGeneration) {
                        // Un corte breve de red no debe parar la música: se reintenta desde donde
                        // iba (1 s, 2 s, 4 s…). Solo tras varios fallos seguidos se da por perdido.
                        consecutiveFailures++
                        onEvent("SABR fallo $consecutiveFailures: ${e.message}")
                        if (e.isRejection() || consecutiveFailures > MAX_PRODUCER_RETRIES) {
                            failure = e
                        } else {
                            retryAt = System.currentTimeMillis() + (1_000L shl (consecutiveFailures - 1))
                        }
                    }
                    lock.notifyAll()
                }
            }
        }
    }

    /** YouTube no va a mandar más audio por esta conexión: repetir la petición no sirve. */
    private fun Throwable.isRejection() = this is SabrProtocolException &&
        (kind == SabrFailureKind.ATTESTATION_REQUIRED || kind == SabrFailureKind.RELOAD_PLAYER)

    private fun cachedEndAt(position: Long): Long? {
        val (start, end) = ranges.floorEntry(position) ?: return null
        return end.takeIf { position in start until end }
    }

    private fun addRange(start: Long, end: Long) {
        var s = start
        var e = end
        ranges.floorEntry(s)?.let { (ps, pe) -> if (pe >= s) { s = ps; e = maxOf(e, pe); ranges.remove(ps) } }
        while (true) {
            val (ns, ne) = ranges.ceilingEntry(s) ?: break
            if (ns > e) break
            e = maxOf(e, ne)
            ranges.remove(ns)
        }
        ranges[s] = e
    }

    fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            lock.notifyAll()
        }
        scope.cancel()
        runCatching { raf.close() }
        file.delete()
    }

    private companion object {
        const val SEGMENT_MS = 10_000L
        const val WAIT_SLICE_MS = 250L
        const val STARTUP_GRACE_MS = 8_000L
        const val STARTUP_TIMEOUT_MS = 25_000L
        const val MAX_PRODUCER_RETRIES = 4

        /** Si el byte pedido está a más de esto del frente de descarga, conviene saltar. */
        const val MAX_FORWARD_GAP_BYTES = 1_500_000L
    }
}
