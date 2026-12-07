package com.aura.music.data.library

import com.aura.music.data.Song
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Biblioteca local: favoritos, historial y playlists. Todo vive en el teléfono. */
class Library(db: LibraryDatabase) {
    private val dao = db.dao()
    private fun now() = System.currentTimeMillis()

    val favorites: Flow<List<Song>> = dao.favorites().map { it.map(SongEntity::toSong) }
    val favoriteIds: Flow<Set<String>> = dao.favoriteIds().map { it.toSet() }
    val recent: Flow<List<Song>> = dao.recent(RECENT_LIMIT).map { it.map(SongEntity::toSong) }
    val playlists: Flow<List<PlaylistSummary>> = dao.playlists()

    fun playlist(id: Long): Flow<PlaylistEntity?> = dao.playlist(id)
    fun playlistSongs(id: Long): Flow<List<Song>> = dao.playlistSongs(id).map { it.map(SongEntity::toSong) }

    /** Devuelve true si la canción quedó en favoritos. */
    suspend fun toggleFavorite(song: Song): Boolean = dao.toggleFavorite(SongEntity.from(song), now())
    suspend fun recordPlay(song: Song) = dao.recordPlay(SongEntity.from(song), now())
    suspend fun clearHistory() = dao.clearHistory()

    /** [skipped]: la pasaste antes de tiempo; si no, la escuchaste (casi) entera. */
    suspend fun recordListen(song: Song, skipped: Boolean) = dao.recordListen(SongEntity.from(song), skipped)
    suspend fun signals(): List<SongSignal> = dao.signals()

    suspend fun createPlaylist(name: String): Long = dao.insertPlaylist(PlaylistEntity(name = name.trim(), createdAt = now()))
    suspend fun renamePlaylist(id: Long, name: String) = dao.renamePlaylist(id, name.trim())
    suspend fun deletePlaylist(id: Long) = dao.deletePlaylist(id)
    suspend fun addToPlaylist(playlistId: Long, song: Song): Boolean = dao.addToPlaylist(playlistId, SongEntity.from(song), now())
    suspend fun removeFromPlaylist(playlistId: Long, videoId: String) = dao.removeFromPlaylist(playlistId, videoId)

    private companion object {
        const val RECENT_LIMIT = 100
    }
}
