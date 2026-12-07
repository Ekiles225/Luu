package com.aura.music.ui

import androidx.compose.runtime.setValue

import androidx.compose.runtime.mutableStateOf

import androidx.compose.ui.platform.LocalHapticFeedback

import androidx.compose.ui.hapticfeedback.HapticFeedbackType

import androidx.compose.material.icons.rounded.Download

import androidx.compose.material3.DropdownMenuItem

import androidx.compose.material3.DropdownMenu

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.aura.music.R
import com.aura.music.data.HomeItem
import com.aura.music.data.HomeSection
import com.aura.music.data.Song
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import java.util.Calendar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(vm: MainViewModel, bottomInset: Boolean) {
    val home by vm.home.collectAsStateWithLifecycle()
    val recent by vm.recent.collectAsStateWithLifecycle()
    val playing by vm.player.state.collectAsStateWithLifecycle()
    val loadingItem by vm.loadingItem.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val currentId = playing.song?.videoId

    // Al acercarse al final se pide la siguiente parte del inicio.
    LaunchedEffect(listState) {
        snapshotFlow {
            val info = listState.layoutInfo
            (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - 3
        }.distinctUntilChanged().filter { it }.collect { vm.loadMoreHome() }
    }

    PullToRefreshBox(
        isRefreshing = home.loading && home.sections.isNotEmpty(),
        onRefresh = { vm.loadHome(refresh = true) },
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().statusBarsPadding(),
            contentPadding = PaddingValues(bottom = if (bottomInset) 112.dp else 24.dp),
        ) {
            item(key = "header") {
                Text(
                    stringResource(greeting()),
                    style = MaterialTheme.typography.headlineLarge,
                    modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 8.dp),
                )
            }

            val again = recent.orEmpty().take(12)
            if (again.isNotEmpty()) {
                item(key = "again") {
                    SectionTitle(stringResource(R.string.listen_again))
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        itemsIndexed(again, key = { _, s -> s.videoId }) { _, song ->
                            Card(
                                title = song.title, subtitle = song.artist, imageUrl = song.artworkUrl,
                                isCurrent = song.videoId == currentId, isLoading = false, size = 120,
                            ) { vm.play(song) }
                        }
                    }
                }
            }

            when {
                home.sections.isEmpty() && home.loading -> item(key = "skeleton") { Skeleton() }
                home.sections.isEmpty() && home.error -> item(key = "error") {
                    Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(R.string.home_error), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(12.dp))
                        FilledTonalButton(onClick = { vm.loadHome(refresh = true) }) { Text(stringResource(R.string.retry)) }
                    }
                }
            }

            items(home.sections, key = { "section:" + it.title }) { section ->
                Box(Modifier.animateItem()) { Section(section, vm, currentId, loadingItem) }
            }

            if (home.loadingMore) {
                item(key = "more") {
                    Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(28.dp), color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

private fun greeting(): Int = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
    in 5..11 -> R.string.greeting_morning
    in 12..19 -> R.string.greeting_afternoon
    else -> R.string.greeting_night
}

@Composable
private fun SectionTitle(title: String) = Text(
    title,
    style = MaterialTheme.typography.titleLarge,
    maxLines = 1, overflow = TextOverflow.Ellipsis,
    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 10.dp),
)

@Composable
private fun Section(section: HomeSection, vm: MainViewModel, currentId: String?, loadingItem: String?) {
    Column {
        SectionTitle(section.title)
        if (section.isSongList) {
            SongGrid(section.items.map { (it as HomeItem.SongItem).song }, vm, currentId)
        } else {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(section.items, key = { it.key }) { item ->
                    Card(
                        title = item.title, subtitle = item.subtitle, imageUrl = item.thumbnailUrl,
                        isCurrent = item is HomeItem.SongItem && item.song.videoId == currentId,
                        isLoading = item.key == loadingItem, size = 150,
                        onDownload = {
                            when (item) {
                                is HomeItem.SongItem -> vm.download(listOf(item.song))
                                is HomeItem.Collection -> vm.downloadCollection(item)
                            }
                        },
                    ) { vm.openHomeItem(item) }
                }
            }
        }
    }
}

/** Canciones en columnas de 4 que se desplazan de lado, como "Selección rápida" en YouTube Music. */
@Composable
private fun SongGrid(songs: List<Song>, vm: MainViewModel, currentId: String?) {
    BoxWithConstraints {
        val columnWidth = maxWidth * 0.86f
        LazyHorizontalGrid(
            rows = GridCells.Fixed(4),
            modifier = Modifier.fillMaxWidth().height(64.dp * 4),
            contentPadding = PaddingValues(horizontal = 4.dp),
        ) {
            items(songs, key = { it.videoId }) { song ->
                Row(
                    Modifier.width(columnWidth).height(64.dp).clip(RoundedCornerShape(12.dp))
                        .clickable { vm.play(song) }.padding(start = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AsyncImage(
                        model = song.thumbnailUrl, contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.size(48.dp).clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            song.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = if (song.videoId == currentId) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            song.artist, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    SongMenu(song, vm)
                }
            }
        }
    }
}

@Composable
private fun Card(
    title: String,
    subtitle: String,
    imageUrl: String?,
    isCurrent: Boolean,
    isLoading: Boolean,
    size: Int,
    /** Al mantener pulsado: menú con "Descargar". */
    onDownload: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    Box {
    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.download)) },
            leadingIcon = { Icon(Icons.Rounded.Download, null) },
            onClick = { menu = false; onDownload?.invoke() },
        )
    }
    Column(
        Modifier.width(size.dp).clip(RoundedCornerShape(16.dp)).pressClickable(
            onLongClick = onDownload?.let { { haptics.performHapticFeedback(HapticFeedbackType.LongPress); menu = true } },
            onClick = onClick,
        ),
    ) {
        Box(contentAlignment = Alignment.Center) {
            AsyncImage(
                model = imageUrl, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.size(size.dp).clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            )
            if (isLoading || isCurrent) {
                Box(
                    Modifier.size(48.dp).clip(RoundedCornerShape(24.dp)).background(Color.Black.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(Modifier.size(24.dp), color = Color.White, strokeWidth = 2.5.dp)
                    } else {
                        Icon(Icons.Rounded.GraphicEq, null, tint = MaterialTheme.colorScheme.primary)
                    }
                }
            } else {
                // Botón de play sutil en la esquina: deja claro que la tarjeta se reproduce.
                Box(
                    Modifier.align(Alignment.BottomEnd).padding(8.dp).size(32.dp).clip(RoundedCornerShape(16.dp))
                        .background(Color.Black.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(20.dp)) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
            color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
        if (subtitle.isNotBlank()) {
            Text(
                subtitle, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(4.dp))
    }
    }
}

/** Esqueleto que "respira" mientras llega la primera página. */
@Composable
private fun Skeleton() {
    val alpha by rememberInfiniteTransition(label = "skeleton").animateFloat(
        initialValue = 0.35f, targetValue = 0.8f,
        animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "alpha",
    )
    val color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = alpha)
    val shape = remember { RoundedCornerShape(16.dp) }
    Column(Modifier.padding(horizontal = 20.dp)) {
        repeat(2) {
            Spacer(Modifier.height(24.dp))
            Box(Modifier.width(180.dp).height(22.dp).clip(shape).background(color))
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(3) { Box(Modifier.size(150.dp).clip(shape).background(color)) }
            }
        }
    }
}
