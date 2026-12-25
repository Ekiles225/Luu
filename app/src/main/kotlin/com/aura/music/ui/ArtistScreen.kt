package com.aura.music.ui

import coil3.request.crossfade
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import coil3.size.Size
import coil3.request.ImageRequest
import androidx.compose.runtime.remember
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.aura.music.R
import com.aura.music.data.ArtistRef
import com.aura.music.data.HomeItem
import com.aura.music.data.MusicLink

/**
 * Foto grande de un artista. La original mide casi 3000 px: se pide una del ancho de la pantalla.
 * La misma petición sirve para adelantarla y para pintarla, así sale directa de la memoria.
 */
fun artistPhotoRequest(context: Context, url: String): ImageRequest = ImageRequest.Builder(context)
    .data(url.replace(Regex("=w\\d+-h\\d+"), "=w1080-h900"))
    .size(Size.ORIGINAL)
    .crossfade(false) // el fundido lo hace la página
    .build()

/** Página de un artista: foto, lo más escuchado, discos, vídeos y artistas parecidos. */
@Composable
fun ArtistScreen(vm: MainViewModel, view: ArtistView, bottomInset: Boolean, onBack: () -> Unit) {
    val playing by vm.player.state.collectAsStateWithLifecycle()
    val loadingItem by vm.loadingItem.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val page = view.page
    // La que ya estaba lista se ve desde el principio; la que llega después entra con un fundido.
    var photoLoaded by remember { mutableStateOf(view.photoUrl != null) }
    val photoAlpha = animateFloatAsState(if (photoLoaded) 1f else 0f, tween(450), label = "photo")
    val currentId = playing.song?.videoId

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottomContentPadding(bottomInset))) {
            item(key = "header") {
                Box(Modifier.fillMaxWidth().height(300.dp).background(MaterialTheme.colorScheme.surface)) {
                    // Mientras llega, un fondo liso; la foto aparece encima suavemente (o ya está lista).
                    view.photoUrl?.let { url ->
                        AsyncImage(
                            model = remember(url) { artistPhotoRequest(context, url) },
                            contentDescription = null, contentScale = ContentScale.Crop,
                            onSuccess = { photoLoaded = true },
                            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = photoAlpha.value },
                        )
                    }
                    Box(
                        Modifier.fillMaxSize().background(
                            Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.35f), 0.4f to Color.Transparent, 1f to MaterialTheme.colorScheme.background),
                        ),
                    )
                    Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 20.dp, vertical = 8.dp)) {
                        Text(page?.name ?: view.name, style = MaterialTheme.typography.headlineLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        // Con su renglón reservado: el nombre no sube al llegar los oyentes.
                        Text(
                            page?.subtitle.orEmpty(), style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            if (page == null) {
                item(key = "status") {
                    Column(Modifier.fillMaxWidth().padding(48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (view.error) {
                            Text(stringResource(R.string.error_generic), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            TextButton(onClick = { vm.retryPage(view) }) { Text(stringResource(R.string.retry)) }
                        } else {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                return@LazyColumn
            }
            if (page.topSongs.isNotEmpty()) {
                item(key = "top") {
                    Column(Modifier.animateItem()) {
                    PlayButtons(onPlay = { vm.playArtist(page) }, onShuffle = { vm.playArtist(page, shuffle = true) })
                    val all = page.topPlaylistId
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.artist_top), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                        if (all != null) {
                            val title = stringResource(R.string.artist_top)
                            TextButton(onClick = { vm.openCollection(HomeItem.Collection(all, title, page.name, page.photoUrl)) }) {
                                Text(stringResource(R.string.see_all))
                            }
                        }
                    }
                    }
                }
                itemsIndexed(page.topSongs, key = { _, s -> "top:" + s.videoId }) { index, song ->
                    SongRow(
                        song, isCurrent = song.videoId == currentId,
                        onClick = { vm.playArtist(page, index) },
                        modifier = Modifier.animateItem(),
                        trailing = { SongMenu(song, vm) },
                    )
                }
            }
            itemsIndexed(page.sections, key = { i, s -> "s$i:" + s.title }) { _, section ->
                Column(Modifier.animateItem()) {
                    SectionTitle(section.title)
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(section.items, key = { it.key }) { item ->
                            Card(
                                title = item.title, subtitle = item.subtitle, imageUrl = item.thumbnailUrl,
                                isCurrent = item is HomeItem.SongItem && item.song.videoId == currentId,
                                isLoading = item.key == loadingItem, size = 140,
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
            if (page.related.isNotEmpty()) {
                item(key = "related") {
                    SectionTitle(stringResource(R.string.artist_related))
                    ArtistRow(page.related) { vm.openArtist(it) }
                }
            }
        }
        // Fijos sobre la foto, para volver sin tener que subir.
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            RoundButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) }
            val id = view.artistId
            if (page != null && id != null) {
                RoundButton({ context.shareText("${page.name}\n${MusicLink.ofArtist(id)}") }) {
                    Icon(Icons.Rounded.Share, stringResource(R.string.share))
                }
            }
        }
    }
}

@Composable
private fun RoundButton(onClick: () -> Unit, icon: @Composable () -> Unit) =
    IconButton(onClick, Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.45f))) { icon() }

/** Artistas en círculos que se deslizan de lado. */
@Composable
fun ArtistRow(artists: List<ArtistRef>, onOpen: (ArtistRef) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(artists, key = { it.id }) { artist ->
            Column(
                Modifier.width(100.dp).clip(RoundedCornerShape(16.dp)).pressClickable { onOpen(artist) }.padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                AsyncImage(
                    model = artist.thumbnailUrl?.replace(Regex("=w\\d+-h\\d+"), "=w240-h240"),
                    contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.size(92.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
                )
                Spacer(Modifier.height(6.dp))
                Text(artist.name, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Una canción con varios artistas: elegir a cuál ir. */
@Composable
fun ArtistChoiceDialog(vm: MainViewModel) {
    val choice by vm.artistChoice.collectAsStateWithLifecycle()
    val artists = choice ?: return
    AlertDialog(
        onDismissRequest = vm::dismissArtistChoice,
        title = { Text(stringResource(R.string.go_to_artist)) },
        text = {
            LazyColumn {
                items(artists, key = { it.id }) { artist ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .clickable { vm.dismissArtistChoice(); vm.openArtist(artist) }.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Person, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(14.dp))
                        Text(artist.name, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = vm::dismissArtistChoice) { Text(stringResource(R.string.cancel)) } },
    )
}
