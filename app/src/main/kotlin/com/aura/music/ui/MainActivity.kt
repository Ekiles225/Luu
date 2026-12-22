package com.aura.music.ui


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

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) {
            registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
                .launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        setContent {
            val accent by vm.accent.collectAsStateWithLifecycle()
            val playerState by vm.player.state.collectAsStateWithLifecycle()
            val favoriteIds by vm.favoriteIds.collectAsStateWithLifecycle()
            val downloads by vm.downloads.collectAsStateWithLifecycle()
            val lyricsOpen by vm.lyricsOpen.collectAsStateWithLifecycle()
            val lyrics by vm.lyrics.collectAsStateWithLifecycle()
            val collection by vm.collection.collectAsStateWithLifecycle()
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

            AuraTheme(accent) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                sheet.heightPx = constraints.maxHeight.toFloat()
                val progress = sheet.progress.value.coerceIn(0f, 1f)
                val glassBackdrop = rememberGlassBackdrop()
                CompositionLocalProvider(LocalGlassBackdrop provides glassBackdrop) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    // Todo el contenido pasa por debajo de la barra y el mini reproductor de vidrio.
                    Box(Modifier.fillMaxSize().glassBackdropSource(glassBackdrop)) {
                        AnimatedContent(
                            targetState = Triple(tab, openPlaylist, Unit),
                            transitionSpec = {
                                val intoDetail = targetState.second != -1L && initialState.second == -1L
                                val outOfDetail = targetState.second == -1L && initialState.second != -1L
                                // Entre pestañas: un leve desplazamiento hacia el lado de la pestaña elegida.
                                val dir = targetState.first.ordinal.compareTo(initialState.first.ordinal)
                                when {
                                    intoDetail -> slideInHorizontally(auraSpring()) { it } togetherWith fadeOut(tween(200))
                                    outOfDetail -> fadeIn(tween(250)) togetherWith slideOutHorizontally(auraSpring()) { it }
                                    dir != 0 -> (fadeIn(tween(220, delayMillis = 60)) + slideInHorizontally(auraSpring()) { it / 10 * dir }) togetherWith
                                        (fadeOut(tween(120)) + slideOutHorizontally(auraSpring()) { -it / 10 * dir })
                                    else -> fadeIn() togetherWith fadeOut()
                                }
                            },
                            label = "screens",
                        ) { (t, playlistId) ->
                            when {
                                t == Tab.Home -> HomeScreen(vm, bottomInset = hasSong)
                                t == Tab.Search -> SearchScreen(vm, bottomInset = hasSong)
                                playlistId != -1L -> PlaylistScreen(vm, playlistId, hasSong, onBack = { openPlaylist = -1L })
                                else -> LibraryScreen(vm, hasSong, onOpenPlaylist = { openPlaylist = it })
                            }
                        }

                        // Álbum o playlist de YouTube abierta: por encima de la pestaña actual.
                        var lastCollection by remember { mutableStateOf(collection) }
                        if (collection != null) lastCollection = collection
                        OverlaySlot(visible = collection != null) {
                            lastCollection?.let { CollectionScreen(vm, it, hasSong, onBack = vm::closeCollection) }
                        }

                    }

                    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding()) {
                        SnackbarHost(snackbar, Modifier.align(Alignment.CenterHorizontally))
                        MiniPlayerSlot(
                            visible = hasSong,
                            // Se desvanece y sube un poco mientras se abre el reproductor completo.
                            modifier = Modifier.graphicsLayer {
                                alpha = (1f - progress * 2.5f).coerceIn(0f, 1f)
                                translationY = -progress * 120f
                            }.sheetDrag(sheet),
                        ) { MiniPlayer(playerState, vm.player, onExpand = sheet::expand) }

                        GlassNavBar(selected = tab.ordinal) {
                            NavItem(tab == Tab.Home, Icons.Rounded.Home, stringResource(R.string.tab_home)) { vm.closeCollection(); tab = Tab.Home }
                            NavItem(tab == Tab.Search, Icons.Rounded.Search, stringResource(R.string.tab_search)) { vm.closeCollection(); tab = Tab.Search }
                            NavItem(tab == Tab.Library, Icons.Rounded.LibraryMusic, stringResource(R.string.tab_library)) {
                                // Tocar Biblioteca estando en ella vuelve a la lista principal.
                                vm.closeCollection()
                                if (tab == Tab.Library) openPlaylist = -1L
                                tab = Tab.Library
                            }
                        }
                    }
                }
                }

                // Reproductor completo: se desliza desde abajo siguiendo al dedo.
                if (hasSong && progress > 0f) {
                    val corner = (28.dp * (1f - progress)).coerceAtLeast(0.dp)
                    Box(
                        Modifier.fillMaxSize()
                            .graphicsLayer {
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

                val expanded = sheet.isExpanded
                BackHandler(enabled = expanded) { sheet.collapse() }
                BackHandler(enabled = !expanded && tab == Tab.Library && openPlaylist != -1L) { openPlaylist = -1L }
                // Atrás desde Buscar o Biblioteca vuelve a Inicio; desde Inicio sale de la app.
                BackHandler(enabled = !expanded && tab != Tab.Home && !(tab == Tab.Library && openPlaylist != -1L)) { tab = Tab.Home }
                BackHandler(enabled = !expanded && collection != null) { vm.closeCollection() }

                // Inicio de sesión de YouTube Music: por encima de todo (y su "atrás" manda).
                val loginOpen by vm.loginOpen.collectAsStateWithLifecycle()
                if (loginOpen) LoginScreen(onDone = vm::onLoggedIn, onClose = vm::closeLogin)
            }
        }
    }
}

/** Barra de pestañas flotante de vidrio líquido, con la píldora que fluye entre pestañas. */
@androidx.compose.runtime.Composable
private fun GlassNavBar(selected: Int, content: @androidx.compose.runtime.Composable androidx.compose.foundation.layout.RowScope.() -> Unit) =
    Box(Modifier.fillMaxWidth().padding(bottom = 8.dp), contentAlignment = Alignment.Center) {
    // Píldora compacta, centrada y solo con iconos.
    Box(
        Modifier.height(NavBarHeight)
            .liquidGlass(NavBarHeight / 2)
            .padding(6.dp),
    ) {
        LiquidPill(selected, Modifier.matchParentSize())
        Row(Modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically, content = content)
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

@androidx.compose.runtime.Composable
private fun OverlaySlot(visible: Boolean, content: @androidx.compose.runtime.Composable () -> Unit) =
    AnimatedVisibility(
        visible = visible,
        enter = slideInHorizontally(auraSpring()) { it },
        exit = slideOutHorizontally(auraSpring()) { it },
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
