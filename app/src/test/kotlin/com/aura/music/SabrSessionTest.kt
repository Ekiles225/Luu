package com.aura.music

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
        val d = direct.resolveStream(id)
        val s = sabrYt.resolveStream(id)
        val bootstrap = requireNotNull(s.sabrBootstrap) { "no SABR stream (profile=${s.profileId})" }
        println("SABRTEST direct=${d.profileId} itag=${d.itag} len=${d.contentLengthBytes} | sabr=${s.profileId} itag=${bootstrap.audioFormat.itag} len=${bootstrap.contentLengthBytes}")
        assertEquals(d.itag, bootstrap.audioFormat.itag)

        // Simula un reproductor que avanza 30x más rápido que el tiempo real desde [base].
        var base = 0L
        var since = System.currentTimeMillis()
        fun jumpTo(ms: Long) { base = ms; since = System.currentTimeMillis() }
        val session = SabrSession(id, bootstrap, sabrYt.httpClient, Files.createTempDirectory("sabr").toFile(), playbackPositionMs = {
            (base + (System.currentTimeMillis() - since) * 30).coerceAtMost(bootstrap.durationMs)
        })
        val buf = ByteArray(64 * 1024)

        fun readRange(from: Long, count: Int): ByteArray {
            val out = ByteArray(count)
            var done = 0
            while (done < count) {
                val n = session.read(from + done, out, done, minOf(buf.size, count - done))
                check(n > 0)
                done += n
            }
            return out
        }

        fun directRange(from: Long, count: Int): ByteArray {
            val c = URL(d.audioUrl).openConnection() as HttpURLConnection
            d.headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            c.setRequestProperty("Range", "bytes=$from-${from + count - 1}")
            return c.inputStream.use { it.readBytes() }
        }

        val len = session.contentLength
        // 1) Lectura secuencial del primer ~1 MB (cabecera + primeros segmentos).
        var t0 = System.currentTimeMillis()
        val head = readRange(0, 1_000_000)
        println("SABRTEST head 1MB in ${System.currentTimeMillis() - t0}ms")
        assertArrayEquals(directRange(0, 1_000_000), head)

        // 2) Salto al 70 % (como cuando el usuario adelanta la canción).
        jumpTo((bootstrap.durationMs * 0.7).toLong())
        val seekAt = (len * 0.7).toLong()
        t0 = System.currentTimeMillis()
        val mid = readRange(seekAt, 300_000)
        println("SABRTEST seek 70% read 300KB in ${System.currentTimeMillis() - t0}ms")
        assertArrayEquals(directRange(seekAt, 300_000), mid)

        // 3) Hasta el final del archivo.
        jumpTo((bootstrap.durationMs * 0.95).toLong())
        val tailAt = len - 200_000
        val tail = readRange(tailAt, 200_000)
        assertArrayEquals(directRange(tailAt, 200_000), tail)
        assertEquals(-1, session.read(len, buf, 0, buf.size))
        println("SABRTEST OK all ranges identical")
        session.close()
        direct.close()
        sabrYt.close()
    }
}
