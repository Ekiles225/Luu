package com.aura.music.player

import java.util.concurrent.ConcurrentHashMap
import com.metrolist.innertubex.extraction.ExtractedStream
import com.aura.music.data.ProblemLog
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import com.aura.music.data.Song
import com.aura.music.data.YouTubeMusic
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.IOException

/**
 * Fuente de datos para URIs `aura://song/<videoId>`. Resuelve la canción y, según lo que devuelva
 * YouTube, lee de una URL HTTP normal o de una sesión SABR. Para ExoPlayer ambas son iguales:
 * los mismos bytes del archivo de audio.
 */
@OptIn(UnstableApi::class)
class AuraDataSource(
    private val youtube: YouTubeMusic,
    private val http: DataSource,
    private val sabrSessions: SabrSessions,
    /** Qué archivo (formato y tamaño) se está leyendo de cada canción. */
    private val files: MutableMap<String, AudioFile>,
) : BaseDataSource(/* isNetwork = */ true) {
    private var spec: DataSpec? = null
    private var stream: ExtractedStream? = null
    private var transferring = false
    private var uri: Uri? = null
    private var delegate: DataSource? = null
    private var sabr: SabrSession? = null
    private var position = 0L
    private var remaining = 0L

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        if (dataSpec.uri.scheme != Song.SCHEME) {
            return http.also { delegate = it }.open(dataSpec)
        }
        val videoId = dataSpec.uri.lastPathSegment ?: throw IOException("Missing video id")
        spec = dataSpec
        position = dataSpec.position
        // ExoPlayer llama a open() en un hilo de carga, nunca en el principal: bloquear es seguro.
        val first = runBlocking { youtube.resolveStream(videoId) }
        val file = AudioFile(first.itag, first.contentLengthBytes)
        if (position == 0L) files[videoId] = file else if (files.getOrPut(videoId) { file } != file) throw AudioFileChangedException()
        return openStream(videoId, first, dataSpec.length)
    }

    /** Abre [s] desde [position]. */
    private fun openStream(videoId: String, s: ExtractedStream, length: Long): Long {
        stream = s
        val dataSpec = spec!!
        val bootstrap = s.sabrBootstrap
        Log.d(TAG, "open $videoId at $position: ${if (bootstrap != null) "SABR" else "direct"} (${s.profileId}, itag ${s.itag})")

        if (bootstrap == null) {
            delegate = http
            remaining = http.open(
                dataSpec.buildUpon()
                    .setUri(Uri.parse(s.audioUrl))
                    .setPosition(position)
                    .setLength(length)
                    .setHttpRequestHeaders(dataSpec.httpRequestHeaders + s.headers)
                    .build(),
            )
            return remaining
        }

        if (!transferring) transferInitializing(dataSpec)
        val session = sabrSessions.get(videoId, bootstrap)
        sabr = session
        if (position > session.contentLength) throw IOException("Position beyond end of SABR stream")
        remaining = if (length != C.LENGTH_UNSET.toLong()) length else session.contentLength - position
        if (!transferring) {
            transferring = true
            transferStarted(dataSpec)
        }
        return remaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        while (true) {
            delegate?.let { return it.read(buffer, offset, length) }
            val session = sabr ?: throw IOException("Not opened")
            if (length == 0) return 0
            if (remaining == 0L) return C.RESULT_END_OF_INPUT
            val n = try {
                session.read(position, buffer, offset, minOf(length.toLong(), remaining).toInt())
            } catch (e: StreamRejectedException) {
                switchStream(e)
                continue
            }
            if (n < 0) return C.RESULT_END_OF_INPUT
            position += n
            remaining -= n
            bytesTransferred(n)
            return n
        }
    }

    /** YouTube cortó la conexión a media canción: se sigue desde el mismo byte por otra. */
    private fun switchStream(cause: StreamRejectedException) {
        val videoId = spec?.uri?.lastPathSegment ?: throw cause
        val old = stream ?: throw cause
        val new = runBlocking { youtube.replaceStream(videoId, old) } ?: throw cause
        ProblemLog.add("conexión ${old.profileId} cortada en el byte $position, sigue por ${new.profileId}")
        if (AudioFile(new.itag, new.contentLengthBytes) != AudioFile(old.itag, old.contentLengthBytes)) throw AudioFileChangedException()
        sabr = null
        openStream(videoId, new, remaining)
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        delegate?.let {
            delegate = null
            it.close()
        }
        sabr = null // la sesión se conserva: ExoPlayer reabre la misma canción al buscar
        if (transferring) {
            transferring = false
            transferEnded()
        }
    }

    private companion object {
        const val TAG = "AuraDataSource"
    }

    class Factory(
        private val youtube: YouTubeMusic,
        private val http: DataSource.Factory,
        private val sabrSessions: SabrSessions,
    ) : DataSource.Factory {
        private val files = ConcurrentHashMap<String, AudioFile>()

        override fun createDataSource(): DataSource =
            AuraDataSource(youtube, http.createDataSource(), sabrSessions, files)

        /** Se borró lo guardado de esta canción: puede volver a empezar con otro archivo. */
        fun forget(videoId: String) { files.remove(videoId) }
    }
}

/** Identifica el archivo de audio: con otro formato, los bytes ya guardados no sirven. */
data class AudioFile(val itag: Int, val length: Long?)

/** YouTube ahora ofrece otro archivo para la misma canción: mezclar los dos la dañaría. */
class AudioFileChangedException : IOException("Audio file changed")

/** true si [T] está entre las causas del error. */
inline fun <reified T : Throwable> Throwable?.causedBy(): Boolean = generateSequence(this) { it.cause }.take(10).any { it is T }

/**
 * Sesiones SABR vivas, una por canción. Se reutilizan entre aperturas (ExoPlayer reabre la fuente
 * en cada búsqueda) y se cierran las más antiguas para no acumular archivos temporales.
 */
@OptIn(UnstableApi::class)
class SabrSessions(
    private val youtube: YouTubeMusic,
    private val cacheDir: File,
    /** Posición del reproductor para [videoId], o 0 si esa canción no es la que suena. */
    private val positionFor: (videoId: String) -> Long,
    /** true para descargas: el servidor sigue al lector en vez de al reproductor. */
    private val followReader: Boolean = false,
) {
    private val sessions = LinkedHashMap<String, Pair<Any, SabrSession>>()

    @Synchronized
    fun get(videoId: String, bootstrap: com.metrolist.innertubex.sabr.SabrBootstrap): SabrSession {
        sessions[videoId]?.let { (key, session) ->
            if (key === bootstrap) return session
            sessions.remove(videoId)
            session.close()
        }
        val session = SabrSession(videoId, bootstrap, youtube.httpClient, cacheDir, { positionFor(videoId) }, followReader, ProblemLog::add)
        sessions[videoId] = bootstrap to session
        while (sessions.size > MAX_SESSIONS) {
            val oldest = sessions.keys.first()
            sessions.remove(oldest)?.second?.close()
        }
        return session
    }

    @Synchronized
    fun invalidate(videoId: String) {
        sessions.remove(videoId)?.second?.close()
    }

    @Synchronized
    fun closeAll() {
        sessions.values.forEach { it.second.close() }
        sessions.clear()
    }

    private companion object {
        /** La actual y la siguiente (ExoPlayer precarga la siguiente para que no haya silencio). */
        const val MAX_SESSIONS = 3
    }
}
