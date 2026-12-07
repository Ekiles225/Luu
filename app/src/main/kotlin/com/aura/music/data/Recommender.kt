package com.aura.music.data

import com.aura.music.data.library.Library
import com.aura.music.data.library.SongSignal
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.math.exp
import kotlin.math.ln
import kotlin.random.Random

/**
 * Recomendaciones propias de Luu, a partir de lo que escuchas en este teléfono.
 *
 * 1. Afinidad: cada canción escuchada recibe una puntuación según cuántas veces la has puesto,
 *    cuán reciente fue, si es favorita y cuántas veces la saltaste.
 * 2. Semillas: se eligen varias canciones con mucha afinidad (con algo de azar para que el mix
 *    cambie) y se pide a YouTube la "radio" de cada una.
 * 3. Candidatas: una canción que aparece en varias radios, y alto en ellas, sube. Las que saltas
 *    a menudo se descartan; las que escuchaste hace poco bajan, para no repetir lo de siempre.
 * 4. Variedad: como mucho dos canciones por artista, y nunca dos seguidas del mismo.
 */
class Recommender(
    private val youtube: YouTubeMusic,
    private val library: Library,
    private val random: Random = Random.Default,
) {
    suspend fun forYou(size: Int = 20): List<Song> {
        val signals = library.signals()
        val now = System.currentTimeMillis()
        val ranked = signals.map { it to affinity(it, now) }.filter { it.second > 0 }.sortedByDescending { it.second }
        if (ranked.size < MIN_HISTORY) return emptyList()

        val seeds = pickSeeds(ranked, SEEDS)
        val radios = coroutineScope {
            seeds.map { (signal, weight) ->
                async { runCatching { youtube.radio(signal.videoId) }.getOrDefault(emptyList()) to weight }
            }.awaitAll()
        }
        return rank(radios, signals.associateBy { it.videoId }, seeds.map { it.first.videoId }.toSet(), now, size)
    }

    /** Aplica los mismos filtros a una radio normal: quita lo que sueles saltar y reparte artistas. */
    suspend fun refineQueue(songs: List<Song>): List<Song> {
        val signals = library.signals().associateBy { it.videoId }
        val kept = songs.filterNot { signals[it.videoId]?.let(::isDisliked) == true }
        return diversify(kept, maxPerArtist = Int.MAX_VALUE, limit = kept.size)
    }

    companion object {
        const val MIN_HISTORY = 3
        const val SEEDS = 4

        /** Días que tarda en reducirse a la mitad el peso de una escucha. */
        private const val HALF_LIFE_DAYS = 14.0
        private const val DAY_MS = 86_400_000.0

        fun affinity(s: SongSignal, now: Long): Double {
            if (isDisliked(s)) return 0.0
            val days = ((now - (s.lastPlayed ?: now)) / DAY_MS).coerceAtLeast(0.0)
            val recency = exp(-ln(2.0) * days / HALF_LIFE_DAYS)
            val base = ln(1.0 + s.plays) + (if (s.favorite) 1.5 else 0.0) + 0.3 * s.completions
            return (base * (0.35 + 0.65 * recency) - 0.6 * s.skips).coerceAtLeast(0.0)
        }

        /** Saltada al menos dos veces y casi nunca escuchada entera: no la queremos de vuelta. */
        fun isDisliked(s: SongSignal) = s.skips >= 2 && s.skips > s.completions * 2

        /** Elige semillas al azar, con más probabilidad cuanto mayor es la afinidad. */
        fun pickSeeds(ranked: List<Pair<SongSignal, Double>>, count: Int, random: Random = Random.Default): List<Pair<SongSignal, Double>> {
            val pool = ranked.take(30).toMutableList()
            val out = mutableListOf<Pair<SongSignal, Double>>()
            while (out.size < count && pool.isNotEmpty()) {
                val total = pool.sumOf { it.second }
                var r = random.nextDouble() * total
                val idx = pool.indexOfFirst { r -= it.second; r <= 0 }.takeIf { it >= 0 } ?: pool.lastIndex
                out += pool.removeAt(idx)
            }
            return out
        }

        fun rank(
            radios: List<Pair<List<Song>, Double>>,
            signals: Map<String, SongSignal>,
            seedIds: Set<String>,
            now: Long,
            size: Int,
        ): List<Song> {
            val scores = HashMap<String, Double>()
            val songs = HashMap<String, Song>()
            for ((radio, weight) in radios) {
                // La primera de una radio es la propia semilla: se salta.
                radio.drop(1).forEachIndexed { rank, song ->
                    songs.putIfAbsent(song.videoId, song)
                    scores[song.videoId] = (scores[song.videoId] ?: 0.0) + weight / (1.0 + rank / 8.0)
                }
            }
            val scored = scores.mapNotNull { (id, raw) ->
                if (id in seedIds) return@mapNotNull null
                val s = signals[id]
                var score = raw
                if (s != null) {
                    if (isDisliked(s)) return@mapNotNull null
                    val days = ((now - (s.lastPlayed ?: 0)) / DAY_MS)
                    if (days < 2) score *= 0.25 // la escuchaste hace nada
                    else if (s.plays > 0) score *= 0.7 // ya la conoces: preferimos descubrir
                    score -= 0.3 * s.skips
                }
                songs.getValue(id) to score
            }.sortedByDescending { it.second }.map { it.first }
            return diversify(scored, maxPerArtist = 2, limit = size)
        }

        /** Reordena para no repetir artista seguido y limita canciones por artista. */
        fun diversify(songs: List<Song>, maxPerArtist: Int, limit: Int): List<Song> {
            val perArtist = HashMap<String, Int>()
            val pending = songs.toMutableList()
            val out = mutableListOf<Song>()
            while (out.size < limit && pending.isNotEmpty()) {
                val last = out.lastOrNull()?.let { artistKey(it) }
                val idx = pending.indexOfFirst { artistKey(it) != last && (perArtist[artistKey(it)] ?: 0) < maxPerArtist }
                    .takeIf { it >= 0 }
                    ?: pending.indexOfFirst { (perArtist[artistKey(it)] ?: 0) < maxPerArtist }.takeIf { it >= 0 }
                    ?: break
                val song = pending.removeAt(idx)
                perArtist.merge(artistKey(song), 1, Int::plus)
                out += song
            }
            return out
        }

        private fun artistKey(s: Song) = s.artist.split(",", "&", " y ", " x ", " feat").first().trim().lowercase()
    }
}
