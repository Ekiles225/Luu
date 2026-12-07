package com.aura.music.ui

import android.os.SystemClock
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aura.music.R
import com.aura.music.data.Lyrics
import com.aura.music.player.PlaybackPosition
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.delay

@Composable
fun LyricsView(
    state: LyricsState?,
    isPlaying: Boolean,
    position: StateFlow<PlaybackPosition>,
    onSeek: (Long) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fadingEdges(), contentAlignment = Alignment.Center) {
        when (state) {
            null, LyricsState.Loading -> CircularProgressIndicator(color = Color.White.copy(alpha = 0.8f))
            LyricsState.Error -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Message(stringResource(R.string.lyrics_error))
                Spacer(Modifier.height(12.dp))
                FilledTonalButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
            }
            is LyricsState.Ready -> when (val lyrics = state.lyrics) {
                is Lyrics.Synced -> SyncedLyrics(lyrics, isPlaying, position, onSeek)
                is Lyrics.Plain -> Text(
                    lyrics.text,
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 48.dp),
                )
                Lyrics.Instrumental -> Message(stringResource(R.string.lyrics_instrumental))
                Lyrics.NotFound -> Message(stringResource(R.string.lyrics_not_found))
            }
        }
    }
}

@Composable
private fun Message(text: String) =
    Text(text, color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.titleMedium)

/**
 * Letra sincronizada: la línea que suena se ilumina y se mantiene a un tercio de la altura.
 * Si el usuario desplaza la letra a mano, el seguimiento automático se pausa unos segundos.
 * Tocar una línea salta a ese momento de la canción.
 */
@Composable
private fun SyncedLyrics(
    lyrics: Lyrics.Synced,
    isPlaying: Boolean,
    playback: StateFlow<PlaybackPosition>,
    onSeek: (Long) -> Unit,
) {
    // La posición del reproductor llega cada 500 ms; mientras suena la estimamos fotograma a
    // fotograma. En pausa no hay bucle: no se gasta batería redibujando nada.
    var position by remember { mutableLongStateOf(playback.value.ms) }
    LaunchedEffect(isPlaying) {
        if (!isPlaying) {
            playback.collect { position = it.ms }
            return@LaunchedEffect
        }
        while (true) {
            withFrameMillis {
                val p = playback.value
                position = p.ms + (SystemClock.elapsedRealtime() - p.at)
            }
        }
    }
    // Pequeño adelanto: la línea se ilumina justo cuando empieza a cantarse, no un instante después.
    val current by remember(lyrics) { derivedStateOf { lyrics.indexAt(position + 250) } }

    val listState = rememberLazyListState()
    val dragging by listState.interactionSource.collectIsDraggedAsState()
    var manualUntil by remember { mutableLongStateOf(0L) }
    LaunchedEffect(dragging) { if (dragging) manualUntil = Long.MAX_VALUE else if (manualUntil == Long.MAX_VALUE) manualUntil = SystemClock.elapsedRealtime() + 3_000 }

    var firstScroll by remember(lyrics) { mutableStateOf(true) }
    LaunchedEffect(current, manualUntil) {
        if (SystemClock.elapsedRealtime() < manualUntil) {
            if (manualUntil != Long.MAX_VALUE) {
                delay(manualUntil - SystemClock.elapsedRealtime())
                manualUntil = 0L
            }
            return@LaunchedEffect
        }
        val target = current.coerceAtLeast(0)
        val viewport = listState.layoutInfo.viewportSize.height
        val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == target }
        if (firstScroll || item == null) {
            listState.scrollToItem(target, -viewport / 3)
            firstScroll = false
        } else {
            listState.animateScrollBy((item.offset - viewport / 3).toFloat(), tween(600))
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 160.dp),
    ) {
        itemsIndexed(lyrics.lines) { index, line ->
            LyricLineText(line.text, active = index == current, past = index < current) { onSeek(line.timeMs) }
        }
    }
}

@Composable
private fun LyricLineText(text: String, active: Boolean, past: Boolean, onClick: () -> Unit) {
    val color by animateColorAsState(
        when {
            active -> Color.White
            past -> Color.White.copy(alpha = 0.45f)
            else -> Color.White.copy(alpha = 0.3f)
        },
        tween(300), label = "lyricColor",
    )
    val scale by animateFloatAsState(if (active) 1f else 0.94f, tween(300), label = "lyricScale")
    Text(
        text.ifBlank { "♪" },
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
        color = color,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .graphicsLayer {
                scaleX = scale; scaleY = scale
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
            }
            .padding(vertical = 10.dp, horizontal = 4.dp),
    )
}

/** Difumina la letra arriba y abajo para que entre y salga suavemente. */
private fun Modifier.fadingEdges() = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(
            Brush.verticalGradient(
                0f to Color.Transparent, 0.12f to Color.Black, 0.88f to Color.Black, 1f to Color.Transparent,
            ),
            blendMode = BlendMode.DstIn,
        )
    }
