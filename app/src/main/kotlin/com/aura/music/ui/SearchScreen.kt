package com.aura.music.ui

import com.aura.music.data.MusicLink
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.remember
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.rounded.History
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.rounded.OfflinePin
import androidx.compose.foundation.lazy.LazyRow

import androidx.compose.animation.Crossfade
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.aura.music.R
import com.aura.music.data.Song

@Composable
fun SearchScreen(vm: MainViewModel, bottomInset: Boolean) {
    // El texto vive en estado local de Compose: si pasara por un StateFlow asíncrono,
    // al teclear rápido se perderían o duplicarían letras.
    var query by rememberSaveable { mutableStateOf(vm.query.value) }
    val state by vm.search.collectAsStateWithLifecycle()
    val playing by vm.player.state.collectAsStateWithLifecycle()
    val focus = LocalFocusManager.current
    val loadingItem by vm.loadingItem.collectAsStateWithLifecycle()

    val recent by vm.recentSearches.collectAsStateWithLifecycle()
    val suggestions by vm.suggestions.collectAsStateWithLifecycle()
    var focused by remember { mutableStateOf(false) }
    fun search(text: String) { query = text; vm.query.value = text }
    fun submit(text: String) { search(text); vm.submitSearch(); focus.clearFocus() }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Text(
            stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineLarge,
            modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 12.dp),
        )
        TextField(
            value = query,
            onValueChange = {
                // Un enlace pegado se abre directamente.
                if (MusicLink.parse(it) != null) { focus.clearFocus(); search(""); vm.openLink(it) } else search(it)
            },
            placeholder = { Text(stringResource(R.string.search_hint)) },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = {
                if (query.isNotEmpty()) IconButton({ search("") }) { Icon(Icons.Rounded.Close, null) }
            },
            singleLine = true,
            shape = RoundedCornerShape(18.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surface,
                unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { vm.submitSearch(); focus.clearFocus() }),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).onFocusChanged { focused = it.isFocused },
        )
        Spacer(Modifier.height(8.dp))

        if (query.isBlank()) {
            if (recent.isEmpty()) return@Column Hint(stringResource(R.string.empty_state))
            LazyColumn(contentPadding = PaddingValues(bottom = bottomContentPadding(bottomInset))) {
                item(key = "header") {
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.recent_searches), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        TextButton(onClick = vm::clearSearchHistory) { Text(stringResource(R.string.clear)) }
                    }
                }
                items(recent, key = { it }) { q ->
                    QueryRow(q, Icons.Rounded.History, Modifier.animateItem(), onClick = { submit(q) }) {
                        IconButton(onClick = { vm.forgetSearch(q) }) {
                            Icon(Icons.Rounded.Close, stringResource(R.string.forget_search), Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            return@Column
        }
        // Solo mientras se escribe; al elegir o buscar, todo el sitio es para los resultados.
        // Sin animar el alto: al tocar un álbum se movería toda la lista mientras entra su página.
        if (focused && suggestions.isNotEmpty()) {
            Column { suggestions.take(3).forEach { q -> QueryRow(q, Icons.Rounded.Search, onClick = { submit(q) }) } }
        }

        Crossfade(state, label = "search") { s ->
            when (s) {
                SearchState.Idle -> Hint(stringResource(R.string.empty_state))
                SearchState.Loading -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
                SearchState.Error -> Hint(stringResource(R.string.error_generic))
                is SearchState.Results ->
                    if (s.songs.isEmpty() && s.albums.isEmpty() && s.artists.isEmpty()) {
                        Hint(stringResource(R.string.no_results))
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(bottom = bottomContentPadding(bottomInset)),
                        ) {
                            if (s.artists.isNotEmpty()) {
                                item(key = "artists") {
                                    Column {
                                        SearchLabel(stringResource(R.string.search_artists))
                                        ArtistRow(s.artists) { focus.clearFocus(); vm.rememberSearch(); vm.openArtist(it) }
                                    }
                                }
                            }
                            if (s.albums.isNotEmpty()) {
                                item(key = "albums") {
                                    Column {
                                        SearchLabel(stringResource(R.string.search_albums))
                                        LazyRow(
                                            contentPadding = PaddingValues(horizontal = 16.dp),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            items(s.albums, key = { it.key }) { album ->
                                                Card(
                                                    album.title, album.subtitle, album.thumbnailUrl,
                                                    isCurrent = false, isLoading = album.key == loadingItem, size = 140,
                                                    onDownload = { vm.downloadCollection(album) },
                                                ) { focus.clearFocus(); vm.rememberSearch(); vm.openCollection(album) }
                                            }
                                        }
                                    }
                                }
                            }
                            if (s.songs.isNotEmpty()) item(key = "songs") { SearchLabel(stringResource(R.string.search_songs)) }
                            items(s.songs, key = { it.videoId }) { song ->
                                SongRow(
                                    song,
                                    isCurrent = song.videoId == playing.song?.videoId,
                                    onClick = { focus.clearFocus(); vm.rememberSearch(); vm.play(song) },
                                    modifier = Modifier.animateItem(),
                                    trailing = { SongMenu(song, vm) },
                                )
                            }
                        }
                    }
            }
        }
    }
}

/** Una búsqueda que se puede repetir (reciente) o completar (sugerida). */
@Composable
private fun QueryRow(text: String, icon: ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit, trailing: @Composable () -> Unit = {}) = Row(
    modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 48.dp).padding(start = 20.dp, end = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.width(16.dp))
    Text(text, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    trailing()
}

@Composable
private fun SearchLabel(text: String) = Text(
    text,
    style = MaterialTheme.typography.titleMedium,
    modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 8.dp),
)

@Composable
private fun Hint(text: String) = Box(Modifier.fillMaxSize().padding(32.dp), Alignment.Center) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}

@Composable
fun SongRow(
    song: Song,
    isCurrent: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    offline: Boolean = false,
    trailing: @Composable () -> Unit = {},
) {
    Row(
        modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = song.thumbnailUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(56.dp).clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            Text(
                song.title,
                style = MaterialTheme.typography.titleMedium,
                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Marca de "suena sin internet" (descargada o completa en la caché).
                if (offline) {
                    Icon(
                        Icons.Rounded.OfflinePin, stringResource(R.string.available_offline),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(end = 4.dp).size(16.dp),
                    )
                }
                Text(
                    listOfNotNull(song.artist.ifBlank { null }, song.durationText).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (isCurrent) Icon(Icons.Rounded.GraphicEq, null, tint = MaterialTheme.colorScheme.primary)
        trailing()
    }
}
