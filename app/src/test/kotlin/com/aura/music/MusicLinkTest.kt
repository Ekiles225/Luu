package com.aura.music

import com.aura.music.data.MusicLink
import com.aura.music.data.ProblemLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MusicLinkTest {
    @Test fun reconoce() {
        val song = MusicLink.SongLink("6R5i6wQCOCQ")
        assertEquals(song, MusicLink.parse("https://music.youtube.com/watch?v=6R5i6wQCOCQ&si=abc"))
        assertEquals(song, MusicLink.parse("Escucha esto: https://youtu.be/6R5i6wQCOCQ?si=x."))
        assertEquals(song, MusicLink.parse("https://www.youtube.com/watch?list=PLabcdefghijk&v=6R5i6wQCOCQ"))
        assertEquals(MusicLink.PlaylistLink("OLAK5uy_m2J2zyoo-Zb2z9eFVdhJv_kM4FWN1tZ_s"), MusicLink.parse("https://music.youtube.com/playlist?list=OLAK5uy_m2J2zyoo-Zb2z9eFVdhJv_kM4FWN1tZ_s"))
        assertEquals(MusicLink.ArtistLink("UC8U7wOw_Hd7ltvcWOWAp21g"), MusicLink.parse("https://music.youtube.com/channel/UC8U7wOw_Hd7ltvcWOWAp21g"))
    }

    @Test fun rechaza() {
        listOf("bad bunny", "https://evil.com/watch?v=6R5i6wQCOCQ", "https://music.youtube.com/watch?v=../../x", "https://music.youtube.com/", "https://music.youtube.com.evil.com/watch?v=6R5i6wQCOCQ")
            .forEach { assertNull(it, MusicLink.parse(it)) }
    }

    @Test fun `el reporte no lleva enlaces completos ni correos`() {
        assertEquals("fallo https://r1.googlevideo.com/… de (correo)", ProblemLog.clean("fallo https://r1.googlevideo.com/videoplayback?ip=1.2.3.4&sig=x de a.b@gmail.com"))
        assertEquals("desde /(ip) Luu 0.5.1", ProblemLog.clean("desde /192.168.1.20 Luu 0.5.1"))
    }
}
