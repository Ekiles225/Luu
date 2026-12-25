package com.aura.music.ui

import com.aura.music.data.MusicLink
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay

import com.aura.music.player.DownloadItem

import androidx.compose.material.icons.rounded.DownloadDone

import androidx.compose.material.icons.rounded.Download

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.aura.music.R
import com.aura.music.data.Song
import com.aura.music.data.library.PlaylistSummary

/** Botón ⋮ de cada canción: favoritos, añadir a playlist y, dentro de una playlist, quitarla. */
@Composable
fun SongMenu(song: Song, vm: MainViewModel, onRemoveFromPlaylist: (() -> Unit)? = null) {
    var open by remember { mutableStateOf(false) }
    val favorites by vm.favoriteIds.collectAsStateWithLifecycle()
    val isFavorite = song.videoId in favorites
    val downloads by vm.downloads.collectAsStateWithLifecycle()
    val download = downloads[song.videoId]
    val context = LocalContext.current

    Box {
        IconButton(onClick = { open = true; vm.warmArtists(song) }) {
            Icon(Icons.Rounded.MoreVert, stringResource(R.string.more_options), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LuuMenu(expanded = open, onDismissRequest = { open = false }) {
            LuuMenuItem(
                text = { Text(stringResource(R.string.queue_play_next)) },
                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, null) },
                onClick = { open = false; vm.playNext(song) },
            )
            LuuMenuItem(
                text = { Text(stringResource(R.string.queue_add)) },
                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, null) },
                onClick = { open = false; vm.addToQueue(song) },
            )
            LuuMenuItem(
                text = { Text(stringResource(if (isFavorite) R.string.remove_favorite else R.string.add_favorite)) },
                leadingIcon = {
                    Icon(
                        if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, null,
                        tint = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                },
                onClick = { open = false; vm.toggleFavorite(song) },
            )
            LuuMenuItem(
                text = { Text(stringResource(R.string.add_to_playlist)) },
                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null) },
                onClick = { open = false; vm.requestAddToPlaylist(song) },
            )
            if (download == null || download.state == DownloadItem.State.Failed) {
                LuuMenuItem(
                    text = { Text(stringResource(R.string.download)) },
                    leadingIcon = { Icon(Icons.Rounded.Download, null) },
                    onClick = { open = false; vm.download(listOf(song)) },
                )
            } else {
                LuuMenuItem(
                    text = { Text(stringResource(R.string.download_remove)) },
                    leadingIcon = { Icon(Icons.Rounded.DownloadDone, null, tint = MaterialTheme.colorScheme.primary) },
                    onClick = { open = false; vm.removeDownload(song.videoId) },
                )
            }
            LuuMenuItem(
                text = { Text(stringResource(R.string.go_to_artist)) },
                leadingIcon = { Icon(Icons.Rounded.Person, null) },
                onClick = { open = false; vm.openArtistOf(song) },
            )
            LuuMenuItem(
                text = { Text(stringResource(R.string.share)) },
                leadingIcon = { Icon(Icons.Rounded.Share, null) },
                onClick = { open = false; context.shareText("${song.title} · ${song.artist}\n${MusicLink.of(song)}") },
            )
            if (onRemoveFromPlaylist != null) {
                LuuMenuItem(
                    text = { Text(stringResource(R.string.remove_from_playlist)) },
                    leadingIcon = { Icon(Icons.Rounded.RemoveCircleOutline, null) },
                    onClick = { open = false; onRemoveFromPlaylist() },
                )
            }
        }
    }
}

/** Elegir playlist (o crear una nueva) para la canción pendiente. */
@Composable
fun AddToPlaylistDialog(vm: MainViewModel) {
    val song by vm.addingToPlaylist.collectAsStateWithLifecycle()
    val target = song ?: return
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    var creating by rememberSaveable { mutableStateOf(false) }

    if (creating) {
        NameDialog(
            title = stringResource(R.string.new_playlist),
            confirm = stringResource(R.string.create),
            onDismiss = { creating = false },
            onConfirm = { name -> creating = false; vm.createPlaylist(name, target) },
        )
        return
    }

    AlertDialog(
        onDismissRequest = vm::dismissAddToPlaylist,
        title = { Text(stringResource(R.string.add_to_playlist)) },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                item {
                    PlaylistOption(stringResource(R.string.new_playlist), subtitle = null, isNew = true) { creating = true }
                }
                items(playlists.orEmpty(), key = { it.id }) { p ->
                    PlaylistOption(p.name, pluralStringResource(R.plurals.song_count, p.songCount, p.songCount)) {
                        vm.addToPlaylist(p.id, p.name, target)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = vm::dismissAddToPlaylist) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun PlaylistOption(title: String, subtitle: String?, isNew: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isNew) {
            Icon(Icons.Rounded.Add, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (isNew) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.titleMedium,
            )
            subtitle?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Diálogo con un campo de texto, para crear o renombrar playlists. */
@Composable
fun NameDialog(
    title: String,
    confirm: String,
    initial: String = "",
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(80) },
                label = { Text(stringResource(R.string.playlist_name)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (name.isNotBlank()) onConfirm(name) }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name) }, enabled = name.isNotBlank()) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun ConfirmDialog(text: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = { onDismiss(); onConfirm() }) { Text(confirm, color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Portada de playlist: la de su primera canción o un icono si está vacía. */
@Composable
fun PlaylistCover(
    summary: PlaylistSummary?,
    thumbnailUrl: String?,
    sizeDp: Int,
    icon: androidx.compose.ui.graphics.vector.ImageVector = Icons.AutoMirrored.Rounded.QueueMusic,
) {
    val shape = RoundedCornerShape((sizeDp / 5).dp)
    Box(
        Modifier.size(sizeDp.dp).clip(shape).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        val url = thumbnailUrl ?: summary?.thumbnailUrl
        if (url != null) {
            AsyncImage(
                model = url, contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(sizeDp.dp),
            )
        } else {
            Icon(
                icon, null,
                tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size((sizeDp / 2.5).dp),
            )
        }
    }
}
