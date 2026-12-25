package com.aura.music.ui

import coil3.request.SuccessResult
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.delay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Deferred
import android.os.SystemClock
import com.aura.music.data.ProblemLog
import com.aura.music.data.MusicLink
import com.aura.music.data.ArtistRef
import com.aura.music.data.ArtistPage
import kotlinx.coroutines.flow.mapLatest
import com.aura.music.player.DownloadItem

import kotlinx.coroutines.coroutineScope

import com.aura.music.data.AccountInfo

import com.aura.music.data.AccountSession

import android.app.Application
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.palette.graphics.Palette
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.aura.music.AuraApp
import com.aura.music.R
import com.aura.music.data.HomeItem
import com.aura.music.data.HomeSection
import com.aura.music.data.Lyrics
import com.aura.music.data.LyricsProvider
import com.aura.music.data.Song
import com.aura.music.data.library.PlaylistEntity
import com.aura.music.data.library.PlaylistSummary
import com.aura.music.player.PlayerConnection
import com.aura.music.ui.theme.DefaultAccent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface UpdateState {
    val update: com.aura.music.data.AppUpdate
    data class Available(override val update: com.aura.music.data.AppUpdate) : UpdateState
    data class Downloading(override val update: com.aura.music.data.AppUpdate, val progress: Float) : UpdateState
    data class Failed(override val update: com.aura.music.data.AppUpdate) : UpdateState
}

data class AccountState(
    val loggedIn: Boolean,
    val info: AccountInfo? = null,
    val liked: List<Song> = emptyList(),
    val playlists: List<HomeItem.Collection> = emptyList(),
    val loading: Boolean = false,
    val error: Boolean = false,
)

/** Lo que tarda una página en terminar de entrar (ver pushSpring). */
private const val PAGE_SETTLE_MS = 420L

/** Lo máximo que se espera la foto de un artista antes de enseñar el resto. */
private const val PHOTO_WAIT_MS = 1_000L

/** Separadores que suelen indicar varios artistas en el nombre. */
private val SEVERAL_ARTISTS = listOf(", ", " y ", " & ")

/** Página abierta por encima de las pestañas. [uid] la distingue aunque se abra dos veces lo mismo. */
sealed interface DetailPage { val uid: Int }

/** Página de artista; [page] es null mientras carga. */
data class ArtistView(
    override val uid: Int,
    val name: String,
    /** null mientras se averigua a partir de [song]. */
    val artistId: String?,
    val page: ArtistPage? = null,
    /** Foto ya descargada, lista para enseñarse. */
    val photoUrl: String? = null,
    val song: Song? = null,
    val error: Boolean = false,
) : DetailPage

/** Álbum o playlist abierta (de YouTube): cabecera y canciones (null mientras cargan). */
data class CollectionView(
    override val uid: Int,
    val key: String,
    val title: String,
    val subtitle: String,
    val thumbnailUrl: String?,
    val songs: List<Song>? = null,
    val error: Boolean = false,
    /** null para "Me gusta" (ya cargada con la cuenta). */
    val source: HomeItem.Collection? = null,
) : DetailPage

data class HomeState(
    val sections: List<HomeSection> = emptyList(),
    val continuation: String? = null,
    val loading: Boolean = true,
    val loadingMore: Boolean = false,
    val error: Boolean = false,
)

sealed interface LyricsState {
    data object Loading : LyricsState
    data object Error : LyricsState
    data class Ready(val lyrics: Lyrics) : LyricsState
}

sealed interface SearchState {
    data object Idle : SearchState
    data object Loading : SearchState
    data class Results(
        val songs: List<Song>,
        val albums: List<HomeItem.Collection> = emptyList(),
        val artists: List<ArtistRef> = emptyList(),
    ) : SearchState
    data object Error : SearchState
}

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val youtube = (app as AuraApp).youtube
    private val library = (app as AuraApp).library
    private val recommender = com.aura.music.data.Recommender(youtube, library)

    /** Mix "Para ti" de la última carga del inicio (vacío si aún no hay historial suficiente). */
    private var forYou: List<Song> = emptyList()
    val player = PlayerConnection(app, viewModelScope)

    val query = MutableStateFlow("")
    private val _search = MutableStateFlow<SearchState>(SearchState.Idle)
    val search: StateFlow<SearchState> = _search.asStateFlow()

    private val _accent = MutableStateFlow(DefaultAccent)
    val accent: StateFlow<Color> = _accent.asStateFlow()

    // --- Biblioteca ---
    val favorites: StateFlow<List<Song>?> = library.favorites.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val recent: StateFlow<List<Song>?> = library.recent.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val playlists: StateFlow<List<PlaylistSummary>?> = library.playlists.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val favoriteIds: StateFlow<Set<String>> = library.favoriteIds.stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    fun playlist(id: Long): Flow<PlaylistEntity?> = library.playlist(id)
    fun playlistSongs(id: Long): Flow<List<Song>> = library.playlistSongs(id)

    /** Canción para la que se muestra el diálogo "Añadir a playlist". */
    private val _addingToPlaylist = MutableStateFlow<Song?>(null)
    val addingToPlaylist: StateFlow<Song?> = _addingToPlaylist.asStateFlow()

    /** Avisos breves (snackbar). */
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    // --- Letras ---
    private val lyricsProvider = LyricsProvider(youtube.httpClient)
    private val _lyricsOpen = MutableStateFlow(false)
    val lyricsOpen: StateFlow<Boolean> = _lyricsOpen.asStateFlow()
    private val lyricsRetry = MutableStateFlow(0)

    /** Solo se buscan letras con el panel abierto: no se consulta LRCLIB por cada canción que suena. */
    val lyrics: StateFlow<LyricsState?> = combine(
        player.state.map { it.song }.distinctUntilChanged { a, b -> a?.videoId == b?.videoId },
        _lyricsOpen,
        lyricsRetry,
    ) { song, open, _ -> song.takeIf { open } }
        .flatMapLatest { song ->
            if (song == null) flowOf<LyricsState?>(null) else flow<LyricsState?> {
                emit(LyricsState.Loading)
                emit(
                    try {
                        LyricsState.Ready(withContext(Dispatchers.IO) { lyricsProvider.get(song, player.state.value.durationMs) })
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        LyricsState.Error
                    },
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun toggleLyrics() { _lyricsOpen.value = !_lyricsOpen.value }
    fun retryLyrics() { lyricsRetry.value++ }

    // --- Inicio ---
    // ---------- Cuenta de YouTube Music ----------

    private val accountStore = (app as AuraApp).accountStore
    private val _account = MutableStateFlow(AccountState(loggedIn = youtube.isLoggedIn))
    val account: StateFlow<AccountState> = _account.asStateFlow()
    private val _loginOpen = MutableStateFlow(false)
    val loginOpen: StateFlow<Boolean> = _loginOpen.asStateFlow()
    private var accountJob: Job? = null

    fun openLogin() { _loginOpen.value = true }
    fun closeLogin() { _loginOpen.value = false }

    fun onLoggedIn(session: AccountSession) {
        _loginOpen.value = false
        accountStore.save(session)
        youtube.setLogin(session)
        if (!youtube.isLoggedIn) {
            accountStore.clear()
            notify(R.string.login_failed)
            return
        }
        _account.value = AccountState(loggedIn = true)
        loadAccount()
        loadHome(refresh = true) // el inicio pasa a ser el de tu cuenta
    }

    fun logout() {
        accountJob?.cancel()
        accountStore.clear()
        youtube.setLogin(null)
        _account.value = AccountState(loggedIn = false)
        loadHome(refresh = true)
    }

    fun loadAccount() {
        if (!youtube.isLoggedIn) return
        accountJob?.cancel()
        accountJob = viewModelScope.launch {
            _account.value = _account.value.copy(loading = true, error = false)
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    coroutineScope {
                        val info = async { runCatching { youtube.accountInfo() }.getOrNull() }
                        val liked = async { youtube.likedSongs() }
                        val lists = async { youtube.accountPlaylists() }
                        Triple(info.await(), liked.await(), lists.await())
                    }
                }
            }
            _account.value = result.fold(
                onSuccess = { (info, liked, lists) -> AccountState(true, info, liked, lists) },
                onFailure = { e -> if (e is CancellationException) throw e; _account.value.copy(loading = false, error = true) },
            )
        }
    }

    // ---------- Actualizaciones ----------

    private val updater = com.aura.music.data.Updater(app, (app as AuraApp).okHttp)
    private val _update = MutableStateFlow<UpdateState?>(null)
    /** Aviso de versión nueva (null: no hay o ya se cerró). */
    val update: StateFlow<UpdateState?> = _update.asStateFlow()

    private fun checkForUpdate() {
        viewModelScope.launch {
            val found = runCatching { updater.check(com.aura.music.BuildConfig.VERSION_NAME) }.getOrNull() ?: return@launch
            if (!updater.isPostponed(found.version)) _update.value = UpdateState.Available(found)
        }
    }

    fun postponeUpdate() {
        (_update.value as? UpdateState.Available)?.let { updater.postpone(it.update.version) }
        _update.value = null
    }

    fun startUpdate() {
        val update = when (val s = _update.value) {
            is UpdateState.Available -> s.update
            is UpdateState.Failed -> s.update
            else -> return
        }
        viewModelScope.launch {
            _update.value = UpdateState.Downloading(update, 0f)
            runCatching {
                updater.download(update) { p -> _update.value = UpdateState.Downloading(update, p) }
            }.onSuccess { file ->
                _update.value = null
                updater.install(file)
            }.onFailure { e ->
                if (e is CancellationException) throw e
                _update.value = UpdateState.Failed(update)
            }
        }
    }

    // ---------- Descargas ----------

    private val downloadsEngine = (app as AuraApp).downloads
    val downloads: StateFlow<Map<String, DownloadItem>> = downloadsEngine.items

    fun download(songs: List<Song>) {
        val already = downloads.value
        val pending = songs.distinctBy { it.videoId }.filter { already[it.videoId]?.state.let { s -> s == null || s == DownloadItem.State.Failed } }
        if (pending.isEmpty()) return notify(R.string.download_already)
        downloadsEngine.download(pending)
        notify(R.string.download_started, pending.size)
    }

    fun removeDownload(videoId: String) = downloadsEngine.remove(videoId)

    /**
     * Canciones de Recientes que de verdad suenan sin internet: descargadas, o con el audio
     * completo todavía en la caché. Se recalcula al cambiar la lista, las descargas o la canción
     * que suena (la anterior pudo terminar de guardarse).
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val offlineRecent: StateFlow<Set<String>> = kotlinx.coroutines.flow.combine(
        library.recent,
        downloads,
        player.state.map { it.song?.videoId }.distinctUntilChanged(),
    ) { recent, done, _ -> recent to done }
        .mapLatest { (recent, done) ->
            withContext(Dispatchers.IO) {
                val cache = com.aura.music.player.PlaybackService.audioCache(app)
                recent.mapNotNullTo(HashSet()) { song ->
                    val id = song.videoId
                    val offline = done[id]?.state == DownloadItem.State.Done || runCatching {
                        val length = androidx.media3.datasource.cache.ContentMetadata.getContentLength(cache.getContentMetadata(id))
                        length > 0 && cache.isCached(id, 0, length)
                    }.getOrDefault(false)
                    id.takeIf { offline }
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())
    fun removeAllDownloads() = downloadsEngine.removeAll()

    /** Descarga un álbum o playlist entera: se pide su lista de canciones y se encolan todas. */
    fun downloadCollection(item: HomeItem.Collection) {
        viewModelScope.launch {
            _loadingItem.value = item.key
            val songs = runCatching { withContext(Dispatchers.IO) { youtube.collection(item.playlistId) } }.getOrNull()
            _loadingItem.value = null
            if (songs.isNullOrEmpty()) notify(R.string.error_generic) else download(songs)
        }
    }

    private val _home = MutableStateFlow(HomeState())
    val home: StateFlow<HomeState> = _home.asStateFlow()
    private var homeJob: Job? = null

    /** Tarjeta cuya cola se está cargando (para mostrar un indicador sobre ella). */
    private val _loadingItem = MutableStateFlow<String?>(null)
    val loadingItem: StateFlow<String?> = _loadingItem.asStateFlow()

    fun loadHome(refresh: Boolean = false) {
        if (!refresh && homeJob?.isActive == true) return
        homeJob?.cancel()
        homeJob = viewModelScope.launch {
            _home.value = _home.value.copy(loading = true, error = false)
            _home.value = try {
                // El mix propio se calcula a la vez que se pide el inicio de YouTube.
                val mix = async(Dispatchers.IO) { runCatching { recommender.forYou() }.getOrDefault(emptyList()) }
                val page = withContext(Dispatchers.IO) { youtube.home() }
                forYou = mix.await()
                val own = if (forYou.isEmpty()) emptyList() else listOf(
                    HomeSection(getApplication<Application>().getString(R.string.for_you), forYou.map { HomeItem.SongItem(it) }),
                )
                HomeState(own + page.sections, page.continuation, loading = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _home.value.copy(loading = false, error = true)
            }
        }
    }

    /** Pide la siguiente parte del inicio cuando el usuario llega al final. */
    fun loadMoreHome() {
        val state = _home.value
        val token = state.continuation ?: return
        if (state.loadingMore || state.loading || homeJob?.isActive == true) return
        _home.value = state.copy(loadingMore = true)
        homeJob = viewModelScope.launch {
            val page = runCatching { withContext(Dispatchers.IO) { youtube.home(token) } }.getOrNull()
            val current = _home.value
            _home.value = if (page == null) {
                current.copy(loadingMore = false, continuation = null)
            } else {
                val known = current.sections.map { it.title }.toSet()
                current.copy(
                    sections = current.sections + page.sections.filterNot { it.title in known },
                    continuation = page.continuation,
                    loadingMore = false,
                )
            }
        }
    }

    fun openHomeItem(item: HomeItem) {
        when (item) {
            is HomeItem.SongItem -> {
                // Dentro de "Para ti" se reproduce el mix entero desde esa canción.
                val index = forYou.indexOfFirst { it.videoId == item.song.videoId }
                if (index >= 0) playList(forYou, index) else play(item.song)
            }
            is HomeItem.Collection -> openCollection(item)
        }
    }

    // ---------- Álbumes y playlists de YouTube ----------

    /** Páginas abiertas una sobre otra (artista › álbum › otro artista…); la última es la que se ve. */
    private val _pages = MutableStateFlow<List<DetailPage>>(emptyList())
    val pages: StateFlow<List<DetailPage>> = _pages.asStateFlow()
    private var nextUid = 0

    private inline fun <reified T : DetailPage> updatePage(uid: Int, change: (T) -> T) {
        _pages.value = _pages.value.map { if (it.uid == uid && it is T) change(it) else it }
    }

    /** Abre un álbum o playlist para ver sus canciones y elegir cuál escuchar. */
    fun openCollection(item: HomeItem.Collection) {
        if ((_pages.value.lastOrNull() as? CollectionView)?.key == item.key) return
        val view = CollectionView(nextUid++, item.key, item.title, item.subtitle, item.thumbnailUrl, source = item)
        _pages.value += view
        loadPage(view)
    }

    fun openLiked() {
        val liked = _account.value.liked
        _pages.value += CollectionView(
            nextUid++, "liked", getApplication<Application>().getString(R.string.account_liked),
            getApplication<Application>().resources.getQuantityString(R.plurals.song_count, liked.size, liked.size),
            liked.firstOrNull()?.artworkUrl, songs = liked,
        )
    }

    fun openArtist(artist: ArtistRef) = showArtist(artist.name, artist.id)

    /** La página entra al momento con el nombre y se va llenando sola. */
    private fun showArtist(name: String, id: String?, song: Song? = null) {
        if (id != null && (_pages.value.lastOrNull() as? ArtistView)?.artistId == id) return
        // Si la foto ya está en memoria, entra con la página.
        val view = ArtistView(nextUid++, name, id, song = song, photoUrl = id?.let(readyPhotos::get))
        _pages.value += view
        loadPage(view)
    }

    /** Para lo que se carga por adelantado: si falla (sin red), no afecta a nada más. */
    private val warmScope = CoroutineScope(SupervisorJob(viewModelScope.coroutineContext[Job]) + Dispatchers.IO)

    private val albumSongs = LinkedHashMap<String, Deferred<List<Song>>>()

    /** Canciones de un álbum, recordadas. Las playlists sí cambian: esas se piden siempre. */
    private fun songsOf(playlistId: String): Deferred<List<Song>> {
        albumSongs[playlistId]?.let { if (!it.isCompleted || it.getCompletionExceptionOrNull() == null) return it }
        val job = warmScope.async { youtube.collection(playlistId).also { check(it.isNotEmpty()) } }
        if (playlistId.startsWith("OLAK5uy_")) {
            albumSongs[playlistId] = job
            if (albumSongs.size > 30) albumSongs.remove(albumSongs.keys.first())
        }
        return job
    }

    init {
        // Al quedarse quieta una búsqueda se traen los primeros álbumes: al tocarlos ya están listos.
        viewModelScope.launch {
            search.collectLatest { state ->
                if (state !is SearchState.Results) return@collectLatest
                delay(600)
                state.albums.take(3).filter { it.playlistId.startsWith("OLAK5uy_") }.forEach { songsOf(it.playlistId) }
            }
        }
    }

    /** Quién canta cada canción, ya averiguado o en camino. */
    private val artistsBySong = LinkedHashMap<String, Deferred<List<ArtistRef>>>()
    private val artistPages = LinkedHashMap<String, Deferred<ArtistPage>>()

    private fun artistPage(id: String): Deferred<ArtistPage> {
        artistPages[id]?.let { if (!it.isCompleted || it.getCompletionExceptionOrNull() == null) return it }
        val job = warmScope.async { youtube.artist(id) }
        artistPages[id] = job
        if (artistPages.size > 20) artistPages.remove(artistPages.keys.first())
        return job
    }

    /** Fotos ya descargadas, por artista. */
    private val readyPhotos = HashMap<String, String>()

    /** Deja la foto lista en memoria, para que aparezca junto con la página y no después. */
    private suspend fun preloadPhoto(id: String, page: ArtistPage) {
        val app = getApplication<Application>()
        val url = page.photoUrl ?: return
        val result = SingletonImageLoader.get(app).execute(artistPhotoRequest(app, url))
        if (result is SuccessResult) readyPhotos[id] = url
    }

    /** Desde el reproductor lo más probable es ir a su artista: se deja su página y su foto listas. */
    suspend fun warmArtistPage(song: Song) {
        try {
            val artist = warmArtists(song).await().singleOrNull() ?: return
            delay(1_000) // si solo se está pasando de canción, no se gasta en ello
            preloadPhoto(artist.id, artistPage(artist.id).await())
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Solo era un adelanto: al abrir la página se vuelve a intentar.
        }
    }

    /** Lo averigua de antemano (al ver la canción o abrir su menú), para que al tocar no haya espera. */
    fun warmArtists(song: Song): Deferred<List<ArtistRef>> {
        artistsBySong[song.videoId]?.let { if (!it.isCompleted || it.getCompletionExceptionOrNull() == null) return it }
        val job = warmScope.async {
            youtube.artistsOf(song.videoId).ifEmpty { youtube.searchArtists(song.artist).take(1) }
        }
        artistsBySong[song.videoId] = job
        if (artistsBySong.size > 50) artistsBySong.remove(artistsBySong.keys.first())
        return job
    }

    private val _artistChoice = MutableStateFlow<List<ArtistRef>?>(null)
    /** Artistas de una canción con varios, para elegir a cuál ir. */
    val artistChoice: StateFlow<List<ArtistRef>?> = _artistChoice.asStateFlow()
    fun dismissArtistChoice() { _artistChoice.value = null }

    /** Va a la página de quien canta [song]; si son varios, pregunta a cuál. */
    fun openArtistOf(song: Song) {
        val artists = warmArtists(song)
        // Aún sin respuesta y con pinta de ser un solo artista: se abre ya y se resuelve dentro.
        if (!artists.isCompleted && SEVERAL_ARTISTS.none { it in song.artist }) {
            return showArtist(song.artist, null, song)
        }
        // Main.immediate: si ya se sabe, la página se abre en este mismo instante.
        viewModelScope.launch {
            val found = try {
                artists.await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return@launch notify(R.string.error_generic)
            }
            when (found.size) {
                0 -> notify(R.string.artist_not_found)
                1 -> showArtist(found.first().name, found.first().id)
                else -> _artistChoice.value = found
            }
        }
    }

    fun retryPage(page: DetailPage) {
        updatePage<CollectionView>(page.uid) { it.copy(songs = null, error = false) }
        updatePage<ArtistView>(page.uid) { it.copy(error = false) }
        loadPage(page)
    }

    private fun loadPage(page: DetailPage) {
        val openedAt = SystemClock.elapsedRealtime()
        // El contenido se coloca cuando la página ya terminó de entrar, para no trabar la animación.
        suspend fun settle() = delay(PAGE_SETTLE_MS - (SystemClock.elapsedRealtime() - openedAt))
        viewModelScope.launch {
            when (page) {
                is CollectionView -> {
                    val source = page.source ?: return@launch
                    val songs = runCatching {
                        if (source.playlistId.startsWith("OLAK5uy_")) songsOf(source.playlistId).await()
                        else withContext(Dispatchers.IO) { youtube.collection(source.playlistId) }
                    }
                        .onFailure { if (it is CancellationException) throw it }.getOrNull()
                    settle()
                    updatePage<CollectionView>(page.uid) { it.copy(songs = songs.orEmpty(), error = songs == null) }
                }
                is ArtistView -> {
                    suspend fun show(id: String, artist: ArtistPage) {
                        settle()
                        updatePage<ArtistView>(page.uid) { it.copy(artistId = id, page = artist, photoUrl = artist.photoUrl, error = false) }
                    }
                    try {
                        val id = page.artistId ?: warmArtists(page.song!!).await().firstOrNull()?.id ?: error("Artista no encontrado")
                        val first = artistPage(id).await()
                        // Foto y contenido aparecen a la vez; con mala conexión no se espera de más.
                        withTimeoutOrNull(PHOTO_WAIT_MS) { preloadPhoto(id, first) }
                        show(id, first)
                        if (first.more.isNotEmpty()) {
                            val full = withContext(Dispatchers.IO) { youtube.completeArtist(first) }
                            artistPages[id] = CompletableDeferred(full)
                            show(id, full)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // Si ya se ve algo, se queda; solo faltaba completar la discografía.
                        updatePage<ArtistView>(page.uid) { it.copy(error = it.page == null) }
                    }
                }
            }
        }
    }

    /** Cierra la página de encima; si había otra debajo, vuelve a ella. */
    fun closePage() { _pages.value = _pages.value.dropLast(1) }
    fun closeAllPages() { _pages.value = emptyList() }

    /** Lo más escuchado del artista: suena ya con lo que se ve y la lista completa llega después. */
    fun playArtist(page: ArtistPage, startIndex: Int = 0, shuffle: Boolean = false) {
        radioJob?.cancel()
        if (!shuffle) player.playQueue(page.topSongs, startIndex)
        radioJob = viewModelScope.launch {
            val all = page.topPlaylistId?.let { id ->
                runCatching { withContext(Dispatchers.IO) { youtube.collection(id) } }
                    .onFailure { if (it is CancellationException) throw it }.getOrNull()
            }.orEmpty()
            if (shuffle) {
                val songs = all.ifEmpty { page.topSongs }
                player.playQueue(songs.shuffled(), original = songs)
            } else {
                player.append(all)
            }
        }
    }

    // ---------- Enlaces ----------

    private val _expandPlayer = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** Pide abrir el reproductor completo (al llegar desde un enlace a una canción). */
    val expandPlayer: SharedFlow<Unit> = _expandPlayer.asSharedFlow()

    /** Abre un enlace de YouTube Music recibido de otra app o pegado en la búsqueda. */
    fun openLink(text: String) {
        val link = MusicLink.parse(text) ?: return notify(R.string.link_unknown)
        viewModelScope.launch {
            try {
                when (link) {
                    is MusicLink.SongLink -> {
                        val song = withContext(Dispatchers.IO) { youtube.song(link.videoId) } ?: return@launch notify(R.string.link_unknown)
                        player.awaitReady()
                        play(song)
                        _expandPlayer.tryEmit(Unit)
                    }
                    is MusicLink.PlaylistLink -> {
                        val item = withContext(Dispatchers.IO) { youtube.collectionInfo(link.playlistId) } ?: return@launch notify(R.string.link_unknown)
                        openCollection(item)
                    }
                    is MusicLink.ArtistLink -> openArtist(ArtistRef(link.artistId, ""))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notify(R.string.error_generic)
            }
        }
    }

    // ---------- Reportar un problema ----------

    private val _reportOpen = MutableStateFlow(ProblemLog.hasCrash()) // tras un cierre inesperado se ofrece solo
    val reportOpen: StateFlow<Boolean> = _reportOpen.asStateFlow()
    fun openReport() { _reportOpen.value = true }
    fun closeReport() {
        _reportOpen.value = false
        ProblemLog.clearCrash()
    }

    // ---------- Cola, temporizador y sonido ----------

    fun playNext(song: Song) {
        if (player.playNext(song)) notify(R.string.queue_play_next_done) else play(song)
    }

    fun addToQueue(song: Song) {
        if (player.addToQueue(song)) notify(R.string.queue_added) else play(song)
    }

    val sleepTimer = com.aura.music.player.SleepTimer.state
    fun startSleepTimer(minutes: Int) {
        com.aura.music.player.SleepTimer.start(minutes)
        notify(R.string.sleep_set, minutes)
    }
    fun sleepAtEndOfSong() {
        com.aura.music.player.SleepTimer.endOfSong()
        notify(R.string.sleep_set_end)
    }
    fun cancelSleepTimer() = com.aura.music.player.SleepTimer.cancel()

    val normalize: StateFlow<Boolean> = com.aura.music.player.SoundSettings.normalize
    fun setNormalize(on: Boolean) = com.aura.music.player.SoundSettings.setNormalize(getApplication(), on)

    private var searchJob: Job? = null
    private var radioJob: Job? = null

    init {
        com.aura.music.player.SoundSettings.init(app)
        downloadsEngine.init()
        checkForUpdate()
        loadHome()
        loadAccount()
        // Búsqueda mientras escribes, esperando 350 ms de pausa para no saturar la API.
        viewModelScope.launch {
            query.debounce(350).map { it.trim() }.distinctUntilChanged().filter { it.length >= 2 }
                .collect(::runSearch)
        }
        // El color de acento sigue a la portada de la canción actual.
        viewModelScope.launch {
            player.state.mapNotNull { it.song?.artworkUrl }.distinctUntilChanged().collect { url ->
                extractAccent(url)?.let { _accent.value = it }
            }
        }
    }

    private val searchHistory = (app as AuraApp).searchHistory
    val recentSearches: StateFlow<List<String>> = searchHistory.items
    fun rememberSearch() = searchHistory.add(query.value)
    fun forgetSearch(q: String) = searchHistory.remove(q)
    fun clearSearchHistory() = searchHistory.clear()

    /** Propuestas para completar lo que se va escribiendo. */
    val suggestions: StateFlow<List<String>> = query.debounce(150).map { it.trim() }.distinctUntilChanged()
        .mapLatest { q ->
            if (q.length < 2) return@mapLatest emptyList()
            try {
                withContext(Dispatchers.IO) { youtube.suggestions(q) }.filterNot { it.equals(q, ignoreCase = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun submitSearch() {
        rememberSearch()
        runSearch(query.value.trim())
    }

    private fun runSearch(q: String) {
        if (q.isEmpty()) return
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _search.value = SearchState.Loading
            _search.value = try {
                withContext(Dispatchers.IO) {
                    coroutineScope {
                        // Álbumes y artistas son un extra: si fallan, se muestran solo las canciones.
                        val albums = async { runCatching { youtube.searchAlbums(q) }.getOrDefault(emptyList()) }
                        val artists = async { runCatching { youtube.searchArtists(q) }.getOrDefault(emptyList()) }
                        val songs = youtube.search(q)
                        SearchState.Results(songs, albums.await(), artists.await().take(8))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SearchState.Error
            }
        }
    }

    /** Reproduce la canción al instante y, en paralelo, rellena la cola con su radio. */
    fun play(song: Song) {
        player.playQueue(listOf(song))
        radioJob?.cancel()
        radioJob = viewModelScope.launch {
            val radio = runCatching {
                withContext(Dispatchers.IO) { recommender.refineQueue(youtube.radio(song.videoId)) }
            }.getOrNull()
            radio?.let { player.append(it.filterNot { s -> s.videoId == song.videoId }) }
        }
    }

    /** Reproduce una lista guardada (favoritos, playlist…) tal cual, sin añadir radio. */
    fun playList(songs: List<Song>, startIndex: Int = 0, shuffle: Boolean = false) {
        if (songs.isEmpty()) return
        radioJob?.cancel()
        if (shuffle) player.playQueue(songs.shuffled(), original = songs) else player.playQueue(songs, startIndex)
    }

    /**
     * Al marcar favorita, la canción se descarga sola para tenerla sin conexión. Quitarla de
     * favoritos no borra la descarga (eso se hace desde Descargas, sin sorpresas).
     */
    fun toggleFavorite(song: Song) = viewModelScope.launch {
        val added = library.toggleFavorite(song)
        if (added) {
            val state = downloads.value[song.videoId]?.state
            if (state == null || state == DownloadItem.State.Failed) {
                downloadsEngine.download(listOf(song))
                return@launch notify(R.string.added_to_favorites_downloading)
            }
        }
        notify(if (added) R.string.added_to_favorites else R.string.removed_from_favorites)
    }

    fun requestAddToPlaylist(song: Song) { _addingToPlaylist.value = song }
    fun dismissAddToPlaylist() { _addingToPlaylist.value = null }

    fun addToPlaylist(playlistId: Long, name: String, song: Song) = viewModelScope.launch {
        _addingToPlaylist.value = null
        val added = library.addToPlaylist(playlistId, song)
        notify(if (added) R.string.added_to_playlist else R.string.already_in_playlist, name)
    }

    /** Crea una playlist y, si se indica, le añade la canción. */
    fun createPlaylist(name: String, song: Song? = null) = viewModelScope.launch {
        if (name.isBlank()) return@launch
        val id = library.createPlaylist(name)
        if (song != null) addToPlaylist(id, name.trim(), song)
    }

    fun renamePlaylist(id: Long, name: String) = viewModelScope.launch {
        if (name.isNotBlank()) library.renamePlaylist(id, name)
    }

    fun deletePlaylist(id: Long) = viewModelScope.launch { library.deletePlaylist(id) }
    fun removeFromPlaylist(id: Long, song: Song) = viewModelScope.launch { library.removeFromPlaylist(id, song.videoId) }
    fun clearHistory() = viewModelScope.launch { library.clearHistory() }

    private fun notify(res: Int, vararg args: Any) {
        _messages.tryEmit(getApplication<Application>().getString(res, *args))
    }

    private suspend fun extractAccent(url: String): Color? = withContext(Dispatchers.Default) {
        val ctx = getApplication<Application>()
        val result = SingletonImageLoader.get(ctx).execute(
            ImageRequest.Builder(ctx).data(url).size(128).allowHardware(false).build(),
        )
        val bitmap = result.image?.toBitmap() ?: return@withContext null
        val palette = Palette.from(bitmap).generate()
        val swatch = palette.vibrantSwatch ?: palette.lightVibrantSwatch ?: palette.dominantSwatch
        swatch?.rgb?.let { boostForDarkUi(Color(it)) }
    }

    /** Asegura que el acento sea legible sobre fondo oscuro (evita portadas casi negras). */
    private fun boostForDarkUi(c: Color): Color {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(android.graphics.Color.rgb(c.red, c.green, c.blue), hsv)
        hsv[1] = hsv[1].coerceIn(0.35f, 0.85f)
        hsv[2] = hsv[2].coerceAtLeast(0.75f)
        return Color(android.graphics.Color.HSVToColor(hsv))
    }

    override fun onCleared() {
        player.release()
    }
}
