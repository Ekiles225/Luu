package com.aura.music.data.library

import android.content.Context
import androidx.room3.AutoMigration
import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.room3.Transaction
import androidx.room3.Upsert
import androidx.sqlite.driver.AndroidSQLiteDriver
import com.aura.music.data.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow

/** Datos de cada canción guardada, para mostrarla sin volver a preguntar a YouTube. */
@Entity(tableName = "songs")
data class SongEntity(
    @PrimaryKey val videoId: String,
    val title: String,
    val artist: String,
    val thumbnailUrl: String?,
    val durationText: String?,
) {
    fun toSong() = Song(videoId, title, artist, thumbnailUrl, durationText)

    companion object {
        fun from(song: Song) = SongEntity(song.videoId, song.title, song.artist, song.thumbnailUrl, song.durationText)
    }
}

@Entity(
    tableName = "favorites",
    foreignKeys = [ForeignKey(SongEntity::class, ["videoId"], ["videoId"], onDelete = ForeignKey.CASCADE)],
)
data class FavoriteEntity(
    @PrimaryKey val videoId: String,
    val addedAt: Long,
)

@Entity(
    tableName = "history",
    foreignKeys = [ForeignKey(SongEntity::class, ["videoId"], ["videoId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("videoId"), Index("playedAt")],
)
data class HistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val videoId: String,
    val playedAt: Long,
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long,
)

@Entity(
    tableName = "playlist_songs",
    primaryKeys = ["playlistId", "videoId"],
    foreignKeys = [
        ForeignKey(PlaylistEntity::class, ["id"], ["playlistId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(SongEntity::class, ["videoId"], ["videoId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("videoId")],
)
data class PlaylistSongEntity(
    val playlistId: Long,
    val videoId: String,
    val position: Int,
    val addedAt: Long,
)

/** Cuántas veces se saltó una canción y cuántas se escuchó (casi) entera. Alimenta las recomendaciones. */
@Entity(tableName = "listen_stats")
data class ListenStatsEntity(
    @PrimaryKey val videoId: String,
    val skips: Int = 0,
    val completions: Int = 0,
)

/** Todo lo que sabemos de cómo escuchas una canción, para puntuarla. */
data class SongSignal(
    val videoId: String,
    val title: String,
    val artist: String,
    val thumbnailUrl: String?,
    val durationText: String?,
    val plays: Int,
    val lastPlayed: Long?,
    val skips: Int,
    val completions: Int,
    val favorite: Boolean,
) {
    fun toSong() = Song(videoId, title, artist, thumbnailUrl, durationText)
}

/** Fila de la lista de playlists: nombre, cuántas canciones tiene y la portada de la primera. */
data class PlaylistSummary(
    val id: Long,
    val name: String,
    @ColumnInfo(name = "songCount") val songCount: Int,
    val thumbnailUrl: String?,
)

@Dao
interface LibraryDao {
    @Upsert
    suspend fun upsertSong(song: SongEntity)

    // --- Favoritos ---

    @Query("SELECT s.* FROM songs s JOIN favorites f ON f.videoId = s.videoId ORDER BY f.addedAt DESC")
    fun favorites(): Flow<List<SongEntity>>

    @Query("SELECT videoId FROM favorites")
    fun favoriteIds(): Flow<List<String>>

    @Query("SELECT EXISTS(SELECT 1 FROM favorites WHERE videoId = :videoId)")
    suspend fun isFavorite(videoId: String): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addFavorite(favorite: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE videoId = :videoId")
    suspend fun removeFavorite(videoId: String)

    @Transaction
    suspend fun toggleFavorite(song: SongEntity, now: Long): Boolean {
        upsertSong(song)
        return if (isFavorite(song.videoId)) {
            removeFavorite(song.videoId)
            false
        } else {
            addFavorite(FavoriteEntity(song.videoId, now))
            true
        }
    }

    // --- Historial ---

    /** Canciones escuchadas, sin repetir, de la más reciente a la más antigua. */
    @Query(
        """
        SELECT s.* FROM songs s
        JOIN (SELECT videoId, MAX(playedAt) AS lastPlayed FROM history GROUP BY videoId) h ON h.videoId = s.videoId
        ORDER BY h.lastPlayed DESC LIMIT :limit
        """,
    )
    fun recent(limit: Int): Flow<List<SongEntity>>

    @Query("SELECT * FROM history ORDER BY playedAt DESC LIMIT 1")
    suspend fun lastPlay(): HistoryEntity?

    @Insert
    suspend fun insertPlay(entry: HistoryEntity)

    @Transaction
    suspend fun recordPlay(song: SongEntity, now: Long) {
        upsertSong(song)
        // Si la misma canción ya estaba registrada hace poco (p. ej. tras reabrir la app) no la repetimos.
        val last = lastPlay()
        if (last != null && last.videoId == song.videoId && now - last.playedAt < REPEAT_WINDOW_MS) return
        insertPlay(HistoryEntity(videoId = song.videoId, playedAt = now))
    }

    @Query("DELETE FROM history")
    suspend fun clearHistory()

    // --- Señales para recomendaciones ---

    @Query(
        """
        SELECT s.videoId, s.title, s.artist, s.thumbnailUrl, s.durationText,
            (SELECT COUNT(*) FROM history h WHERE h.videoId = s.videoId) AS plays,
            (SELECT MAX(h.playedAt) FROM history h WHERE h.videoId = s.videoId) AS lastPlayed,
            COALESCE(st.skips, 0) AS skips,
            COALESCE(st.completions, 0) AS completions,
            EXISTS(SELECT 1 FROM favorites f WHERE f.videoId = s.videoId) AS favorite
        FROM songs s LEFT JOIN listen_stats st ON st.videoId = s.videoId
        """,
    )
    suspend fun signals(): List<SongSignal>

    @Query("INSERT OR IGNORE INTO listen_stats (videoId, skips, completions) VALUES (:videoId, 0, 0)")
    suspend fun ensureStats(videoId: String)

    @Query("UPDATE listen_stats SET skips = skips + 1 WHERE videoId = :videoId")
    suspend fun addSkip(videoId: String)

    @Query("UPDATE listen_stats SET completions = completions + 1 WHERE videoId = :videoId")
    suspend fun addCompletion(videoId: String)

    @Transaction
    suspend fun recordListen(song: SongEntity, skipped: Boolean) {
        upsertSong(song)
        ensureStats(song.videoId)
        if (skipped) addSkip(song.videoId) else addCompletion(song.videoId)
    }

    // --- Playlists ---

    @Query(
        """
        SELECT p.id, p.name,
            (SELECT COUNT(*) FROM playlist_songs x WHERE x.playlistId = p.id) AS songCount,
            (SELECT s.thumbnailUrl FROM playlist_songs x JOIN songs s ON s.videoId = x.videoId
                WHERE x.playlistId = p.id ORDER BY x.position LIMIT 1) AS thumbnailUrl
        FROM playlists p ORDER BY p.createdAt DESC
        """,
    )
    fun playlists(): Flow<List<PlaylistSummary>>

    @Query("SELECT * FROM playlists WHERE id = :id")
    fun playlist(id: Long): Flow<PlaylistEntity?>

    @Query(
        "SELECT s.* FROM songs s JOIN playlist_songs x ON x.videoId = s.videoId WHERE x.playlistId = :id ORDER BY x.position",
    )
    fun playlistSongs(id: Long): Flow<List<SongEntity>>

    @Insert
    suspend fun insertPlaylist(playlist: PlaylistEntity): Long

    @Query("UPDATE playlists SET name = :name WHERE id = :id")
    suspend fun renamePlaylist(id: Long, name: String)

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun deletePlaylist(id: Long)

    @Query("SELECT COALESCE(MAX(position) + 1, 0) FROM playlist_songs WHERE playlistId = :playlistId")
    suspend fun nextPosition(playlistId: Long): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPlaylistSong(entry: PlaylistSongEntity): Long

    /** Añade al final; devuelve false si la canción ya estaba en la playlist. */
    @Transaction
    suspend fun addToPlaylist(playlistId: Long, song: SongEntity, now: Long): Boolean {
        upsertSong(song)
        return insertPlaylistSong(PlaylistSongEntity(playlistId, song.videoId, nextPosition(playlistId), now)) != -1L
    }

    @Query("DELETE FROM playlist_songs WHERE playlistId = :playlistId AND videoId = :videoId")
    suspend fun removeFromPlaylist(playlistId: Long, videoId: String)

    private companion object {
        const val REPEAT_WINDOW_MS = 30L * 60 * 1000
    }
}

@Database(
    entities = [
        SongEntity::class, FavoriteEntity::class, HistoryEntity::class, PlaylistEntity::class,
        PlaylistSongEntity::class, ListenStatsEntity::class,
    ],
    version = 2,
    autoMigrations = [AutoMigration(from = 1, to = 2)],
)
abstract class LibraryDatabase : RoomDatabase() {
    abstract fun dao(): LibraryDao

    companion object {
        fun create(context: Context): LibraryDatabase =
            Room.databaseBuilder<LibraryDatabase>(context, context.getDatabasePath("library.db").absolutePath)
                .setDriver(AndroidSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .build()
    }
}
