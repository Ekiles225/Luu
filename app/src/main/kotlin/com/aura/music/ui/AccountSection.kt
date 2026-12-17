package com.aura.music.ui

import androidx.compose.material3.IconButton

import androidx.compose.material.icons.rounded.Download

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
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
import coil3.compose.AsyncImage
import com.aura.music.R

/**
 * Parte "YouTube Music" de la pestaña Playlists: invitación a conectar la cuenta, o tu cuenta con
 * Me gusta y tus playlists de YouTube (debajo de las playlists creadas en Luu).
 */
fun LazyListScope.youtubeItems(vm: MainViewModel, account: AccountState, loadingItem: String?) {
    item(key = "yt-header") {
        Text(
            stringResource(R.string.library_youtube_section),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 4.dp),
        )
    }

    if (!account.loggedIn) {
        item(key = "yt-signin") {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.AccountCircle, null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.account_signin_title), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(R.string.account_signin_short),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Button(onClick = vm::openLogin, colors = ButtonDefaults.buttonColors(contentColor = Color.Black)) {
                    Text(stringResource(R.string.account_signin))
                }
            }
        }
        return
    }

    item(key = "yt-account") {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val photo = account.info?.photoUrl
            if (photo != null) {
                AsyncImage(photo, null, Modifier.size(28.dp).clip(CircleShape), contentScale = ContentScale.Crop)
            } else {
                Icon(Icons.Rounded.AccountCircle, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.width(10.dp))
            Text(
                account.info?.name ?: "YouTube Music", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = vm::logout) { Text(stringResource(R.string.account_logout)) }
        }
    }

    when {
        account.loading && account.liked.isEmpty() && account.playlists.isEmpty() -> item(key = "yt-loading") {
            Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) { CircularProgressIndicator() }
        }
        account.error -> item(key = "yt-error") {
            Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(R.string.error_generic), color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = vm::loadAccount) { Text(stringResource(R.string.retry)) }
            }
        }
        account.liked.isEmpty() && account.playlists.isEmpty() -> item(key = "yt-empty") {
            Text(
                stringResource(R.string.account_empty),
                Modifier.fillMaxWidth().padding(24.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            )
        }
    }

    if (account.liked.isNotEmpty()) {
        item(key = "yt-liked") {
            AccountRow(
                title = stringResource(R.string.account_liked),
                subtitle = pluralStringResource(R.plurals.song_count, account.liked.size, account.liked.size),
                thumbnailUrl = null,
                icon = true,
                loading = false,
                onDownload = { vm.download(account.liked) },
            ) { vm.openLiked() }
        }
    }
    items(account.playlists, key = { "yt-" + it.key }) { p ->
        AccountRow(
            p.title, p.subtitle, p.thumbnailUrl, icon = false, loading = loadingItem == p.key,
            onDownload = { vm.downloadCollection(p) },
        ) {
            vm.openCollection(p)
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
