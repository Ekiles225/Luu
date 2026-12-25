package com.aura.music.ui

import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.rounded.Download

import androidx.compose.material3.FilledTonalIconButton

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aura.music.R
import com.aura.music.data.Song
import com.aura.music.data.library.PlaylistSummary

private enum class LibrarySection(val label: Int) {
    Favorites(R.string.library_favorites),
    Downloads(R.string.library_downloads),
    Recent(R.string.library_recent),
    Playlists(R.string.library_playlists),
}

@Composable
fun LibraryScreen(vm: MainViewModel, bottomInset: Boolean, onOpenPlaylist: (Long) -> Unit) {
    // Se guarda por nombre: si una versión vieja guardó una pestaña que ya no existe, se ignora.
    var sectionName by rememberSaveable { mutableStateOf(LibrarySection.Favorites.name) }
    val section = LibrarySection.entries.firstOrNull { it.name == sectionName } ?: LibrarySection.Playlists
    fun select(s: LibrarySection) { sectionName = s.name }
    val bottom = PaddingValues(bottom = bottomContentPadding(bottomInset))

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.tab_library), style = MaterialTheme.typography.headlineLarge, modifier = Modifier.weight(1f))
            IconButton(onClick = vm::openReport) {
                Icon(Icons.Rounded.BugReport, stringResource(R.string.report_title), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LibrarySection.entries.forEach { s ->
                FilterChip(
                    selected = section == s,
                    onClick = { select(s) },
                    label = { Text(stringResource(s.label)) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = Color.Black,
                    ),
                )
            }
        }
        Spacer(Modifier.height(8.dp))

        Crossfade(section, label = "library") { s ->
            when (s) {
                LibrarySection.Favorites -> SongList(vm, vm.favorites, R.string.favorites_empty, bottom) { songs ->
                    PlayButtons(
                        onPlay = { vm.playList(songs) }, onShuffle = { vm.playList(songs, shuffle = true) },
                        onDownload = { vm.download(songs) },
                    )
                }
                LibrarySection.Recent -> {
                    var confirm by remember { mutableStateOf(false) }
                    val offline by vm.offlineRecent.collectAsStateWithLifecycle()
                    SongList(vm, vm.recent, R.string.recent_empty, bottom, offline = offline) {
                        Row(Modifier.fillMaxWidth().padding(end = 8.dp), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = { confirm = true }) { Text(stringResource(R.string.clear_history)) }
                        }
                    }
                    if (confirm) {
                        ConfirmDialog(
                            stringResource(R.string.clear_history_confirm), stringResource(R.string.clear_history),
                            onDismiss = { confirm = false }, onConfirm = vm::clearHistory,
                        )
                    }
                }
                LibrarySection.Playlists -> PlaylistList(vm, bottom, onOpenPlaylist)
                LibrarySection.Downloads -> DownloadsSection(vm, bottom)
            }
        }
    }
}

/** Lista de canciones de la biblioteca; al tocar una suena la lista entera desde esa canción. */
@Composable
private fun SongList(
    vm: MainViewModel,
    source: kotlinx.coroutines.flow.StateFlow<List<Song>?>,
    emptyText: Int,
    padding: PaddingValues,
    offline: Set<String> = emptySet(),
    header: @Composable (List<Song>) -> Unit,
) {
    val songs by source.collectAsStateWithLifecycle()
    val playing by vm.player.state.collectAsStateWithLifecycle()
    val list = songs ?: return Loading()
    if (list.isEmpty()) return EmptyHint(stringResource(emptyText))
    LazyColumn(contentPadding = padding) {
        item { header(list) }
        songItems(list, playing.song?.videoId, vm, offline = offline)
    }
}

fun LazyListScope.songItems(
    songs: List<Song>,
    currentId: String?,
    vm: MainViewModel,
    onRemove: ((Song) -> Unit)? = null,
    offline: Set<String> = emptySet(),
) {
    itemsIndexed(songs, key = { _, s -> s.videoId }) { index, song ->
        SongRow(
            song,
            isCurrent = song.videoId == currentId,
            offline = song.videoId in offline,
            onClick = { vm.playList(songs, index) },
            modifier = Modifier.animateItem(),
            trailing = { SongMenu(song, vm, onRemove?.let { { it(song) } }) },
        )
    }
}

@Composable
fun PlayButtons(onPlay: () -> Unit, onShuffle: () -> Unit, onDownload: (() -> Unit)? = null) {
    // Botones de una sola línea aunque la letra del teléfono sea grande: menos relleno lateral,
    // icono más chico y el texto se recorta con "…" en vez de partirse en dos renglones.
    val pad = PaddingValues(horizontal = 12.dp)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Button(
            onClick = onPlay, modifier = Modifier.weight(1f).height(44.dp),
            contentPadding = pad,
            colors = ButtonDefaults.buttonColors(contentColor = Color.Black),
        ) {
            Icon(Icons.Rounded.PlayArrow, null, Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.play_all), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        }
        FilledTonalButton(onClick = onShuffle, modifier = Modifier.weight(1f).height(44.dp), contentPadding = pad) {
            Icon(Icons.Rounded.Shuffle, null, Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.shuffle), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        }
        if (onDownload != null) {
            FilledTonalIconButton(onClick = onDownload, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Rounded.Download, stringResource(R.string.download_all), Modifier.size(22.dp))
            }
        }
    }
}

@Composable
private fun PlaylistList(vm: MainViewModel, padding: PaddingValues, onOpen: (Long) -> Unit) {
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val account by vm.account.collectAsStateWithLifecycle()
    val loadingItem by vm.loadingItem.collectAsStateWithLifecycle()
    var creating by rememberSaveable { mutableStateOf(false) }
    val list = playlists ?: return Loading()

    LazyColumn(contentPadding = padding) {
        item {
            Row(
                Modifier.fillMaxWidth().clickable { creating = true }.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PlaylistCover(null, null, 56, icon = Icons.Rounded.Add)
                Spacer(Modifier.width(14.dp))
                Text(stringResource(R.string.new_playlist), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
        if (list.isEmpty()) {
            item { EmptyHint(stringResource(R.string.playlists_empty), Modifier.padding(vertical = 16.dp)) }
        }
        items(list, key = { it.id }) { p -> Box(Modifier.animateItem()) { PlaylistRow(p) { onOpen(p.id) } } }
        // Debajo, las de tu cuenta de YouTube Music (o la invitación a conectarla).
        youtubeItems(vm, account, loadingItem)
    }

    if (creating) {
        NameDialog(
            title = stringResource(R.string.new_playlist),
            confirm = stringResource(R.string.create),
            onDismiss = { creating = false },
            onConfirm = { name -> creating = false; vm.createPlaylist(name) },
        )
    }
}

@Composable
private fun PlaylistRow(p: PlaylistSummary, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlaylistCover(p, null, 56)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(p.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                pluralStringResource(R.plurals.song_count, p.songCount, p.songCount),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Detalle de una playlist: portada, reproducir/aleatorio, renombrar, eliminar y sus canciones. */
@Composable
fun PlaylistScreen(vm: MainViewModel, playlistId: Long, bottomInset: Boolean, onBack: () -> Unit) {
    val playlist by remember(playlistId) { vm.playlist(playlistId) }.collectAsStateWithLifecycle(null)
    val songs by remember(playlistId) { vm.playlistSongs(playlistId) }.collectAsStateWithLifecycle(null)
    val playing by vm.player.state.collectAsStateWithLifecycle()
    var menu by remember { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val name = playlist?.name.orEmpty()
    val list = songs.orEmpty()

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) }
            Spacer(Modifier.weight(1f))
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.more_options)) }
                LuuMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    LuuMenuItem(
                        text = { Text(stringResource(R.string.rename)) },
                        leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                        onClick = { menu = false; renaming = true },
                    )
                    LuuMenuItem(
                        text = { Text(stringResource(R.string.delete)) },
                        leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null) },
                        onClick = { menu = false; deleting = true },
                    )
                }
            }
        }

        LazyColumn(contentPadding = PaddingValues(bottom = bottomContentPadding(bottomInset))) {
            item {
                Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    PlaylistCover(null, list.firstOrNull()?.artworkUrl, 180)
                    Spacer(Modifier.height(16.dp))
                    Text(name, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        pluralStringResource(R.plurals.song_count, list.size, list.size),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (list.isNotEmpty()) {
                    PlayButtons(
                        onPlay = { vm.playList(list) }, onShuffle = { vm.playList(list, shuffle = true) },
                        onDownload = { vm.download(list) },
                    )
                }
            }
            if (songs != null && list.isEmpty()) {
                item { EmptyHint(stringResource(R.string.playlist_empty), Modifier.padding(top = 32.dp)) }
            }
            songItems(list, playing.song?.videoId, vm, onRemove = { vm.removeFromPlaylist(playlistId, it) })
        }
    }

    if (renaming) {
        NameDialog(
            title = stringResource(R.string.rename), confirm = stringResource(R.string.save), initial = name,
            onDismiss = { renaming = false },
            onConfirm = { renaming = false; vm.renamePlaylist(playlistId, it) },
        )
    }
    if (deleting) {
        ConfirmDialog(
            stringResource(R.string.delete_playlist_confirm, name), stringResource(R.string.delete),
            onDismiss = { deleting = false },
            onConfirm = { vm.deletePlaylist(playlistId); onBack() },
        )
    }
}

@Composable
fun Loading() = Box(Modifier.fillMaxSize(), Alignment.Center) {
    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
}

@Composable
fun EmptyHint(text: String, modifier: Modifier = Modifier.fillMaxSize()) =
    Box(modifier.fillMaxWidth().padding(32.dp), Alignment.Center) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
