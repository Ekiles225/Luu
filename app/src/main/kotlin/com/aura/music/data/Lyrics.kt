package com.aura.music.data

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.http.isSuccess
import kotlinx.serialization.Serializable
import kotlin.math.abs

data class LyricLine(val timeMs: Long, val text: String)

sealed interface Lyrics {
    /** Letra con marcas de tiempo: se resalta la línea que suena. */
    data class Synced(val lines: List<LyricLine>) : Lyrics {
        /** Índice de la línea que suena en [positionMs], o -1 antes de la primera. */
        fun indexAt(positionMs: Long): Int {
            var lo = 0
            var hi = lines.lastIndex
            var found = -1
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                if (lines[mid].timeMs <= positionMs) { found = mid; lo = mid + 1 } else hi = mid - 1
            }
            return found
        }
    }

    /** Letra sin tiempos (solo texto). */
    data class Plain(val text: String) : Lyrics
    data object Instrumental : Lyrics
    data object NotFound : Lyrics

    companion object {
        private val TAG = Regex("""\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?]""")

        /** Interpreta el formato LRC: `[mm:ss.xx] texto`. Una línea puede tener varias marcas. */
        fun parseLrc(lrc: String): List<LyricLine> = lrc.lineSequence().flatMap { raw ->
            val tags = TAG.findAll(raw).toList()
            if (tags.isEmpty()) return@flatMap emptySequence()
            val text = raw.substring(tags.last().range.last + 1).trim()
            tags.asSequence().map { m ->
                val (min, sec, frac) = m.destructured
                val ms = when (frac.length) { 0 -> 0L; 1 -> frac.toLong() * 100; 2 -> frac.toLong() * 10; else -> frac.toLong() }
                LyricLine(min.toLong() * 60_000 + sec.toLong() * 1000 + ms, text)
            }
        }.sortedBy { it.timeMs }.toList()
    }
}

/**
 * Letras de LRCLIB (lrclib.net), una base de datos libre de letras sincronizadas. Solo se envían
 * el título, el artista y la duración de la canción.
 */
class LyricsProvider(private val http: HttpClient) {
    @Serializable
    private data class Track(
        val trackName: String = "",
        val artistName: String = "",
        val duration: Double = 0.0,
        val instrumental: Boolean = false,
        val plainLyrics: String? = null,
        val syncedLyrics: String? = null,
    )

    private val cache = object : LinkedHashMap<String, Lyrics>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Lyrics>) = size > 50
    }

    suspend fun get(song: Song, durationMs: Long): Lyrics {
        synchronized(cache) { cache[song.videoId] }?.let { return it }
        val duration = durationMs.takeIf { it > 0 } ?: song.durationText?.let(::parseDuration)
        val title = cleanTitle(song.title)
        val artist = song.artist.split(",", "&", " y ", " x ", " feat", " ft.").first().trim()

        val candidates = search(title, artist).ifEmpty { search(title, null) }
        // La mejor: la de duración más parecida (±10 s), prefiriendo las sincronizadas.
        val fitting = candidates.filter { duration == null || abs(it.duration * 1000 - duration) <= 10_000 }
        val best = fitting.sortedWith(
            compareBy<Track> { it.syncedLyrics.isNullOrBlank() }
                .thenBy { if (duration == null) 0.0 else abs(it.duration * 1000 - duration) },
        ).firstOrNull()

        val result = when {
            best == null -> Lyrics.NotFound
            !best.syncedLyrics.isNullOrBlank() -> Lyrics.parseLrc(best.syncedLyrics).let {
                if (it.isEmpty()) Lyrics.NotFound else Lyrics.Synced(it)
            }
            !best.plainLyrics.isNullOrBlank() -> Lyrics.Plain(best.plainLyrics.trim())
            best.instrumental -> Lyrics.Instrumental
            else -> Lyrics.NotFound
        }
        synchronized(cache) { cache[song.videoId] = result }
        return result
    }

    private suspend fun search(title: String, artist: String?): List<Track> {
        val response = http.get("https://lrclib.net/api/search") {
            header("User-Agent", "Luu/0.1 (Android music player)")
            parameter("track_name", title)
            if (!artist.isNullOrBlank()) parameter("artist_name", artist)
        }
        return if (response.status.isSuccess()) response.body() else emptyList()
    }

    private companion object {
        // "(Official Video)", "[Lyric Video]", "(Vídeo Oficial)", "- Remastered 2011", "(feat. X)"…
        val DECORATIONS = Regex(
            """\s*[(\[][^)\]]*(official|oficial|video|vídeo|lyric|letra|audio|visualizer|remaster|feat|ft\.|prod)[^)\]]*[)\]]""",
            RegexOption.IGNORE_CASE,
        )
        val TRAILING = Regex("""\s+-\s+.*(remaster|version|versión|live|en vivo).*$""", RegexOption.IGNORE_CASE)

        fun cleanTitle(title: String) = title.replace(DECORATIONS, "").replace(TRAILING, "").trim().ifEmpty { title }

        fun parseDuration(text: String): Long? = text.split(":").mapNotNull { it.toLongOrNull() }
            .takeIf { it.size in 2..3 }?.fold(0L) { acc, n -> acc * 60 + n }?.times(1000)
    }
}
