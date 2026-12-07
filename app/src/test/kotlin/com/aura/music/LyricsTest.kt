package com.aura.music

import com.aura.music.data.Lyrics
import com.aura.music.data.LyricsProvider
import com.aura.music.data.Song
import com.aura.music.data.YouTubeMusic
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class LyricsTest {
    @Test
    fun parsesLrc() {
        val lines = Lyrics.parseLrc("[ar:X]\n[00:26.09] Hola\n[01:02.5]Adiós\n[00:10.123][00:40.00] Coro")
        assertEquals(listOf(10_123L, 26_090L, 40_000L, 62_500L), lines.map { it.timeMs })
        assertEquals("Coro", lines[0].text)
        val synced = Lyrics.Synced(lines)
        assertEquals(-1, synced.indexAt(5_000))
        assertEquals(1, synced.indexAt(30_000))
        assertEquals(3, synced.indexAt(999_999))
    }

    /** Necesita red. */
    @Test
    fun liveLookup() = runBlocking {
        val provider = LyricsProvider(YouTubeMusic().httpClient)
        val lyrics = provider.get(Song("x", "Marlboro Rojo (Video Oficial)", "Fuerza Regida", null, "2:37"), 0)
        println("LIVE: ${lyrics::class.simpleName} ${(lyrics as? Lyrics.Synced)?.lines?.take(2)}")
        check(lyrics is Lyrics.Synced)
    }
}
