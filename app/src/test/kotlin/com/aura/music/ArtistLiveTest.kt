package com.aura.music

import com.aura.music.data.YouTubeMusic
import kotlinx.coroutines.runBlocking
import org.junit.Test

/** Prueba real (necesita red): artistas, sugerencias y datos a partir de un enlace. */
class ArtistLiveTest {
    @Test
    fun artist() = runBlocking {
        val yt = YouTubeMusic()
        val found = yt.searchArtists("zion y lennox")
        println("ARTISTS ${found.take(3)}")
        val start = System.currentTimeMillis()
        val first = yt.artist(found.first().id)
        val firstMs = System.currentTimeMillis() - start
        val page = yt.completeArtist(first)
        println("TIEMPOS primera=${firstMs}ms completa=${System.currentTimeMillis() - start}ms")
        check(first.topSongs == page.topSongs && first.sections.map { it.title } == page.sections.map { it.title })
        check(page.sections.sumOf { it.items.size } > first.sections.sumOf { it.items.size })
        println("PAGE ${page.name} | ${page.subtitle} | ${page.photoUrl} | top=${page.topSongs.map { it.title }} | ${page.topPlaylistId}")
        page.sections.forEach { println("SECTION ${it.title}: ${it.items.size} songs=${it.isSongList}") }
        println("RELATED ${page.related.map { it.name }}")
        check(page.topSongs.size >= 3 && page.sections.size >= 2 && page.related.isNotEmpty())
        val song = yt.search("zion more jory boy ken-y").first()
        println("ARTISTS-OF ${song.title}: ${yt.artistsOf(song.videoId)}")
        check(yt.artistsOf(song.videoId).isNotEmpty())
        println("SONG ${yt.song(song.videoId)}")
        println("INFO ${yt.collectionInfo(page.topPlaylistId!!)}")
        val album = yt.searchAlbums("bad bunny").first()
        val info = yt.collectionInfo(album.playlistId)
        println("ALBUM-INFO $info")
        check(info?.title == album.title) { "esperaba ${album.title}" }
        println("SUGGEST ${yt.suggestions("bad bu")}")
        check(yt.suggestions("bad bu").isNotEmpty())
        yt.close()
    }
}
