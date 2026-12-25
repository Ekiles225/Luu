package com.aura.music.ui

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.Box
import androidx.compose.animation.core.animateFloatAsState
import com.aura.music.data.MusicLink
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.rounded.Share
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aura.music.R

/**
 * Álbum o playlist de YouTube (del inicio o de tu cuenta): se ven sus canciones y se puede
 * empezar por cualquiera, o reproducirla entera / en aleatorio / descargarla.
 */
@Composable
fun CollectionScreen(vm: MainViewModel, view: CollectionView, bottomInset: Boolean, onBack: () -> Unit) {
    val playing by vm.player.state.collectAsStateWithLifecycle()
    val songs = view.songs

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) }
            val source = view.source
            if (source != null) {
                val context = LocalContext.current
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { context.shareText("${view.title}\n${MusicLink.ofPlaylist(source.playlistId)}") }) {
                    Icon(Icons.Rounded.Share, stringResource(R.string.share))
                }
            }
        }
        LazyColumn(contentPadding = PaddingValues(bottom = bottomContentPadding(bottomInset))) {
            item {
                Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    PlaylistCover(null, view.thumbnailUrl ?: songs?.firstOrNull()?.artworkUrl, 180)
                    Spacer(Modifier.height(16.dp))
                    Text(
                        view.title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    if (view.subtitle.isNotBlank()) {
                        Text(
                            view.subtitle, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                // Desde el principio en su sitio (apagados hasta que hay canciones): nada salta al cargar.
                if (songs == null || songs.isNotEmpty()) {
                    val shown by animateFloatAsState(if (songs == null) 0.4f else 1f, label = "buttons")
                    Box(Modifier.graphicsLayer { alpha = shown }) {
                        PlayButtons(
                            onPlay = { songs?.let { vm.playList(it) } },
                            onShuffle = { songs?.let { vm.playList(it, shuffle = true) } },
                            onDownload = { songs?.let { vm.download(it) } },
                        )
                    }
                }
            }
            when {
                songs == null -> item {
                    Row(Modifier.fillMaxWidth().padding(48.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                }
                view.error -> item {
                    Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(R.string.error_generic), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = { vm.retryPage(view) }) { Text(stringResource(R.string.retry)) }
                    }
                }
                songs.isEmpty() -> item { EmptyHint(stringResource(R.string.playlist_empty), Modifier.padding(top = 32.dp)) }
                else -> songItems(songs, playing.song?.videoId, vm)
            }
        }
    }
}
