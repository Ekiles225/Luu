package com.aura.music.player

import kotlinx.coroutines.CompletableDeferred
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
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
)

/** La cola tal como sonará: [songs] en orden y el índice de la que suena. */
data class QueueState(val songs: List<Song> = emptyList(), val currentIndex: Int = -1)

/**
 * Puente entre la UI y [PlaybackService]: la UI nunca toca ExoPlayer directamente,
 * habla con el servicio a través de un MediaController (igual que la notificación o Android Auto).
 */
class PlayerConnection(context: Context, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()
    private val _position = MutableStateFlow(PlaybackPosition())
    val position: StateFlow<PlaybackPosition> = _position.asStateFlow()

    private val _queue = MutableStateFlow(QueueState())
    val queue: StateFlow<QueueState> = _queue.asStateFlow()

    private var controller: MediaController? = null
    private val connected = CompletableDeferred<Unit>()

    /** Espera a que el reproductor esté listo (al abrir la app desde un enlace aún no lo está). */
    suspend fun awaitReady() = connected.await()

    /**
     * Aleatorio "a mano": al activarlo se barajan las canciones que faltan (la actual sigue
     * sonando) y se guarda el orden original para devolverlo al desactivarlo. Así la cola que se
     * ve es exactamente la que sonará, y "reproducir a continuación" funciona también en aleatorio.
     */
    private var shuffleOn = false
    private var originalOrder: MutableList<String> = mutableListOf()

    init {
        scope.launch {
            val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
            val c = MediaController.Builder(context, token).buildAsync().await()
            controller = c
            connected.complete(Unit)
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
            shuffle = shuffleOn,
            repeatMode = p.repeatMode,
        )
        syncQueue(p)
    }

    private fun syncQueue(p: Player) {
        val ids = (0 until p.mediaItemCount).map { p.getMediaItemAt(it) }
        val current = _queue.value
        val index = p.currentMediaItemIndex
        if (index == current.currentIndex && ids.size == current.songs.size &&
            ids.indices.all { ids[it].mediaId == current.songs[it].videoId }
        ) return
        _queue.value = QueueState(ids.map(Song::fromMediaItem), if (ids.isEmpty()) -1 else index)
    }

    /** [original]: si [songs] ya viene barajada, el orden normal (para quitar el aleatorio). */
    fun playQueue(songs: List<Song>, startIndex: Int = 0, original: List<Song>? = null) {
        val c = controller ?: return
        shuffleOn = original != null
        originalOrder = (original ?: songs).mapTo(mutableListOf()) { it.videoId }
        c.setMediaItems(songs.map(Song::toMediaItem), startIndex, 0L)
        c.prepare()
        c.play()
    }

    /** Añade canciones al final sin interrumpir lo que suena (p. ej. la radio cuando llega). */
    fun append(songs: List<Song>) {
        val c = controller ?: return
        val existing = (0 until c.mediaItemCount).map { c.getMediaItemAt(it).mediaId }.toSet()
        val fresh = songs.filterNot { it.videoId in existing }
        originalOrder.addAll(fresh.map { it.videoId })
        c.addMediaItems(fresh.map(Song::toMediaItem))
    }

    /** Pone la canción justo después de la actual (si ya estaba en la cola, la mueve ahí). */
    fun playNext(song: Song): Boolean {
        val c = controller ?: return false
        if (c.mediaItemCount == 0) return false
        val target = c.currentMediaItemIndex + 1
        val existing = (0 until c.mediaItemCount).firstOrNull { c.getMediaItemAt(it).mediaId == song.videoId }
        when {
            existing == c.currentMediaItemIndex -> return true
            existing != null -> c.moveMediaItem(existing, if (existing < target) target - 1 else target)
            else -> c.addMediaItem(target, song.toMediaItem())
        }
        val currentId = c.currentMediaItem?.mediaId
        originalOrder.remove(song.videoId)
        val at = originalOrder.indexOf(currentId)
        originalOrder.add(if (at >= 0) at + 1 else 0, song.videoId)
        return true
    }

    /** Añade al final de la cola (si no estaba ya). */
    fun addToQueue(song: Song): Boolean {
        val c = controller ?: return false
        if (c.mediaItemCount == 0) return false
        if ((0 until c.mediaItemCount).any { c.getMediaItemAt(it).mediaId == song.videoId }) return true
        originalOrder.add(song.videoId)
        c.addMediaItem(song.toMediaItem())
        return true
    }

    fun skipTo(index: Int) = controller?.run {
        if (index !in 0 until mediaItemCount) return@run
        seekToDefaultPosition(index)
        if (playerError != null) prepare()
        play()
    }

    fun moveItem(from: Int, to: Int) = controller?.run {
        if (from == to || from !in 0 until mediaItemCount || to !in 0 until mediaItemCount) return@run
        moveMediaItem(from, to)
        // Mover a mano fija ese orden también para cuando se quite el aleatorio.
        if (!shuffleOn) originalOrder = (0 until mediaItemCount).mapTo(mutableListOf()) { getMediaItemAt(it).mediaId }
    }

    fun removeItem(index: Int) = controller?.run {
        if (index !in 0 until mediaItemCount || index == currentMediaItemIndex) return@run
        originalOrder.remove(getMediaItemAt(index).mediaId)
        removeMediaItem(index)
    }

    fun toggleShuffle() {
        val c = controller ?: return
        val current = c.currentMediaItemIndex
        val count = c.mediaItemCount
        if (count == 0) return
        val upcoming = (current + 1 until count).map { c.getMediaItemAt(it) }
        if (!shuffleOn) {
            shuffleOn = true
            if (upcoming.size > 1) c.replaceMediaItems(current + 1, count, upcoming.shuffled())
        } else {
            shuffleOn = false
            val rank = originalOrder.withIndex().associate { (i, id) -> id to i }
            val sorted = upcoming.sortedBy { rank[it.mediaId] ?: Int.MAX_VALUE }
            if (sorted.size > 1) c.replaceMediaItems(current + 1, count, sorted)
        }
        sync(c)
    }

    /** No repetir → repetir la cola → repetir la canción. */
    fun cycleRepeat() = controller?.run {
        repeatMode = when (repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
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
