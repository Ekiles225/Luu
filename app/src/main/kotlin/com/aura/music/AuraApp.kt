package com.aura.music

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import com.aura.music.data.YouTubeMusic
import com.aura.music.data.library.Library
import com.aura.music.data.library.LibraryDatabase
import com.aura.music.potoken.AuraTokenProvider

class AuraApp : Application(), SingletonImageLoader.Factory {
    override fun onCreate() {
        super.onCreate()
        com.aura.music.data.ProblemLog.install(this)
    }

    /**
     * Un único cliente HTTP para toda la app: API de YouTube, audio e imágenes comparten conexiones
     * (HTTP/2 a los servidores de Google) e hilos, en lugar de tener tres pools separados.
     */
    val okHttp: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { okHttp })) }
            .crossfade(true)
            .build()

    /** Una sola instancia para toda la app: comparte sesión, caché de streams y cifrado. */
    val youtube: YouTubeMusic by lazy {
        YouTubeMusic(
            preferSabr = BuildConfig.FORCE_SABR,
            tokenProvider = AuraTokenProvider(this),
            clientOverride = BuildConfig.FORCE_CLIENT.ifEmpty { null },
            okHttp = okHttp,
        ).also { it.setLogin(accountStore.load()) } // la sesión guardada vale desde el arranque
    }

    val downloads by lazy { com.aura.music.player.Downloads(this) }

    val accountStore by lazy { com.aura.music.data.AccountStore(this) }

    val searchHistory by lazy { com.aura.music.data.SearchHistory(this) }

    /** Favoritos, historial y playlists (base de datos local). */
    val library: Library by lazy { Library(LibraryDatabase.create(this)) }
}
