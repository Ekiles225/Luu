package com.aura.music.data

/** Un artista de YouTube Music: [id] es el de su página (UC…). */
data class ArtistRef(val id: String, val name: String, val subtitle: String = "", val thumbnailUrl: String? = null)

/** Página de un artista: lo más escuchado, sus discos y artistas parecidos. */
data class ArtistPage(
    val name: String,
    val subtitle: String,
    val photoUrl: String?,
    val topSongs: List<Song>,
    /** Lista completa de sus canciones más escuchadas (arriba solo vienen cinco). */
    val topPlaylistId: String?,
    val sections: List<HomeSection>,
    val related: List<ArtistRef>,
    /** Filas de [sections] recortadas a diez y dónde pedir el resto (browseId y params). */
    val more: Map<Int, Pair<String, String?>> = emptyMap(),
)
