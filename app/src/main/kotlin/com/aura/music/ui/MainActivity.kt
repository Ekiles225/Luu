package com.aura.music.ui


import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.DisposableEffect
import android.content.Intent
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.derivedStateOf
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.scaleIn
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.runtime.State
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.clickable
import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlinx.coroutines.launch
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.Column
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aura.music.R
import com.aura.music.ui.theme.AuraTheme

private enum class Tab { Home, Search, Library }

/** Lo que se ve: una pestaña o, dentro de Biblioteca, el detalle de una playlist (si no, -1). */
private data class Screen(val tab: Tab, val playlistId: Long)

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFrom(intent)
    }

    /** Enlace abierto con Luu, o texto que otra app le comparte. */
    private fun openFrom(intent: Intent) {
        val text = when (intent.action) {
            Intent.ACTION_VIEW -> intent.dataString
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            else -> null
        } ?: return
        vm.openLink(text)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) {
            registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
                .launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        // Al girar la pantalla o volver desde Recientes no se abre otra vez el mismo enlace.
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) openFrom(intent)

        setContent {
            val accent by vm.accent.collectAsStateWithLifecycle()
            val playerState by vm.player.state.collectAsStateWithLifecycle()
            val favoriteIds by vm.favoriteIds.collectAsStateWithLifecycle()
            val downloads by vm.downloads.collectAsStateWithLifecycle()
            val lyricsOpen by vm.lyricsOpen.collectAsStateWithLifecycle()
            val lyrics by vm.lyrics.collectAsStateWithLifecycle()
            val pages by vm.pages.collectAsStateWithLifecycle()
            var expandedSaved by rememberSaveable { mutableStateOf(false) }
            val sheet = rememberPlayerSheetState(expandedSaved) { expandedSaved = it }
            var tab by rememberSaveable { mutableStateOf(Tab.Home) }
            // Playlist abierta (pantalla de detalle por encima de la Biblioteca), o -1.
            var openPlaylist by rememberSaveable { mutableStateOf(-1L) }
            val snackbar = remember { SnackbarHostState() }
            val hasSong = playerState.song != null

            LaunchedEffect(Unit) {
                vm.messages.collect { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(it) }
            }

            LaunchedEffect(Unit) { vm.expandPlayer.collect { sheet.expand() } }

            AuraTheme(accent) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                sheet.heightPx = constraints.maxHeight.toFloat()
                // El avance de la hoja se lee solo al dibujar; aquí, solo cuando cambia de estado.
                val playerShown by remember { derivedStateOf { sheet.progress.value > 0f } }
                val playerCovers by remember { derivedStateOf { sheet.progress.value >= 1f } }
                val tabStates = rememberSaveableStateHolder()
                val glassBackdrop = rememberGlassBackdrop()
                val dock = rememberDockState()
                val dockCollapse = dock.animatedCollapse()
                // Una pantalla nueva siempre empieza con la barra completa.
                LaunchedEffect(tab, openPlaylist, pages.lastOrNull()?.uid) { dock.expand() }
                val tabsUncovered = remember { { !playerCovers && pages.isEmpty() } }
                CompositionLocalProvider(LocalGlassBackdrop provides glassBackdrop, LocalTabsUncovered provides tabsUncovered) {
                Box(
                    Modifier.fillMaxSize()
                        // Con el reproductor completo encima no se dibuja nada de esto (ni su desenfoque).
                        .drawWithContent { if (!playerCovers) drawContent() }
                        // Al subir el reproductor, la app se aleja como una tarjeta.
                        .graphicsLayer {
                            val p = sheet.progress.value.coerceIn(0f, 1f)
                            scaleX = 1f - 0.07f * p
                            scaleY = scaleX
                            if (p > 0f) {
                                shape = RoundedCornerShape(28.dp)
                                clip = true
                            }
                        }
                        .drawWithContent {
                            drawContent()
                            val p = sheet.progress.value.coerceIn(0f, 1f)
                            if (p > 0f) drawRect(Color.Black, alpha = 0.4f * p)
                        }
                        .background(MaterialTheme.colorScheme.background),
                ) {
                    // Todo el contenido pasa por debajo de la barra y el mini reproductor de vidrio.
                    Box(Modifier.fillMaxSize().nestedScroll(dock).glassBackdropSource(glassBackdrop)) {
                        // La pantalla de debajo se corre y se oscurece mientras entra el álbum, con el
                        // mismo muelle. Solo se transforma la capa: no se vuelve a medir ni componer.
                        val covered = animateFloatAsState(
                            if (pages.isNotEmpty()) 1f else 0f, pushSpring(0.0005f), label = "covered",
                        )
                        val hidden by remember { derivedStateOf { covered.value >= 1f } }
                        AnimatedContent(
                            targetState = Screen(tab, if (tab == Tab.Library) openPlaylist else -1L),
                            modifier = Modifier
                                .drawWithContent { if (!hidden) drawContent() } // tapada del todo: no se dibuja
                                .graphicsLayer { translationX = -size.width * PUSH_PARALLAX * covered.value }
                                // Un velo encima cuesta menos que hacer translúcida toda la pantalla.
                                .drawWithContent {
                                    drawContent()
                                    val c = covered.value.coerceIn(0f, 1f)
                                    if (c > 0f) drawRect(Color.Black, alpha = (1f - PUSH_DIM) * c)
                                },
                            transitionSpec = {
                                val transform = when {
                                    // Entre pestañas: fundido corto, sin recorrido.
                                    targetState.tab != initialState.tab ->
                                        (fadeIn(tween(200)) + scaleIn(tween(240), initialScale = 0.98f)) togetherWith fadeOut(tween(110))
                                    // Abrir: entra desde la derecha y la anterior se queda atrás.
                                    targetState.playlistId != -1L ->
                                        slideInHorizontally(pushSpring(IntOffset.VisibilityThreshold)) { it } togetherWith
                                            (slideOutHorizontally(pushSpring(IntOffset.VisibilityThreshold)) { -(it * PUSH_PARALLAX).toInt() } +
                                                fadeOut(pushSpring(), targetAlpha = PUSH_DIM))
                                    // Volver: el mismo camino al revés.
                                    else ->
                                        (slideInHorizontally(pushSpring(IntOffset.VisibilityThreshold)) { -(it * PUSH_PARALLAX).toInt() } +
                                            fadeIn(pushSpring(), initialAlpha = PUSH_DIM)) togetherWith
                                            slideOutHorizontally(pushSpring(IntOffset.VisibilityThreshold)) { it }
                                }
                                // El detalle siempre va por encima de la lista, al entrar y al salir.
                                transform.apply { targetContentZIndex = if (targetState.playlistId != -1L) 1f else 0f }
                            },
                            label = "screens",
                        ) { screen ->
                            if (screen.playlistId != -1L) {
                                PlaylistScreen(vm, screen.playlistId, hasSong, onBack = { openPlaylist = -1L })
                            } else {
                                // Cada pestaña recuerda dónde la dejaste (posición de la lista, sección…).
                                tabStates.SaveableStateProvider(screen.tab.name) {
                                    when (screen.tab) {
                                        Tab.Home -> HomeScreen(vm, bottomInset = hasSong)
                                        Tab.Search -> SearchScreen(vm, bottomInset = hasSong)
                                        Tab.Library -> LibraryScreen(vm, hasSong, onOpenPlaylist = { openPlaylist = it })
                                    }
                                }
                            }
                        }

                        // Artistas, álbumes y playlists de YouTube: por encima de la pestaña actual.
                        PageStack(vm, pages, hasSong)
                    }

                    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding()) {
                        SnackbarHost(snackbar, Modifier.align(Alignment.CenterHorizontally))
                        BottomDock(dockCollapse, mini = {
                        MiniPlayerSlot(
                            visible = hasSong,
                            // Se desvanece y sube un poco mientras se abre el reproductor completo.
                            modifier = Modifier.graphicsLayer {
                                val progress = sheet.progress.value
                                alpha = (1f - progress * 2.5f).coerceIn(0f, 1f)
                                translationY = -progress * 120f
                            }.sheetDrag(sheet),
                        ) { MiniPlayer(playerState, vm.player, dockCollapse, onExpand = sheet::expand) }
                        }, nav = {
                        GlassNavBar(selected = tab.ordinal, dockCollapse, compact = dock.compact, onExpand = dock::expand) {
                            NavItem(tab == Tab.Home, Icons.Rounded.Home, stringResource(R.string.tab_home)) { vm.closeAllPages(); tab = Tab.Home }
                            NavItem(tab == Tab.Search, Icons.Rounded.Search, stringResource(R.string.tab_search)) { vm.closeAllPages(); tab = Tab.Search }
                            NavItem(tab == Tab.Library, Icons.Rounded.LibraryMusic, stringResource(R.string.tab_library)) {
                                // Tocar Biblioteca estando en ella vuelve a la lista principal.
                                vm.closeAllPages()
                                if (tab == Tab.Library) openPlaylist = -1L
                                tab = Tab.Library
                            }
                        }
                        })
                    }
                }
                }

                // Reproductor completo: se desliza desde abajo siguiendo al dedo.
                if (hasSong && playerShown) {
                    Box(
                        Modifier.fillMaxSize()
                            .graphicsLayer {
                                val progress = sheet.progress.value.coerceIn(0f, 1f)
                                val corner = 28.dp * (1f - progress)
                                translationY = (1f - progress) * size.height
                                shape = RoundedCornerShape(topStart = corner, topEnd = corner)
                                clip = true
                            }
                            .sheetDrag(sheet),
                    ) {
                    val song = playerState.song
                    FullPlayer(
                        playerState, vm.player,
                        isFavorite = song != null && song.videoId in favoriteIds,
                        onToggleFavorite = { song?.let(vm::toggleFavorite) },
                        onAddToPlaylist = { song?.let(vm::requestAddToPlaylist) },
                        download = song?.let { downloads[it.videoId] },
                        // Ya descargada: solo avisa (se quita desde Biblioteca › Descargas, sin sustos).
                        onDownload = { song?.let { vm.download(listOf(it)) } },
                        lyricsOpen = lyricsOpen,
                        lyrics = lyrics,
                        onToggleLyrics = vm::toggleLyrics,
                        onRetryLyrics = vm::retryLyrics,
                        onCollapse = sheet::collapse,
                        vm = vm,
                    )
                    }
                }
                }

                AddToPlaylistDialog(vm)
                UpdateDialog(vm)
                ArtistChoiceDialog(vm)
                ReportDialog(vm)

                val expanded = sheet.isExpanded
                BackHandler(enabled = expanded) { sheet.collapse() }
                BackHandler(enabled = !expanded && tab == Tab.Library && openPlaylist != -1L) { openPlaylist = -1L }
                // Atrás desde Buscar o Biblioteca vuelve a Inicio; desde Inicio sale de la app.
                BackHandler(enabled = !expanded && tab != Tab.Home && !(tab == Tab.Library && openPlaylist != -1L)) { tab = Tab.Home }
                BackHandler(enabled = !expanded && pages.isNotEmpty()) { vm.closePage() }

                // Inicio de sesión de YouTube Music: por encima de todo (y su "atrás" manda).
                val loginOpen by vm.loginOpen.collectAsStateWithLifecycle()
                ModalSlot(visible = loginOpen) { LoginScreen(onDone = vm::onLoggedIn, onClose = vm::closeLogin) }
            }
        }
    }
}

/** Una página de la pila: [away] va de 1 (fuera, a la derecha) a 0 (en su sitio). */
private class PageEntry(page: DetailPage) {
    val uid = page.uid
    var page by mutableStateOf(page)
    var leaving by mutableStateOf(false)
    val away = Animatable(1f)
}

/**
 * Pila de páginas: cada una entra desde la derecha sobre la anterior y sale por el mismo lado. La
 * de debajo sigue viva, solo que sin dibujarse: al volver ya está hecha y la animación no se corta.
 */
@androidx.compose.runtime.Composable
private fun PageStack(vm: MainViewModel, pages: List<DetailPage>, hasSong: Boolean) {
    val entries = remember { mutableStateListOf<PageEntry>() }
    val states = rememberSaveableStateHolder()
    LaunchedEffect(pages) {
        entries.forEach { entry ->
            val page = pages.find { it.uid == entry.uid }
            if (page != null) entry.page = page else entry.leaving = true
        }
        pages.forEach { page -> if (entries.none { it.uid == page.uid }) entries += PageEntry(page) }
    }
    // De las que quedan muy abajo solo se guarda por dónde ibas.
    val firstAlive = entries.size - 3
    entries.forEachIndexed { i, entry ->
        key(entry.uid) {
            LaunchedEffect(entry.leaving) {
                entry.away.animateTo(if (entry.leaving) 1f else 0f, pushSpring(0.0005f))
                if (entry.leaving) {
                    entries.remove(entry)
                    states.removeState(entry.uid)
                }
            }
            if (i >= firstAlive) {
                val above = entries.getOrNull(i + 1)
                Box(
                    Modifier.fillMaxSize()
                        // Todo se lee al dibujar: moverla no vuelve a componer ni a medir nada.
                        .drawWithContent { if (above == null || above.away.value > 0f) drawContent() }
                        .graphicsLayer {
                            val covered = if (above == null) 0f else 1f - above.away.value
                            translationX = size.width * (entry.away.value - PUSH_PARALLAX * covered)
                        }
                        .drawWithContent {
                            drawContent()
                            val covered = if (above == null) 0f else 1f - above.away.value
                            if (covered > 0f) drawRect(Color.Black, alpha = ((1f - PUSH_DIM) * covered).coerceIn(0f, 1f))
                        }
                        .pointerInput(Unit) {}, // los toques no pasan a la página de debajo
                ) {
                    states.SaveableStateProvider(entry.uid) {
                        when (val page = entry.page) {
                            is ArtistView -> ArtistScreen(vm, page, hasSong, onBack = vm::closePage)
                            is CollectionView -> CollectionScreen(vm, page, hasSong, onBack = vm::closePage)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Barra de pestañas flotante de vidrio líquido, con la píldora que fluye entre pestañas. Encogida
 * queda en un círculo con el icono de la pestaña actual; tocarlo la devuelve a su tamaño.
 */
@androidx.compose.runtime.Composable
private fun GlassNavBar(
    selected: Int,
    collapse: State<Float>,
    compact: Boolean,
    onExpand: () -> Unit,
    content: @androidx.compose.runtime.Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    val c = collapse.value.coerceIn(0f, 1f)
    val inner = NavItemWidth * Tab.entries.size
    val height = lerp(NavBarHeight, DockCompactHeight, c)
    val width = lerp(inner + 12.dp, DockCompactHeight, c)
    Box(Modifier.size(width, height).liquidGlass(height / 2)) {
        // Las pestañas conservan su tamaño y se corren hasta dejar la elegida en el centro del círculo.
        val shift = lerp(6.dp, DockCompactHeight / 2 - NavItemWidth * (selected + 0.5f), c)
        Box(
            Modifier.wrapContentWidth(Alignment.Start, unbounded = true)
                .offset { IntOffset(shift.roundToPx(), 0) }
                .width(inner).fillMaxHeight().padding(vertical = 6.dp)
                .then(if (compact) Modifier.clearAndSetSemantics {} else Modifier),
        ) {
            LiquidPill(selected, Modifier.matchParentSize().graphicsLayer { alpha = 1f - c })
            Row(Modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically, content = content)
        }
        if (compact) {
            val label = stringResource(R.string.show_tabs)
            Box(Modifier.matchParentSize().clickable(onClickLabel = label, role = Role.Button, onClick = onExpand).semantics { contentDescription = label })
        }
    }
}

private val NavItemWidth = 64.dp

/**
 * Indicador "líquido": cada borde de la píldora sigue su propio resorte. El borde que va
 * delante es rápido y el de atrás se queda arrastrando, así la píldora se estira hacia la
 * pestaña nueva y luego se recoge; mientras está estirada se aplana un poco, como una gota.
 */
@androidx.compose.runtime.Composable
private fun LiquidPill(selected: Int, modifier: Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    // Bordes medidos en anchos de pestaña.
    val start = remember { Animatable(selected.toFloat()) }
    val end = remember { Animatable(selected + 1f) }
    LaunchedEffect(selected) {
        val forward = selected > start.value
        val lead = spring<Float>(dampingRatio = 0.62f, stiffness = 650f)
        val trail = spring<Float>(dampingRatio = 0.78f, stiffness = 180f)
        launch { start.animateTo(selected.toFloat(), if (forward) trail else lead) }
        launch { end.animateTo(selected + 1f, if (forward) lead else trail) }
    }
    Canvas(modifier) {
        val item = NavItemWidth.toPx()
        var x0 = start.value * item
        var x1 = end.value * item
        // Los rebotes nunca la dejan más estrecha que un 70 % de la pestaña.
        val minW = item * 0.7f
        if (x1 - x0 < minW) { val c = (x0 + x1) / 2; x0 = c - minW / 2; x1 = c + minW / 2 }
        val stretch = ((x1 - x0) / item - 1f).coerceAtLeast(0f)
        val h = size.height / (1f + 0.32f * stretch)
        val top = (size.height - h) / 2
        val r = CornerRadius(h / 2)
        val topLeft = Offset(x0, top)
        val pillSize = Size(x1 - x0, h)
        drawRoundRect(accent.copy(alpha = 0.24f), topLeft, pillSize, r)
        // Brillo de vidrio: más claro arriba, como luz sobre una gota.
        drawRoundRect(
            Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.16f), Color.Transparent), startY = top, endY = top + h),
            topLeft, pillSize, r,
        )
        drawRoundRect(
            Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.35f), Color.White.copy(alpha = 0.06f)), startY = top, endY = top + h),
            topLeft, pillSize, r, style = Stroke(1.dp.toPx()),
        )
    }
}

@androidx.compose.runtime.Composable
private fun androidx.compose.foundation.layout.RowScope.NavItem(
    selected: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    val accent = MaterialTheme.colorScheme.primary
    val tint by animateColorAsState(if (selected) accent else Color.White.copy(alpha = 0.75f), label = "tint")
    // El icono elegido "salta" un poco al llegar la píldora.
    val scale by animateFloatAsState(
        if (selected) 1.12f else 1f,
        spring(dampingRatio = 0.45f, stiffness = 400f),
        label = "scale",
    )
    Box(
        Modifier.width(NavItemWidth).fillMaxHeight()
            .clip(RoundedCornerShape(50))
            .selectable(selected = selected, role = Role.Tab, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        // Sin texto: el nombre queda para TalkBack.
        Icon(icon, label, tint = tint, modifier = Modifier.size(26.dp).graphicsLayer { scaleX = scale; scaleY = scale })
    }
}

/** Pantalla modal: sube desde abajo y baja al cerrarse. */
@androidx.compose.runtime.Composable
private fun ModalSlot(visible: Boolean, content: @androidx.compose.runtime.Composable () -> Unit) =
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(pushSpring(IntOffset.VisibilityThreshold)) { it },
        exit = slideOutVertically(pushSpring(IntOffset.VisibilityThreshold)) { it },
    ) { content() }

// Fuera de cualquier Column/Row: así se usa el AnimatedVisibility general y no el de ColumnScope.
@androidx.compose.runtime.Composable
private fun MiniPlayerSlot(visible: Boolean, modifier: Modifier, content: @androidx.compose.runtime.Composable () -> Unit) =
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically { it },
        exit = slideOutVertically { it },
        modifier = modifier,
    ) { content() }
