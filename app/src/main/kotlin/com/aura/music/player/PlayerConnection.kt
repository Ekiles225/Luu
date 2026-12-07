package com.aura.music.player

import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.aura.music.data.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Posición de reproducción, aparte del resto del estado: cambia cada medio segundo y solo la
 * necesitan la barra de progreso y la letra. Así el resto de la interfaz no se redibuja por ella.
 */
data class PlaybackPosition(
    val ms: Long = 0,
    /** Momento (SystemClock.elapsedRealtime) en que se leyó [ms]; sirve para interpolar. */
    val at: Long = 0,
)

data class PlayerUiState(
    val song: Song? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val durationMs: Long = 0,
    val hasNext: Boolean = false,
    val hasError: Boolean = false,
)

/**
 * Puente entre la UI y [PlaybackService]: la UI nunca toca ExoPlayer directamente,
 * habla con el servicio a través de un MediaController (igual que la notificación o Android Auto).
 */
class PlayerConnection(context: Context, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()
    private val _position = MutableStateFlow(PlaybackPosition())
    val position: StateFlow<PlaybackPosition> = _position.asStateFlow()

    private var controller: MediaController? = null

    init {
        scope.launch {
            val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
            val c = MediaController.Builder(context, token).buildAsync().await()
            controller = c
            c.addListener(object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) = sync(player)
                override fun onPlayerError(error: PlaybackException) = _state.update { it.copy(hasError = true) }
            })
            sync(c)
            // La posición no emite eventos: la sondeamos solo mientras suena.
            while (isActive) {
                if (c.isPlaying) updatePosition(c.currentPosition)
                delay(500)
            }
        }
    }

    private fun updatePosition(ms: Long) {
        _position.value = PlaybackPosition(ms, SystemClock.elapsedRealtime())
    }

    private fun sync(p: Player) {
        updatePosition(p.currentPosition)
        _state.value = PlayerUiState(
            song = p.currentMediaItem?.let(Song::fromMediaItem),
            isPlaying = p.isPlaying,
            isBuffering = p.playbackState == Player.STATE_BUFFERING,
            durationMs = p.duration.coerceAtLeast(0),
            hasNext = p.hasNextMediaItem(),
            hasError = p.playerError != null,
        )
    }

    fun playQueue(songs: List<Song>, startIndex: Int = 0) {
        val c = controller ?: return
        c.setMediaItems(songs.map(Song::toMediaItem), startIndex, 0L)
        c.prepare()
        c.play()
    }

    /** Añade canciones al final sin interrumpir lo que suena (p. ej. la radio cuando llega). */
    fun append(songs: List<Song>) {
        val c = controller ?: return
        val existing = (0 until c.mediaItemCount).map { c.getMediaItemAt(it).mediaId }.toSet()
        c.addMediaItems(songs.filterNot { it.videoId in existing }.map(Song::toMediaItem))
    }

    fun togglePlay() = controller?.run { if (isPlaying) pause() else { if (playerError != null) prepare(); play() } }
    fun next() = controller?.seekToNextMediaItem()
    fun previous() = controller?.seekToPrevious()
    fun seekTo(ms: Long) {
        controller?.seekTo(ms)
        updatePosition(ms)
    }

    fun release() = controller?.release()
}
