package com.aura.music.ui

import androidx.compose.material3.IconButton

import androidx.compose.material.icons.rounded.Download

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.aura.music.R

/** Pestaña "YouTube" de la biblioteca: invitación a iniciar sesión, o tus Me gusta y playlists. */
@Composable
fun AccountSection(vm: MainViewModel, padding: PaddingValues) {
    val account by vm.account.collectAsStateWithLifecycle()
    val loadingItem by vm.loadingItem.collectAsStateWithLifecycle()

    if (!account.loggedIn) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Rounded.AccountCircle, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.account_signin_title), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.account_signin_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
            Button(onClick = vm::openLogin, colors = ButtonDefaults.buttonColors(contentColor = Color.Black)) {
                Text(stringResource(R.string.account_signin))
            }
            Spacer(Modifier.height(96.dp))
        }
        return
    }

    LazyColumn(contentPadding = padding) {
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                val photo = account.info?.photoUrl
                if (photo != null) {
                    AsyncImage(photo, null, Modifier.size(48.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                } else {
                    Icon(Icons.Rounded.AccountCircle, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(account.info?.name ?: "YouTube Music", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    account.info?.handle?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                }
                TextButton(onClick = vm::logout) { Text(stringResource(R.string.account_logout)) }
            }
        }

        when {
            account.loading && account.liked.isEmpty() && account.playlists.isEmpty() -> item {
                Box(Modifier.fillMaxWidth().padding(48.dp), Alignment.Center) { CircularProgressIndicator() }
            }
            account.error -> item {
                Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.error_generic), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = vm::loadAccount) { Text(stringResource(R.string.retry)) }
                }
            }
            account.liked.isEmpty() && account.playlists.isEmpty() -> item {
                Text(
                    stringResource(R.string.account_empty),
                    Modifier.fillMaxWidth().padding(32.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                )
            }
        }

        if (account.liked.isNotEmpty()) {
            item {
                AccountRow(
                    title = stringResource(R.string.account_liked),
                    subtitle = pluralStringResource(R.plurals.song_count, account.liked.size, account.liked.size),
                    thumbnailUrl = null,
                    icon = true,
                    loading = false,
                    onDownload = { vm.download(account.liked) },
                ) { vm.playList(account.liked) }
            }
        }
        if (account.playlists.isNotEmpty()) {
            item {
                Text(
                    stringResource(R.string.account_playlists),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
                )
            }
            items(account.playlists, key = { it.key }) { p ->
                AccountRow(
                    p.title, p.subtitle, p.thumbnailUrl, icon = false, loading = loadingItem == p.key,
                    onDownload = { vm.downloadCollection(p) },
                ) {
                    vm.openHomeItem(p)
                }
            }
        }
    }
}

@Composable
private fun AccountRow(
    title: String,
    subtitle: String,
    thumbnailUrl: String?,
    icon: Boolean,
    loading: Boolean,
    onDownload: () -> Unit,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (icon) PlaylistCover(null, null, 56, icon = Icons.Rounded.Favorite)
            else PlaylistCover(null, thumbnailUrl, 56)
            if (loading) {
                Box(Modifier.size(56.dp).background(Color.Black.copy(alpha = 0.5f), CircleShape), Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                }
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = onDownload) {
            Icon(Icons.Rounded.Download, stringResource(R.string.download_all), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
