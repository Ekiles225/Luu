package com.aura.music.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.aura.music.R
import com.aura.music.data.Song
import com.aura.music.player.PlayerConnection
import kotlinx.coroutines.launch
import kotlin.math.abs

private val ROW_HEIGHT = 64.dp

/**
 * "A continuación": la canción que suena y las que vienen. Tocar una salta a ella, el asa ≡
 * se arrastra para cambiar el orden y deslizar una fila hacia un lado la quita de la cola.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueSheet(player: PlayerConnection, onDismiss: () -> Unit) {
    val queue by player.queue.collectAsStateWithLifecycle()
    val haptics = LocalHapticFeedback.current
    val rowPx = with(LocalDensity.current) { ROW_HEIGHT.toPx() }
    val current = queue.songs.getOrNull(queue.currentIndex)
    val base = queue.currentIndex + 1
    val upcoming = if (base in 0..queue.songs.size) queue.songs.subList(base, queue.songs.size) else emptyList()

    // Orden local mientras se arrastra (la cola real se mueve al soltar).
    var dragOrder by remember { mutableStateOf<List<Song>?>(null) }
    var dragKey by remember { mutableStateOf<String?>(null) }
    var dragFrom by remember { mutableStateOf(-1) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val shown = dragOrder ?: upcoming
    val latestShown by rememberUpdatedState(shown)
    val latestBase by rememberUpdatedState(base)
    // Al llegar la cola real (ya reordenada) se deja de usar el orden local: sin parpadeo.
    LaunchedEffect(queue) { if (dragKey == null) dragOrder = null }
    val uniqueIds = shown.map { it.videoId }.toSet().size == shown.size

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.9f)) {
            if (current != null) {
                SectionLabel(stringResource(R.string.now_playing))
                QueueRow(current, isCurrent = true)
            }
            SectionLabel(
                if (upcoming.isEmpty()) stringResource(R.string.queue_empty)
                else stringResource(R.string.queue_next) + " · " + pluralStringResource(R.plurals.song_count, upcoming.size, upcoming.size),
            )
            LazyColumn(Modifier.weight(1f)) {
                itemsIndexed(shown, key = { i, s -> if (uniqueIds) s.videoId else "$i:${s.videoId}" }) { i, song ->
                    val dragging = dragKey == song.videoId
                    val rowKey = song.videoId
                    SwipeToRemove(
                        modifier = Modifier
                            .zIndex(if (dragging) 1f else 0f)
                            .graphicsLayer { if (dragging) translationY = dragOffset }
                            .then(if (dragging) Modifier else Modifier.animateItem()),
                        onRemove = { player.removeItem(latestBase + latestShown.indexOfFirst { it.videoId == rowKey }) },
                    ) {
                        QueueRow(
                            song,
                            isCurrent = false,
                            elevated = dragging,
                            onClick = { player.skipTo(base + i) },
                            handle = Modifier.pointerInput(rowKey) {
                                detectDragGestures(
                                    onDragStart = {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        dragOrder = latestShown
                                        dragKey = rowKey
                                        dragFrom = latestShown.indexOfFirst { it.videoId == rowKey }
                                        dragOffset = 0f
                                    },
                                    onDrag = { change, amount ->
                                        change.consume()
                                        dragOffset += amount.y
                                        val list = dragOrder?.toMutableList() ?: return@detectDragGestures
                                        val at = list.indexOfFirst { it.videoId == rowKey }
                                        if (dragOffset > rowPx / 2 && at < list.lastIndex) {
                                            list.add(at + 1, list.removeAt(at)); dragOffset -= rowPx
                                        } else if (dragOffset < -rowPx / 2 && at > 0) {
                                            list.add(at - 1, list.removeAt(at)); dragOffset += rowPx
                                        }
                                        dragOrder = list
                                    },
                                    onDragEnd = {
                                        val to = dragOrder?.indexOfFirst { it.videoId == rowKey } ?: -1
                                        val moved = dragFrom >= 0 && to >= 0 && to != dragFrom
                                        if (moved) player.moveItem(latestBase + dragFrom, latestBase + to) else dragOrder = null
                                        dragKey = null; dragOffset = 0f
                                    },
                                    onDragCancel = { dragOrder = null; dragKey = null; dragOffset = 0f },
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) = Text(
    text,
    style = MaterialTheme.typography.titleSmall,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 4.dp),
)

@Composable
private fun QueueRow(
    song: Song,
    isCurrent: Boolean,
    elevated: Boolean = false,
    onClick: (() -> Unit)? = null,
    handle: Modifier? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(ROW_HEIGHT)
            .background(if (elevated) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(contentAlignment = Alignment.Center) {
            AsyncImage(
                song.thumbnailUrl, null, contentScale = ContentScale.Crop,
                modifier = Modifier.size(46.dp).clip(RoundedCornerShape(10.dp)),
            )
            if (isCurrent) {
                Box(Modifier.size(46.dp).clip(RoundedCornerShape(10.dp)).background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.5f)), Alignment.Center) {
                    Icon(Icons.Rounded.GraphicEq, null, tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                song.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                song.artist, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (handle != null) {
            Box(handle.size(48.dp), Alignment.Center) {
                Icon(Icons.Rounded.DragHandle, stringResource(R.string.queue_reorder), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Fila que se quita de la cola al deslizarla hacia un lado (más del 40 % del ancho). */
@Composable
private fun SwipeToRemove(modifier: Modifier, onRemove: () -> Unit, content: @Composable () -> Unit) {
    val offset = remember { Animatable(0f) }
    var width by remember { mutableFloatStateOf(1f) }
    val scope = rememberCoroutineScope()
    Box(modifier.fillMaxWidth().onSizeChanged { width = it.width.toFloat().coerceAtLeast(1f) }) {
        Row(
            Modifier.matchParentSize().background(MaterialTheme.colorScheme.errorContainer).padding(horizontal = 24.dp),
            horizontalArrangement = if (offset.value > 0) Arrangement.Start else Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.queue_remove), tint = MaterialTheme.colorScheme.onErrorContainer)
        }
        Box(
            Modifier
                .graphicsLayer { translationX = offset.value }
                .draggable(
                    orientation = Orientation.Horizontal,
                    state = rememberDraggableState { d -> scope.launch { offset.snapTo(offset.value + d) } },
                    onDragStopped = {
                        if (abs(offset.value) > width * 0.4f) {
                            offset.animateTo(if (offset.value > 0) width else -width, tween(150))
                            onRemove()
                            offset.snapTo(0f)
                        } else {
                            offset.animateTo(0f, auraSpring())
                        }
                    },
                ),
        ) { content() }
    }
}
