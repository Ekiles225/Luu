package com.aura.music.data

/** Algo que se puede tocar en el inicio: una canción o una colección (playlist, álbum, mix). */
sealed interface HomeItem {
    val key: String
    val title: String
    val subtitle: String
    val thumbnailUrl: String?

    data class SongItem(val song: Song) : HomeItem {
        override val key get() = "s:" + song.videoId
        override val title get() = song.title
        override val subtitle get() = song.artist
        override val thumbnailUrl get() = song.thumbnailUrl
    }

    /** [playlistId] es la cola que reproduce YouTube Music al tocar "play" sobre la tarjeta. */
    data class Collection(
        val playlistId: String,
        override val title: String,
        override val subtitle: String,
        override val thumbnailUrl: String?,
    ) : HomeItem {
        override val key get() = "c:$playlistId"
    }
}

data class HomeSection(
    val title: String,
    val items: List<HomeItem>,
) {
    /** Las secciones de solo canciones se muestran como lista en columnas, el resto como tarjetas. */
    val isSongList: Boolean get() = items.all { it is HomeItem.SongItem }
}

data class HomePage(val sections: List<HomeSection>, val continuation: String?)
