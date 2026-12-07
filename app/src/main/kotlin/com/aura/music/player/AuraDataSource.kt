package com.aura.music.player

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
) : BaseDataSource(/* isNetwork = */ true) {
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
        // ExoPlayer llama a open() en un hilo de carga, nunca en el principal: bloquear es seguro.
        val stream = runBlocking { youtube.resolveStream(videoId) }
        val bootstrap = stream.sabrBootstrap
        Log.d(TAG, "open $videoId at ${dataSpec.position}: ${if (bootstrap != null) "SABR" else "direct"} (${stream.profileId}, itag ${stream.itag})")

        if (bootstrap == null) {
            delegate = http
            return http.open(
                dataSpec.buildUpon()
                    .setUri(Uri.parse(stream.audioUrl))
                    .setHttpRequestHeaders(dataSpec.httpRequestHeaders + stream.headers)
                    .build(),
            )
        }

        transferInitializing(dataSpec)
        val session = sabrSessions.get(videoId, bootstrap)
        sabr = session
        position = dataSpec.position
        if (position > session.contentLength) throw IOException("Position beyond end of SABR stream")
        remaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.length else session.contentLength - position
        transferStarted(dataSpec)
        return remaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        delegate?.let { return it.read(buffer, offset, length) }
        val session = sabr ?: throw IOException("Not opened")
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        val n = session.read(position, buffer, offset, minOf(length.toLong(), remaining).toInt())
        if (n < 0) return C.RESULT_END_OF_INPUT
        position += n
        remaining -= n
        bytesTransferred(n)
        return n
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        delegate?.let {
            delegate = null
            it.close()
        }
        if (sabr != null) {
            sabr = null // la sesión se conserva: ExoPlayer reabre la misma canción al buscar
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
        override fun createDataSource(): DataSource =
            AuraDataSource(youtube, http.createDataSource(), sabrSessions)
    }
}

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
        val session = SabrSession(videoId, bootstrap, youtube.httpClient, cacheDir, { positionFor(videoId) }, followReader)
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
