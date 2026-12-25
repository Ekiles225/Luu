package com.aura.music.data

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.async
import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.cipher.PlayerConfigRepository
import com.metrolist.innertubex.cipher.RemotePlayerConfigStore
import com.metrolist.innertubex.cipher.YouTubeCipherService
import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.innertubex.extraction.ContentHints
import com.metrolist.innertubex.extraction.ExtractedStream
import com.metrolist.innertubex.extraction.InnerTubeExtractor
import com.metrolist.innertubex.extraction.TokenProvider
import com.metrolist.innertubex.extraction.YtConfigParserImpl
import com.metrolist.innertubex.models.YouTubeClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.compression.ContentEncoding
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/**
 * Única puerta de entrada a YouTube Music. Toda la UI y el reproductor hablan con esta clase,
 * así que si algún día cambias de librería (o YouTube rompe algo) solo se toca este archivo.
 */
class YouTubeMusic(
    /** Pide streams SABR primero. Solo para pruebas: en uso normal YouTube elige el transporte. */
    private val preferSabr: Boolean = false,
    /** Genera PoTokens cuando YouTube los exige (en Android: BotGuard en un WebView). */
    private val tokenProvider: TokenProvider? = null,
    /** Fuerza un cliente de YouTube concreto (p. ej. "WEB_REMIX"). Solo para pruebas. */
    private val clientOverride: String? = null,
    /** Cliente HTTP compartido con el resto de la app (mismas conexiones a Google). */
    okHttp: okhttp3.OkHttpClient? = null,
) {
    /** Compartido con el reproductor SABR, que habla con YouTube con el mismo cliente. */
    val httpClient = HttpClient(OkHttp) {
        if (okHttp != null) engine { preconfigured = okHttp }
        install(ContentNegotiation) {
            json(Json { ignoreUnknownKeys = true; explicitNulls = false })
        }
        install(ContentEncoding) {
            gzip()
            deflate()
        }
        install(HttpTimeout) {
            requestTimeoutMillis = 30_000
            connectTimeoutMillis = 15_000
            socketTimeoutMillis = 30_000
        }
        expectSuccess = false
    }
    private val innerTube = InnerTube(httpClient)

    /**
     * Sesión de la cuenta de YouTube Music, separada de [innerTube]: el catálogo (inicio, búsqueda,
     * radios, biblioteca) va con tu cuenta, pero la extracción del audio sigue siendo anónima, así
     * la reproducción funciona igual con o sin sesión.
     */
    private val accountTube = InnerTube(httpClient).apply { useLoginForBrowse = true }
    @Volatile private var loggedIn = false
    val isLoggedIn: Boolean get() = loggedIn

    /** InnerTube para pedir catálogo: el de la cuenta si hay sesión. */
    private val catalog: InnerTube get() = if (loggedIn) accountTube else innerTube

    fun setLogin(session: AccountSession?) {
        if (session == null) {
            loggedIn = false
            accountTube.cookie = null
            accountTube.dataSyncId = null
            accountTube.visitorData = null
            return
        }
        accountTube.cookie = session.cookie
        accountTube.dataSyncId = session.dataSyncId
        accountTube.visitorData = session.visitorData
        loggedIn = accountTube.hasSapCookieAuth()
    }

    /** Nombre, correo y foto de la cuenta con sesión iniciada. */
    suspend fun accountInfo(): AccountInfo? {
        if (!loggedIn) return null
        val body = accountTube.accountMenu(YouTubeClient.WEB_REMIX).bodyAsText()
        val header = findAll(json.parseToJsonElement(body), "activeAccountHeaderRenderer").firstOrNull() ?: return null
        return AccountInfo(
            name = header.obj("accountName")?.arr("runs")?.joinRuns() ?: return null,
            handle = (header.obj("channelHandle") ?: header.obj("email"))?.arr("runs")?.joinRuns(),
            photoUrl = header.obj("accountPhoto")?.bestThumbnail(),
        )
    }

    /** Canciones que marcaste "Me gusta" en YouTube Music. */
    suspend fun likedSongs(): List<Song> {
        check(loggedIn)
        return browseAllSongs(accountTube, "FEmusic_liked_videos", login = true)
    }

    /**
     * Todas las canciones de una página de lista (playlist, álbum, Me gusta), siguiendo las
     * "continuaciones": YouTube entrega unas 100 por respuesta y el resto bajo demanda.
     */
    private suspend fun browseAllSongs(tube: InnerTube, browseId: String, login: Boolean): List<Song> {
        val songs = LinkedHashMap<String, Song>()
        var body = tube.browse(YouTubeClient.WEB_REMIX, browseId = browseId, setLogin = login).bodyAsText()
        repeat(MAX_LIST_PAGES) {
            val root = json.parseToJsonElement(body)
            // Solo la lista de canciones: debajo YouTube añade carruseles ("Más playlists"…) que
            // tienen sus propias continuaciones y no interesan.
            val lists = SONG_LIST_KEYS.flatMap { findAll(root, it) }
            val before = songs.size
            lists.flatMap { findAll(it, "musicResponsiveListItemRenderer") }
                .mapNotNull { parseListItem(it) ?: parseListItemFallback(it) }
                .forEach { songs.putIfAbsent(it.videoId, it) }
            if (it > 0 && songs.size == before) return songs.values.toList()
            val token = lists.firstNotNullOfOrNull { list ->
                findAll(list, "continuationCommand").firstNotNullOfOrNull { c -> c.str("token") }
                    ?: findAll(list, "nextContinuationData").firstNotNullOfOrNull { c -> c.str("continuation") }
            } ?: return songs.values.toList()
            body = tube.browse(YouTubeClient.WEB_REMIX, continuation = token, setLogin = login).bodyAsText()
        }
        return songs.values.toList()
    }

    /** Tus playlists (creadas y guardadas) en YouTube Music. */
    suspend fun accountPlaylists(): List<HomeItem.Collection> {
        check(loggedIn)
        val body = accountTube.browse(YouTubeClient.WEB_REMIX, browseId = "FEmusic_liked_playlists", setLogin = true).bodyAsText()
        return findAll(json.parseToJsonElement(body), "musicTwoRowItemRenderer")
            .mapNotNull { parseTwoRowItem(it) as? HomeItem.Collection }
            .filterNot { it.playlistId == "LM" || it.playlistId == "RDAMPLLM" } // "Me gusta" ya tiene su apartado
            .distinctBy { it.playlistId }
    }

    private val extractor: InnerTubeExtractor by lazy {
        val configStore = RemotePlayerConfigStore(httpClient, PlayerConfigRepository.disabled())
        val cipher = YouTubeCipherService(httpClient, configStore)
        InnerTubeExtractor(
            configParser = YtConfigParserImpl(httpClient, innerTube, configStore, cipherService = cipher),
            cipherService = cipher,
            innerTube = innerTube,
            tokenProvider = tokenProvider,
        )
    }

    private val json = Json { ignoreUnknownKeys = true }

    // ---------- Catálogo ----------

    suspend fun search(query: String): List<Song> {
        val body = catalog.search(YouTubeClient.WEB_REMIX, query = query, params = FILTER_SONGS).bodyAsText()
        return findAll(json.parseToJsonElement(body), "musicResponsiveListItemRenderer")
            .mapNotNull(::parseListItem)
            .distinctBy { it.videoId }
    }

    /**
     * Álbumes, sencillos y EPs que coinciden con la búsqueda (p. ej. al buscar un cantante).
     * Cada uno trae su playlistId (OLAK5uy_…), con el que se abre o descarga como cualquier lista.
     */
    suspend fun searchAlbums(query: String): List<HomeItem.Collection> {
        val body = catalog.search(YouTubeClient.WEB_REMIX, query = query, params = FILTER_ALBUMS).bodyAsText()
        return findAll(json.parseToJsonElement(body), "musicResponsiveListItemRenderer")
            .mapNotNull(::parseAlbumItem)
            .distinctBy { it.playlistId }
    }

    /** Artistas que coinciden con la búsqueda. */
    suspend fun searchArtists(query: String): List<ArtistRef> {
        val body = catalog.search(YouTubeClient.WEB_REMIX, query = query, params = FILTER_ARTISTS).bodyAsText()
        return findAll(json.parseToJsonElement(body), "musicResponsiveListItemRenderer").mapNotNull { item ->
            fun column(i: Int) = item.arr("flexColumns")?.getOrNull(i)
                ?.obj("musicResponsiveListItemFlexColumnRenderer")?.obj("text")?.arr("runs")?.joinRuns()
            ArtistRef(
                id = item.obj("navigationEndpoint")?.artistId() ?: return@mapNotNull null,
                name = column(0) ?: return@mapNotNull null,
                subtitle = column(1).orEmpty().substringAfter(" • "),
                thumbnailUrl = item.obj("thumbnail")?.obj("musicThumbnailRenderer")?.obj("thumbnail")?.bestThumbnail(),
            )
        }.distinctBy { it.id }
    }

    /** Lo que YouTube Music propone para completar [input]. */
    suspend fun suggestions(input: String): List<String> {
        val body = catalog.getSearchSuggestions(YouTubeClient.WEB_REMIX, input, loggedIn).bodyAsText()
        val root = json.parseToJsonElement(body)
        return (findAll(root, "searchSuggestionRenderer") + findAll(root, "historySuggestionRenderer"))
            .mapNotNull { it.obj("suggestion")?.arr("runs")?.joinRuns() }
            .distinct()
    }

    /** Página de un artista, con hasta diez discos por fila; el resto, con [completeArtist]. */
    suspend fun artist(id: String): ArtistPage {
        ensureVisitorData()
        val root = json.parseToJsonElement(
            catalog.browse(YouTubeClient.WEB_REMIX, browseId = id, setLogin = loggedIn).bodyAsText(),
        )
        val header = root.obj("header")?.let {
            it.obj("musicImmersiveHeaderRenderer") ?: it.obj("musicVisualHeaderRenderer") ?: it.obj("musicHeaderRenderer")
        } ?: error("Página de artista sin cabecera")
        // La primera lista (no carrusel) son sus canciones más escuchadas.
        val top = findAll(root, "musicShelfRenderer").firstOrNull()
        val shelves = findAll(root, "musicCarouselShelfRenderer")
        // Cada carrusel y, si hay más discos de los diez que trae, dónde pedir la discografía completa.
        val rows = shelves.mapNotNull { shelf ->
            val section = parseShelf(shelf) ?: return@mapNotNull null
            section to shelf.obj("header")?.let { findAll(it, "browseEndpoint") }
                ?.firstOrNull { it.str("browseId").orEmpty().startsWith("MPAD") }
        }
        return ArtistPage(
            name = header.obj("title")?.arr("runs")?.joinRuns() ?: error("Artista sin nombre"),
            subtitle = header.obj("monthlyListenerCount")?.arr("runs")?.joinRuns().orEmpty(),
            photoUrl = (header.obj("thumbnail") ?: header.obj("foregroundThumbnail"))
                ?.obj("musicThumbnailRenderer")?.obj("thumbnail")?.bestThumbnail(),
            topSongs = top?.let { findAll(it, "musicResponsiveListItemRenderer") }.orEmpty()
                .mapNotNull(::parseListItem).distinctBy { it.videoId },
            topPlaylistId = top?.obj("bottomEndpoint")?.obj("browseEndpoint")?.str("browseId")
                ?.takeIf { it.startsWith("VL") }?.removePrefix("VL"),
            sections = rows.map { it.first },
            related = shelves.flatMap { findAll(it, "musicTwoRowItemRenderer") }.mapNotNull { item ->
                ArtistRef(
                    id = item.obj("navigationEndpoint")?.artistId() ?: return@mapNotNull null,
                    name = item.obj("title")?.arr("runs")?.joinRuns() ?: return@mapNotNull null,
                    subtitle = item.obj("subtitle")?.arr("runs")?.joinRuns().orEmpty(),
                    thumbnailUrl = item.obj("thumbnailRenderer")?.obj("musicThumbnailRenderer")?.obj("thumbnail")?.bestThumbnail(),
                )
            }.distinctBy { it.id },
            more = rows.mapIndexedNotNull { i, (_, link) ->
                link?.str("browseId")?.let { i to (it to link.str("params")) }
            }.toMap(),
        )
    }

    /** La misma página con las discografías completas. */
    suspend fun completeArtist(page: ArtistPage): ArtistPage = coroutineScope {
        val full = page.more.mapValues { (_, link) ->
            async {
                runCatching { discography(link.first, link.second) }
                    .onFailure { if (it is CancellationException) throw it }.getOrNull().orEmpty()
            }
        }.mapValues { it.value.await() }
        page.copy(
            sections = page.sections.mapIndexed { i, section ->
                full[i]?.takeIf { it.size > section.items.size }?.let { section.copy(items = it) } ?: section
            },
            more = emptyMap(),
        )
    }

    private suspend fun discography(browseId: String, params: String?): List<HomeItem> {
        val body = catalog.browse(
            YouTubeClient.WEB_REMIX, browseId = browseId, params = params, setLogin = loggedIn,
        ).bodyAsText()
        return findAll(json.parseToJsonElement(body), "musicTwoRowItemRenderer").mapNotNull(::parseTwoRowItem).distinctBy { it.key }
    }

    /** Fila de la canción dentro de su propia radio: trae el título y los artistas con su página. */
    private suspend fun panelItem(videoId: String): JsonObject? {
        val body = catalog.next(YouTubeClient.WEB_REMIX, videoId = videoId, playlistId = "RDAMVM$videoId").bodyAsText()
        return findAll(json.parseToJsonElement(body), "playlistPanelVideoRenderer").firstOrNull { it.str("videoId") == videoId }
    }

    /** Quiénes cantan una canción, cada uno con su página. */
    suspend fun artistsOf(videoId: String): List<ArtistRef> =
        panelItem(videoId)?.obj("longBylineText")?.arr("runs").orEmpty().mapNotNull { run ->
            val id = run.obj("navigationEndpoint")?.artistId() ?: return@mapNotNull null
            ArtistRef(id, run.str("text") ?: return@mapNotNull null)
        }.distinctBy { it.id }

    /** Datos de una canción de la que solo se tiene el enlace. */
    suspend fun song(videoId: String): Song? = panelItem(videoId)?.let(::parsePanelItem)

    /** Título y portada de una playlist o álbum del que solo se tiene el enlace. */
    suspend fun collectionInfo(playlistId: String): HomeItem.Collection? {
        ensureVisitorData()
        val root = json.parseToJsonElement(
            catalog.browse(YouTubeClient.WEB_REMIX, browseId = "VL$playlistId", setLogin = loggedIn).bodyAsText(),
        )
        val header = (findAll(root, "musicResponsiveHeaderRenderer") + findAll(root, "musicDetailHeaderRenderer")).firstOrNull()
        if (header == null) {
            // Los álbumes no traen cabecera aquí: su nombre viene en la cola que arma YouTube.
            val queue = json.parseToJsonElement(catalog.next(YouTubeClient.WEB_REMIX, videoId = null, playlistId = playlistId).bodyAsText())
            val first = findAll(queue, "playlistPanelVideoRenderer").firstNotNullOfOrNull(::parsePanelItem) ?: return null
            val title = findAll(queue, "musicQueueHeaderRenderer").firstNotNullOfOrNull { it.obj("subtitle")?.arr("runs")?.joinRuns() }
            return HomeItem.Collection(playlistId, title ?: first.title, first.artist, first.thumbnailUrl)
        }
        return HomeItem.Collection(
            playlistId, header.obj("title")?.arr("runs")?.joinRuns() ?: return null,
            header.obj("subtitle")?.arr("runs")?.joinRuns().orEmpty(),
            header.obj("thumbnail")?.let { findAll(it, "thumbnail") }?.firstOrNull()?.bestThumbnail(),
        )
    }

    private fun JsonObject.artistId(): String? =
        obj("browseEndpoint")?.str("browseId")?.takeIf { it.startsWith("UC") }

    private fun parseAlbumItem(item: JsonObject): HomeItem.Collection? {
        val playlistId = findAll(item.obj("overlay") ?: return null, "watchPlaylistEndpoint")
            .firstNotNullOfOrNull { it.str("playlistId") } ?: return null
        val columns = item.arr("flexColumns") ?: return null
        fun column(i: Int) = columns.getOrNull(i)?.obj("musicResponsiveListItemFlexColumnRenderer")?.obj("text")?.arr("runs")?.joinRuns()
        return HomeItem.Collection(
            playlistId = playlistId,
            title = column(0) ?: return null,
            subtitle = column(1).orEmpty(),
            thumbnailUrl = item.obj("thumbnail")?.obj("musicThumbnailRenderer")?.obj("thumbnail")?.bestThumbnail(),
        )
    }

    /**
     * Página de inicio de YouTube Music. Sin [continuation] pide la primera página; con ella, la
     * siguiente (YouTube la entrega por partes según se baja).
     */
    suspend fun home(continuation: String? = null): HomePage {
        ensureVisitorData()
        val response = if (continuation == null) {
            catalog.browse(YouTubeClient.WEB_REMIX, browseId = "FEmusic_home", setLogin = loggedIn)
        } else {
            catalog.browse(YouTubeClient.WEB_REMIX, continuation = continuation, setLogin = loggedIn)
        }
        val root = json.parseToJsonElement(response.bodyAsText())
        val sections = findAll(root, "musicCarouselShelfRenderer").mapNotNull(::parseShelf)
        val next = findAll(root, "nextContinuationData").firstNotNullOfOrNull { it.str("continuation") }
        return HomePage(sections, next)
    }

    /** Canciones de una playlist, álbum o mix, tal como las encola YouTube Music. */
    suspend fun collection(playlistId: String): List<Song> {
        ensureVisitorData()
        // Playlists y álbumes: la página completa. Los mixes/radios (RD…) no tienen página fija:
        // para ellos (o si falla) se usa la cola que arma YouTube al reproducir, que trae ~25.
        if (!playlistId.startsWith("RDAMVM") && !playlistId.startsWith("RDEM") && !playlistId.startsWith("RDAT")) {
            runCatching { browseAllSongs(catalog, "VL$playlistId", login = loggedIn) }
                .getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        val body = catalog.next(YouTubeClient.WEB_REMIX, videoId = null, playlistId = playlistId).bodyAsText()
        return findAll(json.parseToJsonElement(body), "playlistPanelVideoRenderer")
            .mapNotNull(::parsePanelItem)
            .distinctBy { it.videoId }
    }

    // Sin un "visitorData" YouTube no entrega las páginas siguientes del inicio.
    private val visitorMutex = Mutex()

    private suspend fun ensureVisitorData() {
        val tube = catalog
        if (tube.visitorData != null) return
        visitorMutex.withLock {
            if (tube.visitorData == null) {
                runCatching { tube.fetchFreshVisitorData() }.getOrNull()?.let { tube.visitorData = it }
            }
        }
    }

    /** "Radio" de una canción: la cola que YouTube Music arma automáticamente a partir de ella. */
    suspend fun radio(videoId: String): List<Song> {
        val body = catalog.next(YouTubeClient.WEB_REMIX, videoId = videoId, playlistId = "RDAMVM$videoId").bodyAsText()
        return findAll(json.parseToJsonElement(body), "playlistPanelVideoRenderer")
            .mapNotNull(::parsePanelItem)
            .distinctBy { it.videoId }
    }

    // ---------- Audio ----------

    private data class CachedStream(val stream: ExtractedStream, val validUntil: Instant)

    private val streamCache = LinkedHashMap<String, CachedStream>()
    private val inFlight = HashMap<String, CompletableDeferred<ExtractedStream>>()
    private val cacheLock = Any()

    /**
     * Devuelve una URL de audio reproducible. Cachea por videoId hasta poco antes de que caduque
     * y une peticiones simultáneas de la misma canción (precarga + reproducción) en una sola.
     */
    suspend fun resolveStream(videoId: String): ExtractedStream {
        val waiter: CompletableDeferred<ExtractedStream>
        val owner: Boolean
        synchronized(cacheLock) {
            streamCache[videoId]?.takeIf { Clock.System.now() < it.validUntil }?.let { return it.stream }
            val existing = inFlight[videoId]
            owner = existing == null
            waiter = existing ?: CompletableDeferred<ExtractedStream>().also { inFlight[videoId] = it }
        }
        if (!owner) return waiter.await()

        val result = runCatching { extractStream(videoId) }
        synchronized(cacheLock) {
            inFlight.remove(videoId)
            result.getOrNull()?.let { stream ->
                val expiry = stream.expiresAt ?: (Clock.System.now() + 60.minutes)
                streamCache[videoId] = CachedStream(stream, expiry - 2.minutes)
                while (streamCache.size > MAX_CACHED_STREAMS) streamCache.remove(streamCache.keys.first())
            }
        }
        result.fold(waiter::complete, waiter::completeExceptionally)
        return result.getOrThrow()
    }

    fun invalidateStream(videoId: String) {
        synchronized(cacheLock) { streamCache.remove(videoId) }
    }

    /** Tipos de conexión que YouTube cortó hace poco, y hasta cuándo evitarlos. */
    private val rejectedProfiles = HashMap<String, Long>()

    /**
     * YouTube dejó de servir [stream] a medias (pide una verificación que esa conexión no tiene).
     * Insistir no sirve: durante un rato se usan las demás, también para lo que ya estaba resuelto.
     */
    private fun rejectStream(stream: ExtractedStream) {
        synchronized(cacheLock) {
            rejectedProfiles[stream.profileId] = System.currentTimeMillis() + REJECTED_MS
            streamCache.values.removeAll { it.stream.profileId == stream.profileId }
        }
    }

    /** Descarta la conexión de [stream] y consigue la misma canción por otra; null si no hay más. */
    suspend fun replaceStream(videoId: String, stream: ExtractedStream): ExtractedStream? {
        rejectStream(stream)
        return resolveStream(videoId).takeIf { it.profileId != stream.profileId }
    }

    private fun excludedProfiles(): Set<String> = synchronized(cacheLock) {
        rejectedProfiles.values.removeAll { it < System.currentTimeMillis() }
        rejectedProfiles.keys.toSet()
    }

    /**
     * Devuelve el stream que elija InnerTubeX: una URL directa o una sesión SABR
     * (`stream.sabrBootstrap != null`), que el reproductor lee con [com.aura.music.player.SabrDataSource].
     */
    private suspend fun extractStream(videoId: String): ExtractedStream {
        val excluded = if (clientOverride == null) excludedProfiles() else emptySet()
        if (excluded.isEmpty()) return extractStream(videoId, excluded)
        return try {
            extractStream(videoId, excluded)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Sin alternativa: mejor lo descartado que nada, y sin repetir esta espera en cada canción.
            synchronized(cacheLock) { rejectedProfiles.clear() }
            extractStream(videoId, emptySet())
        }
    }

    private suspend fun extractStream(videoId: String, excluded: Set<String>): ExtractedStream {
        repeat(MAX_ATTEMPTS) { attempt ->
            try {
                extractor.extract(
                    videoId = videoId,
                    hints = ContentHints(wantVideo = false, sabrFirst = preferSabr, playbackClientOverrideId = clientOverride),
                    excludedClients = excluded,
                    audioQuality = AudioQuality.HIGH,
                )?.let { return it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // La primera extracción de la sesión a veces falla mientras la librería descarga
                // y prepara el reproductor de YouTube; un segundo intento suele funcionar.
                if (attempt == MAX_ATTEMPTS - 1) throw e
            }
        }
        throw StreamUnavailableException(videoId)
    }

    fun close() {
        innerTube.close()
        accountTube.close()
        httpClient.close()
    }

    // ---------- Parseo de JSON ----------
    // InnerTube devuelve árboles JSON enormes y cambiantes. En vez de modelar toda la estructura,
    // buscamos los "renderers" que nos interesan donde estén: sobrevive mejor a cambios de YouTube.

    private fun parseListItem(item: JsonObject): Song? {
        val columns = item.arr("flexColumns") ?: return null
        val titleRuns = columns.getOrNull(0)?.obj("musicResponsiveListItemFlexColumnRenderer")?.obj("text")?.arr("runs")
        val subtitleRuns = columns.getOrNull(1)?.obj("musicResponsiveListItemFlexColumnRenderer")?.obj("text")?.arr("runs")
        val videoId = item.obj("playlistItemData")?.str("videoId")
            ?: titleRuns?.firstOrNull()?.obj("navigationEndpoint")?.obj("watchEndpoint")?.str("videoId")
            ?: return null
        val title = titleRuns?.joinRuns() ?: return null
        val parts = subtitleRuns?.joinRuns()?.split(" • ").orEmpty()
        return Song(
            videoId = videoId,
            title = title,
            artist = parts.firstOrNull().orEmpty(),
            thumbnailUrl = item.obj("thumbnail")?.obj("musicThumbnailRenderer")?.obj("thumbnail")?.bestThumbnail(),
            durationText = parts.lastOrNull()?.takeIf { DURATION.matches(it) },
        )
    }

    private fun parseShelf(shelf: JsonObject): HomeSection? {
        val title = shelf.obj("header")?.obj("musicCarouselShelfBasicHeaderRenderer")
            ?.obj("title")?.arr("runs")?.joinRuns() ?: return null
        val items = shelf.arr("contents").orEmpty().mapNotNull { content ->
            content.obj("musicTwoRowItemRenderer")?.let(::parseTwoRowItem)
                ?: content.obj("musicResponsiveListItemRenderer")?.let { parseListItem(it) ?: parseListItemFallback(it) }
                    ?.let(HomeItem::SongItem)
        }.distinctBy { it.key }
        return HomeSection(title, items).takeIf { items.isNotEmpty() }
    }

    /** Tarjeta cuadrada: una canción/vídeo, o una colección con su botón de reproducir. */
    private fun parseTwoRowItem(item: JsonObject): HomeItem? {
        val title = item.obj("title")?.arr("runs")?.joinRuns() ?: return null
        val subtitle = item.obj("subtitle")?.arr("runs")?.joinRuns().orEmpty()
        val thumbnail = item.obj("thumbnailRenderer")?.obj("musicThumbnailRenderer")?.obj("thumbnail")?.bestThumbnail()
        item.obj("navigationEndpoint")?.obj("watchEndpoint")?.str("videoId")?.let { videoId ->
            return HomeItem.SongItem(Song(videoId, title, subtitle.substringBefore(" • "), thumbnail))
        }
        val play = findAll(item.obj("thumbnailOverlay") ?: return null, "watchPlaylistEndpoint").firstOrNull()?.str("playlistId")
            ?: findAll(item.obj("thumbnailOverlay")!!, "watchEndpoint").firstOrNull()?.str("playlistId")
            ?: return null // artistas y otras páginas sin botón de reproducir
        return HomeItem.Collection(play, title, subtitle, thumbnail)
    }

    /** Algunas filas solo traen el videoId en el botón de play que aparece sobre la portada. */
    private fun parseListItemFallback(item: JsonObject): Song? {
        val videoId = findAll(item.obj("overlay") ?: return null, "watchEndpoint").firstOrNull()?.str("videoId") ?: return null
        val columns = item.arr("flexColumns") ?: return null
        fun column(i: Int) = columns.getOrNull(i)?.obj("musicResponsiveListItemFlexColumnRenderer")?.obj("text")?.arr("runs")?.joinRuns()
        return Song(
            videoId = videoId,
            title = column(0) ?: return null,
            artist = column(1)?.substringBefore(" • ").orEmpty(),
            thumbnailUrl = item.obj("thumbnail")?.obj("musicThumbnailRenderer")?.obj("thumbnail")?.bestThumbnail(),
        )
    }

    private fun parsePanelItem(item: JsonObject): Song? {
        val videoId = item.str("videoId") ?: return null
        return Song(
            videoId = videoId,
            title = item.obj("title")?.arr("runs")?.joinRuns() ?: return null,
            artist = (item.obj("shortBylineText") ?: item.obj("longBylineText"))
                ?.arr("runs")?.joinRuns()?.substringBefore(" • ").orEmpty(),
            thumbnailUrl = item.obj("thumbnail")?.bestThumbnail(),
            durationText = item.obj("lengthText")?.arr("runs")?.joinRuns(),
        )
    }

    private fun findAll(root: JsonElement, key: String): List<JsonObject> {
        val out = mutableListOf<JsonObject>()
        fun walk(e: JsonElement) {
            when (e) {
                is JsonObject -> e.forEach { (k, v) -> if (k == key && v is JsonObject) out += v else walk(v) }
                is JsonArray -> e.forEach(::walk)
                else -> Unit
            }
        }
        walk(root)
        return out
    }

    private fun JsonElement.obj(key: String) = (this as? JsonObject)?.get(key) as? JsonObject
    private fun JsonElement.arr(key: String) = (this as? JsonObject)?.get(key) as? JsonArray
    private fun JsonElement.str(key: String) = ((this as? JsonObject)?.get(key) as? JsonPrimitive)?.contentOrNull
    private fun JsonArray.joinRuns() = mapNotNull { it.str("text") }.joinToString("").takeIf { it.isNotBlank() }
    private fun JsonObject.bestThumbnail() = arr("thumbnails")?.lastOrNull()?.str("url")

    class StreamUnavailableException(videoId: String) : Exception("No playable stream for $videoId")

    private companion object {
        /** Parámetro de búsqueda de YouTube Music para "solo canciones". */
        const val FILTER_SONGS = "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"
        /** Mismo parámetro, para "solo álbumes" (incluye sencillos y EPs). */
        const val FILTER_ALBUMS = "EgWKAQIYAWoKEAkQBRAKEAMQBA%3D%3D"
        /** Y para "solo artistas". */
        const val FILTER_ARTISTS = "EgWKAQIgAWoKEAkQBRAKEAMQBA%3D%3D"
        const val MAX_ATTEMPTS = 2
        const val REJECTED_MS = 30 * 60_000L
        const val MAX_LIST_PAGES = 30
        val SONG_LIST_KEYS = listOf(
            "musicPlaylistShelfRenderer", "musicShelfRenderer",
            "musicPlaylistShelfContinuation", "musicShelfContinuation", "appendContinuationItemsAction",
        )
        const val MAX_CACHED_STREAMS = 64
        val DURATION = Regex("""\d{1,2}(:\d{2}){1,2}""")
    }
}
