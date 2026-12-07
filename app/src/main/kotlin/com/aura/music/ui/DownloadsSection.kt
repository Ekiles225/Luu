package com.aura.music.ui

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aura.music.R
import com.aura.music.player.DownloadItem

/** Pestaña "Descargas": lo que suena sin conexión, y lo que aún se está bajando. */
@Composable
fun DownloadsSection(vm: MainViewModel, padding: PaddingValues) {
    val downloads by vm.downloads.collectAsStateWithLifecycle()
    val playing by vm.player.state.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf(false) }
    val context = LocalContext.current

    val items = downloads.values.sortedByDescending { it.addedAt }
    if (items.isEmpty()) return EmptyHint(stringResource(R.string.downloads_empty), Modifier.padding(32.dp))
    // Se reproduce solo lo ya completo: lo demás aún no suena sin red.
    val ready = items.filter { it.state == DownloadItem.State.Done }.map { it.song }
    val totalBytes = items.sumOf { it.bytes }

    LazyColumn(contentPadding = padding) {
        item {
            if (ready.isNotEmpty()) PlayButtons(onPlay = { vm.playList(ready) }, onShuffle = { vm.playList(ready, shuffle = true) })
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    stringResource(R.string.downloads_size, Formatter.formatShortFileSize(context, totalBytes)),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = { confirm = true }) { Text(stringResource(R.string.downloads_remove_all)) }
            }
        }
        itemsIndexed(items, key = { _, d -> d.song.videoId }) { _, d ->
            SongRow(
                d.song,
                isCurrent = d.song.videoId == playing.song?.videoId,
                onClick = {
                    when (d.state) {
                        DownloadItem.State.Done -> vm.playList(ready, ready.indexOfFirst { it.videoId == d.song.videoId }.coerceAtLeast(0))
                        DownloadItem.State.Failed -> vm.download(listOf(d.song)) // reintentar
                        else -> vm.play(d.song) // aún bajando: suena por streaming
                    }
                },
                modifier = Modifier.animateItem(),
                trailing = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DownloadStatus(d)
                        SongMenu(d.song, vm)
                    }
                },
            )
        }
    }

    if (confirm) {
        ConfirmDialog(
            stringResource(R.string.downloads_remove_all_confirm), stringResource(R.string.downloads_remove_all),
            onDismiss = { confirm = false }, onConfirm = vm::removeAllDownloads,
        )
    }
}

@Composable
private fun DownloadStatus(d: DownloadItem) {
    Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
        when (d.state) {
            DownloadItem.State.Done -> Icon(Icons.Rounded.DownloadDone, stringResource(R.string.downloaded), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            DownloadItem.State.Queued -> Icon(Icons.Rounded.Schedule, stringResource(R.string.download_waiting), tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            DownloadItem.State.Failed -> Icon(Icons.Rounded.ErrorOutline, stringResource(R.string.download_failed), tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
            DownloadItem.State.Downloading ->
                if (d.percent > 0f) CircularProgressIndicator(progress = { d.percent / 100f }, Modifier.size(20.dp), strokeWidth = 2.dp)
                else CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        }
    }
}
