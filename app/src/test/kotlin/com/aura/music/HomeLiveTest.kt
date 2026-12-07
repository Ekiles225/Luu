package com.aura.music

import com.aura.music.data.HomeItem
import com.aura.music.data.YouTubeMusic
import kotlinx.coroutines.runBlocking
import org.junit.Test

/** Prueba real del inicio (necesita red): ./gradlew :app:testDebugUnitTest --tests com.aura.music.HomeLiveTest -i */
class HomeLiveTest {
    @Test
    fun homeAndCollection() = runBlocking {
        val yt = YouTubeMusic()
        var page = yt.home()
        val sections = page.sections.toMutableList()
        repeat(2) { page.continuation?.let { page = yt.home(it); sections += page.sections } }
        sections.forEach { s -> println("SECTION ${s.title} (${s.items.size}, songs=${s.isSongList}): " + s.items.take(2).joinToString { it.title }) }
        check(sections.size >= 3)
        val collection = sections.flatMap { it.items }.filterIsInstance<HomeItem.Collection>().first()
        val songs = yt.collection(collection.playlistId)
        println("COLLECTION ${collection.title}: ${songs.size} songs, first=${songs.firstOrNull()?.title}")
        check(songs.isNotEmpty())
        yt.close()
    }
}
