package com.aura.music

import com.aura.music.data.Recommender
import com.aura.music.data.Song
import com.aura.music.data.library.SongSignal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecommenderTest {
    private val day = 86_400_000L
    private val now = 100 * day

    private fun song(id: String, artist: String) = Song(id, "T$id", artist, null, null)
    private fun signal(id: String, plays: Int = 1, daysAgo: Long = 0, skips: Int = 0, completions: Int = 0, fav: Boolean = false) =
        SongSignal(id, "T$id", "A", null, null, plays, now - daysAgo * day, skips, completions, fav)

    @Test fun recentFavoritesBeatOldPlays() {
        val recentFav = Recommender.affinity(signal("a", plays = 2, fav = true), now)
        val old = Recommender.affinity(signal("b", plays = 2, daysAgo = 60), now)
        assertTrue(recentFav > old)
    }

    @Test fun oftenSkippedIsDisliked() {
        assertTrue(Recommender.isDisliked(signal("a", skips = 3, completions = 1)))
        assertFalse(Recommender.isDisliked(signal("b", skips = 2, completions = 5)))
        assertEquals(0.0, Recommender.affinity(signal("c", plays = 5, skips = 4), now), 0.0)
    }

    @Test fun songsInSeveralRadiosRankFirstAndSeedsAreExcluded() {
        val r1 = listOf(song("seed1", "X"), song("common", "C"), song("only1", "D"))
        val r2 = listOf(song("seed2", "Y"), song("only2", "E"), song("common", "C"), song("seed1", "X"))
        val out = Recommender.rank(listOf(r1 to 1.0, r2 to 1.0), emptyMap(), setOf("seed1", "seed2"), now, 10)
        assertEquals("common", out.first().videoId)
        assertFalse(out.any { it.videoId.startsWith("seed") })
    }

    @Test fun dislikedCandidatesAreDropped() {
        val radio = listOf(song("seed", "X"), song("bad", "B"), song("good", "G"))
        val signals = mapOf("bad" to signal("bad", skips = 3))
        val out = Recommender.rank(listOf(radio to 1.0), signals, setOf("seed"), now, 10)
        assertEquals(listOf("good"), out.map { it.videoId })
    }

    @Test fun diversifyAvoidsSameArtistInARowAndCaps() {
        val songs = listOf(song("1", "A"), song("2", "A"), song("3", "A"), song("4", "B"), song("5", "C"))
        val out = Recommender.diversify(songs, maxPerArtist = 2, limit = 10)
        assertEquals(4, out.size)
        out.zipWithNext().forEach { (x, y) -> assertTrue(x.artist != y.artist) }
    }
}
