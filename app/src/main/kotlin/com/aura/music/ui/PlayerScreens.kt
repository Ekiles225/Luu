package com.aura.music.ui

import androidx.compose.runtime.LaunchedEffect
import com.aura.music.data.MusicLink
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Person
import androidx.compose.ui.unit.lerp
import androidx.compose.runtime.State
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Switch
import androidx.media3.common.Player
import com.aura.music.player.SleepTimer

import com.aura.music.player.DownloadItem

import androidx.compose.material.icons.rounded.DownloadDone

import androidx.compose.material.icons.rounded.Download

import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.aura.music.R
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aura.music.player.PlayerConnection
import com.aura.music.player.PlayerUiState

@Composable
fun MiniPlayer(state: PlayerUiState, player: PlayerConnection, collapse: State<Float>, onExpand: () -> Unit) {
    val song = state.song ?: return
    // 1 = encogido junto a la barra: carátula más chica, sin artista ni botón de siguiente.
    val c = collapse.value.coerceIn(0f, 1f)
    val radius = lerp(24.dp, DockCompactHeight / 2, c)
    // Vidrio líquido, a juego con la barra de pestañas que tiene debajo.
    Surface(
        shape = RoundedCornerShape(radius),
        color = Color.Transparent,
        modifier = Modifier.fillMaxWidth()
            .liquidGlass(radius, veil = 0.52f).clickable(onClick = onExpand),
    ) {
        val position by player.position.collectAsStateWithLifecycle()
        Column {
            Row(Modifier.padding(horizontal = lerp(10.dp, 12.dp, c), vertical = lerp(10.dp, 2.dp, c)), verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(
                    model = song.thumbnailUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(lerp(48.dp, 36.dp, c)).clip(RoundedCornerShape(lerp(12.dp, 10.dp, c))),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(song.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        song.artist, style = MaterialTheme.typography.bodyMedium,
                        // Más claro que en las listas: el vidrio puede tener una portada clara detrás.
                        color = Color.White.copy(alpha = 0.78f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.shrinkAway(c),
                    )
                }
                PlayPauseIcon(state, size = 44, onClick = player::togglePlay)
                if (c < 0.99f) {
                    IconButton(
                        onClick = { player.next() }, enabled = state.hasNext && c < 0.5f,
                        modifier = Modifier.shrinkAway(c, horizontal = true),
                    ) { Icon(Icons.Rounded.SkipNext, null) }
                }
            }
            LinearProgressIndicator(
                progress = { if (state.durationMs > 0) position.ms.toFloat() / state.durationMs else 0f },
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = Color.Transparent,
                drawStopIndicator = {},
            )
        }
    }
}

@Composable
fun FullPlayer(
    state: PlayerUiState,
    player: PlayerConnection,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onAddToPlaylist: () -> Unit,
    download: DownloadItem?,
    onDownload: () -> Unit,
    lyricsOpen: Boolean,
    lyrics: LyricsState?,
    onToggleLyrics: () -> Unit,
    onRetryLyrics: () -> Unit,
    onCollapse: () -> Unit,
    vm: MainViewModel,
) {
    val song = state.song ?: return
    var queueOpen by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var sleepOpen by remember { mutableStateOf(false) }
    val sleep by vm.sleepTimer.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val normalize by vm.normalize.collectAsStateWithLifecycle()
    // Mientras se ve la canción se averigua quién canta: al tocar el nombre, su página abre al momento.
    LaunchedEffect(song.videoId) { vm.warmArtistPage(song) }
    val sleepLeft = rememberSleepMinutesLeft(sleep)
    val accent = MaterialTheme.colorScheme.primary
    // La portada "respira": se encoge un poco en pausa, como un disco que se detiene.
    val artScale by animateFloatAsState(if (state.isPlaying) 1f else 0.88f, spring(dampingRatio = 0.6f), label = "art")

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // Fondo: la propia portada muy desenfocada (API 31+), con un degradado del color de acento encima.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            AsyncImage(
                model = song.artworkUrl, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().blur(80.dp).scale(1.3f),
                alpha = 0.55f,
            )
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to accent.copy(alpha = 0.35f),
                    0.55f to Color.Black.copy(alpha = 0.55f),
                    1f to Color.Black.copy(alpha = 0.92f),
                ),
            ),
        )

        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onCollapse) { Icon(Icons.Rounded.KeyboardArrowDown, null, Modifier.size(32.dp)) }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        stringResource(R.string.now_playing).uppercase(),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.7f),
                        textAlign = TextAlign.Center,
                    )
                    // Temporizador activo: se ve de un vistazo cuánto falta.
                    val sleepText = when {
                        sleepLeft != null -> stringResource(R.string.sleep_badge, sleepLeft)
                        sleep == SleepTimer.State.EndOfSong -> stringResource(R.string.sleep_badge_end)
                        else -> null
                    }
                    if (sleepText != null) {
                        Text(sleepText, style = MaterialTheme.typography.labelSmall, color = accent, modifier = Modifier.clickable { sleepOpen = true })
                    }
                }
                IconButton(onClick = { queueOpen = true }) {
                    Icon(Icons.AutoMirrored.Rounded.QueueMusic, stringResource(R.string.queue_title), tint = Color.White.copy(alpha = 0.8f))
                }
                IconButton(onClick = onToggleLyrics) {
                    Icon(
                        Icons.Rounded.Lyrics, stringResource(R.string.lyrics),
                        tint = if (lyricsOpen) accent else Color.White.copy(alpha = 0.8f),
                    )
                }
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Rounded.MoreVert, stringResource(R.string.more_options), tint = Color.White.copy(alpha = 0.8f))
                    }
                    LuuMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        LuuMenuItem(
                            text = { Text(stringResource(R.string.sleep_title)) },
                            leadingIcon = { Icon(Icons.Rounded.Bedtime, null, tint = if (sleep != SleepTimer.State.Off) accent else LocalContentColor.current) },
                            onClick = { menuOpen = false; sleepOpen = true },
                        )
                        LuuMenuItem(
                            text = { Text(stringResource(R.string.normalize)) },
                            leadingIcon = { Icon(Icons.Rounded.Tune, null) },
                            trailingIcon = { Switch(checked = normalize, onCheckedChange = null) },
                            onClick = { vm.setNormalize(!normalize) },
                        )
                        LuuMenuItem(
                            text = { Text(stringResource(R.string.go_to_artist)) },
                            leadingIcon = { Icon(Icons.Rounded.Person, null) },
                            onClick = { menuOpen = false; onCollapse(); vm.openArtistOf(song) },
                        )
                        LuuMenuItem(
                            text = { Text(stringResource(R.string.share)) },
                            leadingIcon = { Icon(Icons.Rounded.Share, null) },
                            onClick = { menuOpen = false; context.shareText("${song.title} · ${song.artist}\n${MusicLink.of(song)}") },
                        )
                        LuuMenuItem(
                            text = { Text(stringResource(R.string.report_title)) },
                            leadingIcon = { Icon(Icons.Rounded.BugReport, null) },
                            onClick = { menuOpen = false; vm.openReport() },
                        )
                    }
                }
            }

            // Portada o letra, en el mismo espacio.
            AnimatedContent(
                lyricsOpen,
                transitionSpec = { fadeIn(tween(300)) togetherWith fadeOut(tween(200)) },
                label = "artOrLyrics",
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) { showLyrics ->
                if (showLyrics) {
                    LyricsView(lyrics, state.isPlaying, player.position, onSeek = player::seekTo, onRetry = onRetryLyrics, modifier = Modifier.fillMaxSize())
                } else {
                    SwipeableArtwork(state, player, artScale, accent)
                }
            }
            Spacer(Modifier.height(16.dp))

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(song.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        song.artist, style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.65f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClickLabel = stringResource(R.string.go_to_artist)) {
                            onCollapse(); vm.openArtistOf(song)
                        },
                    )
                    if (state.hasError) {
                        Spacer(Modifier.height(8.dp))
                        Text(stringResource(R.string.playback_error), color = MaterialTheme.colorScheme.error)
                    }
                }
                DownloadButton(download, onDownload)
                IconButton(onClick = onAddToPlaylist) {
                    Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, stringResource(R.string.add_to_playlist))
                }
                // El corazón salta y suelta un estallido de puntitos al marcarlo.
                FavoriteButton(
                    isFavorite, accent,
                    stringResource(if (isFavorite) R.string.remove_favorite else R.string.add_favorite),
                    onToggle = onToggleFavorite,
                )
            }

            Spacer(Modifier.height(20.dp))
            SeekBar(state, player)

            Row(
                Modifier.fillMaxWidth().padding(vertical = 16.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = player::toggleShuffle) {
                    Icon(
                        Icons.Rounded.Shuffle, stringResource(R.string.shuffle),
                        tint = if (state.shuffle) accent else Color.White.copy(alpha = 0.6f),
                    )
                }
                SkipButton(forward = false, enabled = true, onClick = { player.previous() })
                GhostPlayButton(state, accent, onClick = player::togglePlay)
                SkipButton(forward = true, enabled = state.hasNext, onClick = { player.next() })
                IconButton(onClick = { player.cycleRepeat() }) {
                    Icon(
                        if (state.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                        stringResource(R.string.repeat),
                        tint = if (state.repeatMode != Player.REPEAT_MODE_OFF) accent else Color.White.copy(alpha = 0.6f),
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (queueOpen) QueueSheet(player, onDismiss = { queueOpen = false })
    if (sleepOpen) {
        SleepTimerDialog(
            sleep,
            onStart = vm::startSleepTimer,
            onEndOfSong = vm::sleepAtEndOfSong,
            onCancel = vm::cancelSleepTimer,
            onDismiss = { sleepOpen = false },
        )
    }
}

/**
 * Portada que se desliza de lado: a la izquierda pasa a la siguiente canción, a la derecha a la
 * anterior. La portada sale por un lado y la nueva entra por el otro.
 */
@Composable
private fun SwipeableArtwork(state: PlayerUiState, player: PlayerConnection, artScale: Float, accent: Color) {
    val song = state.song ?: return
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val offset = remember { Animatable(0f) }
    var widthPx by remember { mutableFloatStateOf(1f) }
    val latest by rememberUpdatedState(state)

    fun change(forward: Boolean) = scope.launch {
        val oldId = latest.song?.videoId
        val exit = if (forward) -widthPx * 1.2f else widthPx * 1.2f
        offset.animateTo(exit, tween(160))
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        if (forward) player.next() else player.previous()
        // Esperamos a que llegue la canción nueva (o poco más) para que entre ya su portada.
        withTimeoutOrNull(600) { snapshotFlow { latest.song?.videoId }.first { it != oldId } }
        offset.snapTo(-exit)
        offset.animateTo(0f, auraSpring())
    }

    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .draggable(
                orientation = Orientation.Horizontal,
                state = rememberDraggableState { delta ->
                    scope.launch {
                        val raw = offset.value + delta
                        // Sin canción siguiente, el gesto hacia la izquierda "resiste".
                        offset.snapTo(if (raw < 0 && !latest.hasNext) rubberBand(raw, widthPx * 0.08f) else raw)
                    }
                },
                onDragStopped = { velocity ->
                    val x = offset.value
                    when {
                        // Un toque o roce leve no cambia de canción: hace falta arrastrar de verdad
                        // (un tercio del ancho) o un deslizamiento rápido y con recorrido.
                        (x < -widthPx * 0.35f || (velocity < -2500f && x < -widthPx * 0.12f)) && latest.hasNext -> change(forward = true)
                        x > widthPx * 0.35f || (velocity > 2500f && x > widthPx * 0.12f) -> change(forward = false)
                        else -> scope.launch { offset.animateTo(0f, auraSpring(), initialVelocity = velocity) }
                    }
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = song.artworkUrl, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .graphicsLayer {
                    val f = offset.value / widthPx
                    translationX = offset.value
                    rotationZ = f * 6f
                    alpha = 1f - (abs(f) * 0.7f).coerceAtMost(0.7f)
                    scaleX = artScale; scaleY = artScale
                }
                .shadow(32.dp, RoundedCornerShape(28.dp), ambientColor = accent, spotColor = accent)
                .clip(RoundedCornerShape(28.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        )
    }
}

@Composable
private fun SeekBar(state: PlayerUiState, player: PlayerConnection) {
    // Mientras se arrastra, mostramos la posición del dedo y solo buscamos al soltar.
    var dragging by remember { mutableStateOf<Float?>(null) }
    val duration = state.durationMs.coerceAtLeast(1)
    val position by player.position.collectAsStateWithLifecycle()
    val fraction = dragging ?: (position.ms.toFloat() / duration).coerceIn(0f, 1f)

    WavySeekBar(
        fraction = fraction,
        playing = state.isPlaying,
        onSeeking = { dragging = it },
        onSeekFinished = {
            dragging?.let { player.seekTo((it * duration).toLong()) }
            dragging = null
        },
    )
    Row(Modifier.fillMaxWidth()) {
        Text(formatTime((fraction * duration).toLong()), style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.6f))
        Spacer(Modifier.weight(1f))
        Text(formatTime(state.durationMs), style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.6f))
    }
}

@Composable
private fun PlayPauseIcon(state: PlayerUiState, size: Int, tint: Color = Color.Unspecified, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(size.dp)) {
        // El icono cambia con un pequeño giro y escala en lugar de saltar de golpe.
        val mode = when {
            state.isBuffering -> 0
            state.isPlaying -> 1
            else -> 2
        }
        AnimatedContent(
            mode,
            transitionSpec = {
                (fadeIn(tween(150)) + scaleIn(initialScale = 0.6f, animationSpec = auraSpring())) togetherWith
                    (fadeOut(tween(100)) + scaleOut(targetScale = 0.6f))
            },
            label = "playPause",
        ) { m ->
            if (m == 0) {
                CircularProgressIndicator(
                    Modifier.size((size * 0.45f).dp), strokeWidth = 2.5.dp,
                    color = if (tint == Color.Unspecified) MaterialTheme.colorScheme.primary else tint,
                )
            } else {
                Icon(
                    if (m == 1) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = if (tint == Color.Unspecified) MaterialTheme.colorScheme.onSurface else tint,
                    modifier = Modifier.size((size * 0.55f).dp),
                )
            }
        }
    }
}

private fun formatTime(ms: Long): String {
    val total = ms / 1000
    return "%d:%02d".format(total / 60, total % 60)
}

/** Descargar la canción que suena: muestra el progreso y una marca cuando ya está guardada. */
@Composable
private fun DownloadButton(download: DownloadItem?, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        when (download?.state) {
            DownloadItem.State.Done -> Icon(Icons.Rounded.DownloadDone, stringResource(R.string.downloaded), tint = MaterialTheme.colorScheme.primary)
            DownloadItem.State.Downloading, DownloadItem.State.Queued -> Box(contentAlignment = Alignment.Center) {
                val p = download.percent
                if (p > 0f) CircularProgressIndicator(progress = { p / 100f }, Modifier.size(22.dp), strokeWidth = 2.dp, color = Color.White)
                else CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = Color.White)
            }
            else -> Icon(Icons.Rounded.Download, stringResource(R.string.download))
        }
    }
}
