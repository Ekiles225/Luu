package com.aura.music

import com.aura.music.data.YouTubeMusic
import kotlinx.coroutines.runBlocking
import org.junit.Test

/**
 * Prueba contra YouTube real (necesita red). Úsala cuando algo deje de sonar para saber si
 * el fallo está en YouTube/InnerTubeX o en la app:
 *   ./gradlew :app:testDebugUnitTest --tests com.aura.music.LiveSmokeTest -i
 */
class LiveSmokeTest {
    @Test
    fun searchRadioAndResolve() = runBlocking {
        val yt = YouTubeMusic()
        val songs = yt.search("bad bunny")
        println("SEARCH ${songs.size}: " + songs.take(3).joinToString { "${it.title} / ${it.artist} / ${it.durationText}" })
        check(songs.isNotEmpty())
        val radio = yt.radio(songs.first().videoId)
        println("RADIO ${radio.size}: " + radio.take(3).joinToString { "${it.title} / ${it.artist}" })
        val t0 = System.currentTimeMillis()
        val s = yt.resolveStream(songs.first().videoId)
        println("STREAM ok client=${s.clientName} profile=${s.profileId} itag=${s.itag} mime=${s.mimeType} bitrate=${s.bitrate} rangeChunks=${s.useRangeChunks} boundedRange=${s.requireBoundedRange} in ${System.currentTimeMillis() - t0}ms")
        val conn = java.net.URL(s.audioUrl).openConnection() as java.net.HttpURLConnection
        s.headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
        conn.setRequestProperty("Range", "bytes=0-65535")
        println("HTTP ${conn.responseCode} bytes=${conn.inputStream.readBytes().size}")
        yt.close()
    }
}
