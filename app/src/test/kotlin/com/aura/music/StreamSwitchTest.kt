package com.aura.music

import com.aura.music.data.YouTubeMusic
import com.aura.music.player.SabrSession
import com.aura.music.player.StreamRejectedException
import com.metrolist.innertubex.extraction.ExtractedStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files

/**
 * Prueba real (necesita red): varias canciones a la vez, adelantando enseguida, que es cuando
 * YouTube corta algunas conexiones. La lectura debe seguir por otra con los mismos bytes.
 */
class StreamSwitchTest {
    @Test
    fun keepsReadingAfterACut() = runBlocking {
        val probe = YouTubeMusic()
        val ids = probe.search("bohemian rhapsody").take(3).map { it.videoId }
        val cuts = ids.map { id -> async(Dispatchers.IO) { listen(id) } }.awaitAll()
        println("SWITCH cortes por canción: $cuts")
        probe.close()
    }

    private fun httpRange(s: ExtractedStream, from: Long, count: Int): ByteArray {
        val c = URL(s.audioUrl).openConnection() as HttpURLConnection
        s.headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        c.setRequestProperty("Range", "bytes=$from-${from + count - 1}")
        return c.inputStream.use { it.readBytes() }
    }

    private fun listen(id: String): Int {
        val yt = YouTubeMusic(preferSabr = true) // cada canción con su propia sesión
        var stream = runBlocking { yt.resolveStream(id) }
        val length = stream.contentLengthBytes!!
        val duration = stream.sabrBootstrap!!.durationMs
        var base = 0L
        var since = System.currentTimeMillis()
        fun open(s: ExtractedStream) = s.sabrBootstrap?.let {
            SabrSession(id, it, yt.httpClient, Files.createTempDirectory("sabr").toFile(), {
                (base + System.currentTimeMillis() - since).coerceAtMost(duration)
            })
        }
        var session = open(stream)
        var cuts = 0
        val read = LinkedHashMap<Long, ByteArray>()
        for (at in listOf(0.0, 0.7, 0.3, 0.9)) {
            base = (duration * at).toLong()
            since = System.currentTimeMillis()
            val from = (length * at).toLong()
            val out = ByteArray(200_000)
            var done = 0
            while (done < out.size) {
                val current = session
                if (current == null) {
                    httpRange(stream, from + done, out.size - done).copyInto(out, done)
                    break
                }
                try {
                    done += current.read(from + done, out, done, minOf(65_536, out.size - done)).also { check(it > 0) }
                } catch (e: StreamRejectedException) {
                    check(++cuts <= 4) { "demasiados cortes" }
                    val t = System.currentTimeMillis()
                    val new = checkNotNull(runBlocking { yt.replaceStream(id, stream) }) { "sin otra conexión" }
                    println("SWITCH $id salto $at byte ${from + done}: ${stream.profileId} -> ${new.profileId} en ${System.currentTimeMillis() - t}ms")
                    assertEquals(stream.itag to stream.contentLengthBytes, new.itag to new.contentLengthBytes)
                    current.close()
                    stream = new
                    session = open(new)
                }
            }
            println("SWITCH $id salto $at listo en ${System.currentTimeMillis() - since}ms")
            read[from] = out
        }
        session?.close()
        // Con una descarga directa a mano, se comprueba que los bytes sean los correctos.
        if (stream.sabrBootstrap == null) read.forEach { (from, bytes) -> assertArrayEquals(httpRange(stream, from, bytes.size), bytes) }
        yt.close()
        return cuts
    }
}
