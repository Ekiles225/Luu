package com.aura.music.player

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.aura.music.AuraApp
import com.aura.music.data.Song
import com.aura.music.data.YouTubeMusic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File

/**
 * Servicio en primer plano que mantiene la música sonando con la app cerrada,
 * y expone la sesión al sistema (notificación, pantalla de bloqueo, auriculares, Android Auto).
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private lateinit var player: ExoPlayer
    private var session: MediaSession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val youtube: YouTubeMusic get() = (application as AuraApp).youtube
    private lateinit var sabrSessions: SabrSessions

    // Posición del reproductor, leída desde los hilos de carga de SABR (ExoPlayer solo se toca
    // desde el hilo principal, así que la copiamos aquí periódicamente).
    @Volatile private var currentId: String? = null
    @Volatile private var currentPositionMs = 0L
    private val handler = Handler(Looper.getMainLooper())
    private val positionTicker = object : Runnable {
        override fun run() {
            syncPosition()
            handler.postDelayed(this, 250)
        }
    }

    /** videoId para el que ya reintentamos tras un error (para no reintentar en bucle). */
    private var retriedId: String? = null

    /** Última canción apuntada en el historial (para no apuntarla dos veces seguidas). */
    private var recordedId: String? = null

    private var listenedId: String? = null
    private var listenedItem: MediaItem? = null
    private var listenedMaxMs = 0L
    private var listenedDurationMs = 0L

    override fun onCreate() {
        super.onCreate()
        // Cadena de lectura (de fuera hacia dentro):
        // 1) Caché en disco indexada por videoId: lo ya escuchado suena al instante y sin red.
        // 2) AuraDataSource: aura://song/<id> → URL directa (OkHttp) o sesión SABR, solo si falta en caché.
        sabrSessions = SabrSessions(youtube, cacheDir, positionFor = { id -> if (id == currentId) currentPositionMs else 0L })
        val network = OkHttpDataSource.Factory((application as AuraApp).okHttp)
        val aura = AuraDataSource.Factory(youtube, network, sabrSessions)
        val cached = CacheDataSource.Factory()
            .setCache(audioCache(this))
            .setUpstreamDataSourceFactory(aura)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        // 0) Antes que nada, las descargas (solo lectura): una canción descargada suena sin red.
        val downloaded = CacheDataSource.Factory()
            .setCache((application as AuraApp).downloads.cache)
            .setUpstreamDataSourceFactory(cached)
            .setCacheWriteDataSinkFactory(null)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(downloaded))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true) // pausa al desconectar auriculares
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setLoadControl(
                // Arranque rápido: empieza a sonar con 1 s de buffer en lugar de 2,5 s.
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(15_000, 60_000, 1_000, 2_000)
                    .build(),
            )
            .build()

        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                retriedId = null
                recordListen(reason)
                syncPosition()
                prefetchNext()
                if (player.isPlaying) recordPlay()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) recordPlay()
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) = syncPosition() // tras adelantar, SABR debe saber la nueva posición cuanto antes

            override fun onPlayerError(error: PlaybackException) {
                // Lo más común es que la URL o la sesión SABR hayan caducado: se descartan y se
                // reintenta una vez desde el mismo punto. Si vuelve a fallar, se salta la canción.
                val current = player.currentMediaItem ?: return
                if (retriedId != current.mediaId) {
                    retriedId = current.mediaId
                    youtube.invalidateStream(current.mediaId)
                    sabrSessions.invalidate(current.mediaId)
                    player.prepare()
                    player.play()
                } else if (player.hasNextMediaItem()) {
                    player.seekToNextMediaItem()
                    player.prepare()
                    player.play()
                }
            }
        })
        handler.post(positionTicker)

        session = MediaSession.Builder(this, player).build()
    }

    private fun syncPosition() {
        val item = player.currentMediaItem
        currentId = item?.mediaId
        currentPositionMs = player.currentPosition
        // Lo que se escuchó de la canción actual, para saber al cambiar si se saltó o se terminó.
        if (item != null) {
            if (item.mediaId != listenedId) {
                listenedId = item.mediaId
                listenedItem = item
                listenedMaxMs = 0
            }
            listenedMaxMs = maxOf(listenedMaxMs, currentPositionMs)
            if (player.duration > 0) listenedDurationMs = player.duration
        }
    }

    /**
     * Al cambiar de canción decide qué pasó con la anterior: si terminó sola o se escuchó más de
     * la mitad cuenta como "completada"; si se pasó a otra con menos de 30 s o del 40 %, "saltada".
     * Esto alimenta el recomendador (Recommender) para no volver a ofrecer lo que no te gusta.
     */
    private fun recordListen(reason: Int) {
        val item = listenedItem ?: return
        if (item.mediaId != recordedId) return // nunca llegó a sonar de verdad
        val listened = listenedMaxMs
        val duration = listenedDurationMs
        val skipped = when (reason) {
            Player.MEDIA_ITEM_TRANSITION_REASON_AUTO, Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT -> false
            Player.MEDIA_ITEM_TRANSITION_REASON_SEEK -> when {
                duration > 0 && listened >= duration / 2 -> false
                listened < 30_000 || (duration > 0 && listened < duration * 0.4) -> true
                else -> null // ni una cosa ni otra: no aporta señal
            }
            else -> null // la cola cambió entera: no dice nada de la canción
        } ?: return
        val song = Song.fromMediaItem(item)
        val library = (application as AuraApp).library
        scope.launch { runCatching { library.recordListen(song, skipped) } }
    }

    /** Apunta la canción en el historial cuando empieza a sonar de verdad (no al ponerla en cola). */
    private fun recordPlay() {
        val item = player.currentMediaItem ?: return
        if (item.mediaId == recordedId) return
        recordedId = item.mediaId
        val song = Song.fromMediaItem(item)
        val library = (application as AuraApp).library
        scope.launch { runCatching { library.recordPlay(song) } }
    }

    /** Resuelve la siguiente canción mientras suena la actual: el salto es instantáneo. */
    private fun prefetchNext() {
        val index = player.nextMediaItemIndex
        if (index == C.INDEX_UNSET) return
        val nextId = player.getMediaItemAt(index).mediaId
        scope.launch { runCatching { youtube.resolveStream(nextId) } }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(positionTicker)
        scope.cancel()
        sabrSessions.closeAll()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    companion object {
        private const val CACHE_BYTES = 512L * 1024 * 1024
        private var cache: SimpleCache? = null

        /** SimpleCache exige una única instancia por carpeta en todo el proceso. */
        @Synchronized
        fun audioCache(context: Context): SimpleCache =
            cache ?: SimpleCache(
                File(context.cacheDir, "audio"),
                LeastRecentlyUsedCacheEvictor(CACHE_BYTES),
                Downloads.databaseProvider(context),
            ).also { cache = it }
    }
}
