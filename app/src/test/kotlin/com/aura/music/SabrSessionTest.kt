package com.aura.music

import org.junit.Assume.assumeTrue
import com.metrolist.innertubex.extraction.ExtractedStream
import com.aura.music.player.StreamRejectedException
import com.aura.music.data.YouTubeMusic
import com.aura.music.player.SabrSession
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files

/**
 * Prueba contra YouTube real (necesita red): el archivo armado por SABR debe ser idéntico,
 * byte a byte, al que se descarga por la URL directa del mismo formato.
 */
class SabrSessionTest {
    @Test
    fun sabrBytesMatchDirectDownload() = runBlocking {
        val direct = YouTubeMusic(preferSabr = false)
        val sabrYt = YouTubeMusic(preferSabr = true)
        val id = direct.search("bohemian rhapsody").first().videoId
        // Hace falta una descarga directa con la que comparar: si toca SABR, se pide otra conexión.
        var d = direct.resolveStream(id)
        repeat(4) { if (d.sabrBootstrap != null) d = direct.replaceStream(id, d) ?: d }
        assumeTrue("YouTube no ofrece descarga directa ahora", d.sabrBootstrap == null)
        var s = sabrYt.resolveStream(id)
        assertEquals(d.itag, s.itag)
        val len = requireNotNull(d.contentLengthBytes)
        val durationMs = requireNotNull(s.sabrBootstrap) { "sin SABR (${s.profileId})" }.durationMs

        // Simula un reproductor que avanza 30x más rápido que el tiempo real desde [base].
        var base = 0L
        var since = System.currentTimeMillis()
        fun jumpTo(ms: Long) { base = ms; since = System.currentTimeMillis() }
        fun newSession(stream: ExtractedStream) = stream.sabrBootstrap?.let { bootstrap ->
            SabrSession(id, bootstrap, sabrYt.httpClient, Files.createTempDirectory("sabr").toFile(), playbackPositionMs = {
                (base + (System.currentTimeMillis() - since) * 30).coerceAtMost(durationMs)
            })
        }
        var session = newSession(s)
        var switches = 0
        val buf = ByteArray(64 * 1024)

        fun directRange(from: Long, count: Int, stream: ExtractedStream = d): ByteArray {
            val c = URL(stream.audioUrl).openConnection() as HttpURLConnection
            stream.headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            c.setRequestProperty("Range", "bytes=$from-${from + count - 1}")
            return c.inputStream.use { it.readBytes() }
        }

        // Igual que AuraDataSource: si YouTube corta, sigue desde el mismo byte por otra conexión.
        fun readRange(from: Long, count: Int): ByteArray {
            val out = ByteArray(count)
            var done = 0
            while (done < count) {
                val current = session
                if (current == null) {
                    directRange(from + done, count - done, s).copyInto(out, done)
                    return out
                }
                try {
                    val n = current.read(from + done, out, done, minOf(buf.size, count - done))
                    check(n > 0)
                    done += n
                } catch (e: StreamRejectedException) {
                    check(++switches <= 4)
                    val new = checkNotNull(runBlocking { sabrYt.replaceStream(id, s) })
                    println("SABRTEST corte en ${from + done}: ${s.profileId} -> ${new.profileId}")
                    assertEquals(s.itag to s.contentLengthBytes, new.itag to new.contentLengthBytes)
                    current.close()
                    s = new
                    session = newSession(new)
                }
            }
            return out
        }

        // 1) Lectura secuencial del primer ~1 MB (cabecera + primeros segmentos).
        var t0 = System.currentTimeMillis()
        val head = readRange(0, 1_000_000)
        println("SABRTEST head 1MB in ${System.currentTimeMillis() - t0}ms")
        assertArrayEquals(directRange(0, 1_000_000), head)

        // 2) Salto al 70 % (como cuando el usuario adelanta la canción).
        jumpTo((durationMs * 0.7).toLong())
        val seekAt = (len * 0.7).toLong()
        t0 = System.currentTimeMillis()
        val mid = readRange(seekAt, 300_000)
        println("SABRTEST seek 70% read 300KB in ${System.currentTimeMillis() - t0}ms")
        assertArrayEquals(directRange(seekAt, 300_000), mid)

        // 3) Hasta el final del archivo.
        jumpTo((durationMs * 0.95).toLong())
        val tailAt = len - 200_000
        val tail = readRange(tailAt, 200_000)
        assertArrayEquals(directRange(tailAt, 200_000), tail)
        session?.let { assertEquals(-1, it.read(len, buf, 0, buf.size)) }
        println("SABRTEST OK all ranges identical, cambios=$switches")
        session?.close()
        direct.close()
        sabrYt.close()
    }
}
