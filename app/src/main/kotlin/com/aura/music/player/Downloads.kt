package com.aura.music.player

import android.app.Notification
import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Scheduler
import com.aura.music.AuraApp
import com.aura.music.R
import com.aura.music.data.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/** Una canción descargada (o descargándose) y cómo va. */
data class DownloadItem(
    val song: Song,
    val state: State,
    /** 0..100, o -1 si aún no se sabe. */
    val percent: Float,
    val bytes: Long,
    val addedAt: Long,
) {
    enum class State { Queued, Downloading, Done, Failed }
}

/**
 * Descargas para escuchar sin conexión.
 *
 * Usa el gestor de descargas de Media3: guarda el audio en una caché permanente (no se borra sola,
 * a diferencia de la caché de reproducción), sigue en segundo plano con su notificación y retoma
 * lo pendiente al volver a abrir la app. El reproductor lee primero de aquí, así que una canción
 * descargada suena sin red.
 */
@OptIn(UnstableApi::class)
class Downloads(private val app: AuraApp) {
    val cache: SimpleCache by lazy {
        SimpleCache(File(app.filesDir, "downloads"), NoOpCacheEvictor(), databaseProvider(app))
    }

    val manager: DownloadManager by lazy {
        val sabr = SabrSessions(app.youtube, app.cacheDir, positionFor = { 0L }, followReader = true)
        val upstream = AuraDataSource.Factory(app.youtube, OkHttpDataSource.Factory(app.okHttp), sabr)
        DownloadManager(app, databaseProvider(app), cache, upstream, Executors.newFixedThreadPool(2)).apply {
            maxParallelDownloads = 2
            addListener(object : DownloadManager.Listener {
                override fun onDownloadChanged(manager: DownloadManager, download: Download, finalException: Exception?) {
                    if (finalException.causedBy<AudioFileChangedException>()) {
                        // Lo bajado es de otro archivo: se borra y se empieza de nuevo, limpio.
                        val request = download.request
                        runCatching { cache.removeResource(request.customCacheKey ?: request.id) }
                        upstream.forget(request.id)
                        manager.addDownload(request)
                    }
                    refresh()
                }
                override fun onDownloadRemoved(manager: DownloadManager, download: Download) = refresh()
                override fun onInitialized(manager: DownloadManager) = refresh()
            })
        }
    }

    private val _items = MutableStateFlow<Map<String, DownloadItem>>(emptyMap())
    /** Todas las descargas por videoId. */
    val items: StateFlow<Map<String, DownloadItem>> = _items.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var progressJob: Job? = null

    /** Arranca el gestor (retoma lo pendiente) y publica el estado inicial. */
    fun init() {
        manager // crea el gestor y carga su índice
        refresh()
    }

    fun download(songs: List<Song>) {
        val known = _items.value
        songs.filter { known[it.videoId]?.state.let { s -> s == null || s == DownloadItem.State.Failed } }
            .forEach { song ->
                val request = DownloadRequest.Builder(song.videoId, song.toMediaItem().localConfiguration!!.uri)
                    .setCustomCacheKey(song.videoId) // la misma clave que usa el reproductor
                    .setData(encode(song))
                    .build()
                DownloadService.sendAddDownload(app, LuuDownloadService::class.java, request, false)
            }
    }

    fun remove(videoId: String) {
        DownloadService.sendRemoveDownload(app, LuuDownloadService::class.java, videoId, false)
    }

    fun removeAll() {
        DownloadService.sendRemoveAllDownloads(app, LuuDownloadService::class.java, false)
    }

    private fun refresh() {
        val out = LinkedHashMap<String, DownloadItem>()
        manager.downloadIndex.getDownloads().use { cursor ->
            while (cursor.moveToNext()) {
                val d = cursor.download
                val song = decode(d.request.id, d.request.data) ?: continue
                val state = when (d.state) {
                    Download.STATE_COMPLETED -> DownloadItem.State.Done
                    Download.STATE_DOWNLOADING -> DownloadItem.State.Downloading
                    Download.STATE_FAILED -> DownloadItem.State.Failed
                    Download.STATE_REMOVING -> continue
                    else -> DownloadItem.State.Queued
                }
                out[song.videoId] = DownloadItem(song, state, d.percentDownloaded, d.bytesDownloaded, d.startTimeMs)
            }
        }
        _items.value = out
        // El gestor no avisa del progreso: mientras algo se descarga, se consulta cada segundo.
        if (manager.currentDownloads.isNotEmpty() && progressJob?.isActive != true) {
            progressJob = scope.launch {
                while (isActive && manager.currentDownloads.isNotEmpty()) {
                    delay(1000)
                    val current = manager.currentDownloads.associateBy { it.request.id }
                    _items.value = _items.value.mapValues { (id, item) ->
                        current[id]?.let { item.copy(percent = it.percentDownloaded, bytes = it.bytesDownloaded) } ?: item
                    }
                }
            }
        }
    }

    private fun encode(song: Song): ByteArray = JSONObject()
        .put("t", song.title)
        .put("a", song.artist)
        .put("i", song.thumbnailUrl)
        .put("d", song.durationText)
        .toString().toByteArray()

    private fun decode(id: String, data: ByteArray): Song? = runCatching {
        val o = JSONObject(String(data))
        Song(id, o.getString("t"), o.optString("a"), o.optString("i").ifEmpty { null }, o.optString("d").ifEmpty { null })
    }.getOrNull()

    companion object {
        private var databaseProvider: StandaloneDatabaseProvider? = null

        /** Una sola base de datos de Media3 para la caché de reproducción y la de descargas. */
        @Synchronized
        fun databaseProvider(context: Context): StandaloneDatabaseProvider =
            databaseProvider ?: StandaloneDatabaseProvider(context.applicationContext).also { databaseProvider = it }
    }
}

/** Servicio en primer plano que hace las descargas, con su notificación de progreso. */
@OptIn(UnstableApi::class)
class LuuDownloadService : DownloadService(
    NOTIFICATION_ID,
    DEFAULT_FOREGROUND_NOTIFICATION_UPDATE_INTERVAL,
    CHANNEL_ID,
    R.string.downloads_channel,
    0,
) {
    private val helper by lazy { DownloadNotificationHelper(this, CHANNEL_ID) }

    override fun getDownloadManager(): DownloadManager = (application as AuraApp).downloads.manager

    override fun getScheduler(): Scheduler? = null

    override fun getForegroundNotification(downloads: MutableList<Download>, notMetRequirements: Int): Notification =
        helper.buildProgressNotification(
            this, android.R.drawable.stat_sys_download, null,
            getString(R.string.downloads_progress, downloads.count { it.state != Download.STATE_COMPLETED }),
            downloads, notMetRequirements,
        )

    private companion object {
        const val NOTIFICATION_ID = 2
        const val CHANNEL_ID = "downloads"
    }
}
