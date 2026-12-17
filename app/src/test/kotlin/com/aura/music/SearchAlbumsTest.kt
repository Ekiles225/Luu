package com.aura.music

import com.aura.music.data.YouTubeMusic
import kotlinx.coroutines.runBlocking
import org.junit.Test

/** Prueba real (necesita red): buscar un cantante devuelve sus álbumes, y se pueden abrir. */
class SearchAlbumsTest {
    @Test
    fun artistAlbums() = runBlocking {
        val yt = YouTubeMusic()
        val albums = yt.searchAlbums("Bad Bunny")
        albums.take(8).forEach { println("ALBUM ${it.playlistId} | ${it.title} | ${it.subtitle} | ${it.thumbnailUrl?.take(40)}") }
        check(albums.size >= 3)
        val songs = yt.collection(albums.first().playlistId)
        println("ALBUM-SONGS ${albums.first().title}: ${songs.size} first=${songs.firstOrNull()?.title}")
        check(songs.isNotEmpty())
        yt.close()
    }
}
