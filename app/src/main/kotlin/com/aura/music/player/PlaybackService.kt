package com.aura.music.player

import com.aura.music.data.ProblemLog
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.DefaultRenderersFactory
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.pow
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
    private lateinit var audioSource: AuraDataSource.Factory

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

    // Recuperación de errores: casi siempre son cortes de red o enlaces caducados, no canciones
    // rotas. Se reintenta con espera creciente y, sin conexión, se espera a que vuelva la red.
    private var errorId: String? = null
    private var errorAtMs = 0L
    private var errorRetries = 0
    private var waitingForNetwork = false
    private val retryCurrent = Runnable { if (player.playerError != null) player.prepare() }
    private val connectivity by lazy { getSystemService(ConnectivityManager::class.java) }
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) return
            handler.post {
                if (waitingForNetwork && player.playerError != null) {
                    waitingForNetwork = false
                    errorRetries = 0
                    player.prepare() // sigue desde donde se quedó, con o sin play según estaba
                }
            }
        }
    }

    /** Última canción apuntada en el historial (para no apuntarla dos veces seguidas). */
    private var recordedId: String? = null

    // Volumen: ganancia del "volumen igualado" × atenuación del temporizador (fundido final).
    private var loudnessGain = 1f
    private var sleepFade = 1f
    private var sleepJob: Job? = null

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
        audioSource = AuraDataSource.Factory(youtube, network, sabrSessions)
        val cached = CacheDataSource.Factory()
            .setCache(audioCache(this))
            .setUpstreamDataSourceFactory(audioSource)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        // 0) Antes que nada, las descargas (solo lectura): una canción descargada suena sin red.
        val downloaded = CacheDataSource.Factory()
            .setCache((application as AuraApp).downloads.cache)
            .setUpstreamDataSourceFactory(cached)
            .setCacheWriteDataSinkFactory(null)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

        // Una copia del audio pasa por BeatMeter para que el fantasmita baile; el sonido no cambia.
        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioOutputPlaybackParams: Boolean): AudioSink =
                DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams)
                    .setAudioProcessors(arrayOf(TeeAudioProcessor(BeatMeter.shared)))
                    .build()
        }
        player = ExoPlayer.Builder(this, renderers)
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
                        // Tras quedarse sin buffer espera 4 s (no 2) antes de seguir: con red floja
                    // evita el "suena-se corta-suena" constante.
                    .setBufferDurationsMs(15_000, 60_000, 1_000, 4_000)
                    .build(),
            )
            .build()

        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                ProblemLog.add("canción ${mediaItem?.mediaId} motivo=$reason")
                handler.removeCallbacks(retryCurrent)
                errorRetries = 0
                waitingForNetwork = false
                recordListen(reason)
                syncPosition()
                updateLoudness()
                prefetchNext()
                if (player.isPlaying) recordPlay()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                BeatMeter.shared.setPlaying(isPlaying)
                if (isPlaying) recordPlay()
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                ProblemLog.add((if (playWhenReady) "reproducir" else "pausa") + " motivo=$reason")
                // "Al terminar la canción": ya se pausó sola al final, el temporizador se apaga.
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) SleepTimer.cancel()
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) = syncPosition() // tras adelantar, SABR debe saber la nueva posición cuanto antes

            override fun onPlayerError(error: PlaybackException) {
                val causes = generateSequence<Throwable>(error.cause) { it.cause }.take(3).joinToString(" ← ")
                ProblemLog.add("error ${error.errorCodeName} en ${player.currentPosition / 1000}s red=${isOnline()} $causes")
                if (error.causedBy<AudioFileChangedException>()) {
                    // Lo guardado es de otro archivo: se borra y la canción sigue con el nuevo.
                    player.currentMediaItem?.mediaId?.let { id ->
                        runCatching { audioCache(this@PlaybackService).removeResource(id) }
                        audioSource.forget(id)
                    }
                }
                handleError()
            }
        })
        handler.post(positionTicker)
        runCatching { connectivity.registerDefaultNetworkCallback(networkCallback) }
        SoundSettings.init(this)
        scope.launch(Dispatchers.Main) { SleepTimer.state.collect(::applySleepTimer) }
        scope.launch(Dispatchers.Main) { SoundSettings.normalize.collect { updateLoudness() } }

        session = MediaSession.Builder(this, player).build()
    }

    /**
     * Antes, un segundo error en la misma canción (aunque fuera minutos después, por un bache de
     * red) la saltaba: parecía que la música "cambiaba sola". Ahora:
     *  - Sin internet: se queda en espera y sigue sola, en el mismo punto, al volver la conexión.
     *  - Con internet: hasta 3 reintentos (0,5 s, 2 s, 5 s) renovando el enlace; el contador se
     *    reinicia si la canción avanzó bien desde el último fallo.
     *  - Solo se salta una canción que no llega ni a empezar (no se puede reproducir). A mitad de
     *    canción nunca se salta: queda en pausa y el botón de play reintenta.
     */
    private fun handleError() {
        val current = player.currentMediaItem ?: return
        val position = player.currentPosition
        if (current.mediaId != errorId || position - errorAtMs > 20_000) errorRetries = 0
        errorId = current.mediaId
        errorAtMs = position
        youtube.invalidateStream(current.mediaId)
        sabrSessions.invalidate(current.mediaId)
        handler.removeCallbacks(retryCurrent)

        if (!isOnline()) {
            waitingForNetwork = true
            return
        }
        if (errorRetries < RETRY_DELAYS_MS.size) {
            handler.postDelayed(retryCurrent, RETRY_DELAYS_MS[errorRetries++])
            return
        }
        if (position < 3_000 && player.hasNextMediaItem()) {
            player.seekToNextMediaItem()
            player.prepare()
        }
    }

    private fun applyVolume() {
        player.volume = (loudnessGain * sleepFade).coerceIn(0f, 1f)
    }

    /**
     * Volumen igualado: YouTube indica cuántos dB más fuerte que su referencia está cada canción
     * (loudnessDb). Las que suenan más fuerte se bajan hasta la referencia, como hace YouTube; las
     * más bajas se dejan igual (subirlas podría saturar).
     */
    private fun updateLoudness() {
        val id = player.currentMediaItem?.mediaId ?: return
        if (!SoundSettings.normalize.value) {
            loudnessGain = 1f
            applyVolume()
            return
        }
        scope.launch {
            val db = runCatching { youtube.resolveStream(id).loudnessDb }.getOrNull()
            val gain = if (db != null && db > 0) 10.0.pow(-db / 20).toFloat().coerceIn(0.3f, 1f) else 1f
            withContext(Dispatchers.Main) {
                if (player.currentMediaItem?.mediaId == id) {
                    loudnessGain = gain
                    applyVolume()
                }
            }
        }
    }

    /** Temporizador para dormir: al llegar la hora baja el volumen poco a poco y pausa. */
    private fun applySleepTimer(state: SleepTimer.State) {
        sleepJob?.cancel()
        player.pauseAtEndOfMediaItems = state == SleepTimer.State.EndOfSong
        sleepFade = 1f
        applyVolume()
        if (state !is SleepTimer.State.At) return
        sleepJob = scope.launch(Dispatchers.Main) {
            delay((state.endsAt - System.currentTimeMillis() - FADE_MS).coerceAtLeast(0))
            val steps = 20
            for (i in 1..steps) {
                sleepFade = 1f - i.toFloat() / steps
                applyVolume()
                delay(FADE_MS / steps)
            }
            player.pause()
            sleepFade = 1f
            applyVolume()
            SleepTimer.cancel()
        }
    }

    private fun isOnline(): Boolean = runCatching {
        connectivity.getNetworkCapabilities(connectivity.activeNetwork)
            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    }.getOrDefault(true)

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
        handler.removeCallbacks(retryCurrent)
        runCatching { connectivity.unregisterNetworkCallback(networkCallback) }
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
        private const val FADE_MS = 10_000L
        private val RETRY_DELAYS_MS = longArrayOf(500, 2_000, 5_000)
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
