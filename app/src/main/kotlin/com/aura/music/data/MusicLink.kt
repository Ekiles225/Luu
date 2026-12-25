package com.aura.music.data

import java.net.URI
import java.net.URLDecoder

/** Enlace de YouTube o YouTube Music que Luu sabe abrir, y los que Luu comparte. */
sealed interface MusicLink {
    data class SongLink(val videoId: String) : MusicLink
    data class PlaylistLink(val playlistId: String) : MusicLink
    data class ArtistLink(val artistId: String) : MusicLink

    companion object {
        private val URL = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)
        private val VIDEO = Regex("""[\w-]{11}""")
        private val LIST = Regex("""[\w-]{10,64}""")
        private val CHANNEL = Regex("""UC[\w-]{22}""")
        private val HOSTS = setOf("music.youtube.com", "www.youtube.com", "youtube.com", "m.youtube.com")

        /** Busca el primer enlace reconocible en un texto (lo que se comparte suele traer más cosas). */
        fun parse(text: String): MusicLink? = URL.findAll(text).firstNotNullOfOrNull { parseUrl(it.value) }

        private fun parseUrl(url: String): MusicLink? {
            val uri = runCatching { URI(url.trimEnd('.', ',', ')', '"', '»')) }.getOrNull() ?: return null
            val path = uri.path.orEmpty().trim('/').split('/')
            val query = uri.rawQuery.orEmpty().split('&').mapNotNull { part ->
                val (k, v) = part.split('=', limit = 2).takeIf { it.size == 2 } ?: return@mapNotNull null
                k to runCatching { URLDecoder.decode(v, "UTF-8") }.getOrDefault("")
            }.toMap()
            fun song(id: String?) = id?.takeIf(VIDEO::matches)?.let(::SongLink)
            return when (uri.host?.lowercase()) {
                "youtu.be" -> song(path.firstOrNull())
                in HOSTS -> when (path.firstOrNull()) {
                    "watch" -> song(query["v"])
                    "playlist" -> query["list"]?.takeIf(LIST::matches)?.let(::PlaylistLink)
                    "channel" -> path.getOrNull(1)?.takeIf(CHANNEL::matches)?.let(::ArtistLink)
                    else -> null
                }
                else -> null
            }
        }

        fun of(song: Song) = "https://music.youtube.com/watch?v=${song.videoId}"
        fun ofPlaylist(playlistId: String) = "https://music.youtube.com/playlist?list=$playlistId"
        fun ofArtist(id: String) = "https://music.youtube.com/channel/$id"
    }
}
