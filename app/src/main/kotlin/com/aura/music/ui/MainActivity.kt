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

                        GlassNavBar {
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

/** Barra de pestañas flotante de vidrio líquido. */
@androidx.compose.runtime.Composable
private fun GlassNavBar(content: @androidx.compose.runtime.Composable androidx.compose.foundation.layout.RowScope.() -> Unit) =
    Box(Modifier.fillMaxWidth().padding(bottom = 8.dp), contentAlignment = Alignment.Center) {
    // Píldora compacta, centrada y solo con iconos.
    Row(
        Modifier.height(NavBarHeight)
            .liquidGlass(NavBarHeight / 2)
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
    }

@androidx.compose.runtime.Composable
private fun androidx.compose.foundation.layout.RowScope.NavItem(
    selected: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    val accent = MaterialTheme.colorScheme.primary
    val pill by animateColorAsState(if (selected) accent.copy(alpha = 0.22f) else Color.Transparent, label = "pill")
    val tint by animateColorAsState(if (selected) accent else Color.White.copy(alpha = 0.75f), label = "tint")
    Box(
        Modifier.width(64.dp).fillMaxHeight()
            .clip(RoundedCornerShape(50))
            .background(pill)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        // Sin texto: el nombre queda para TalkBack.
        Icon(icon, label, tint = tint, modifier = Modifier.size(26.dp))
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
