package com.aura.music.data

import android.os.Bundle
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata

data class Song(
    val videoId: String,
    val title: String,
    val artist: String,
    val thumbnailUrl: String?,
    val durationText: String? = null,
) {
    /** Portada en alta resolución: las URLs de googleusercontent aceptan el tamaño en el sufijo. */
    val artworkUrl: String?
        get() = thumbnailUrl?.replace(Regex("=w\\d+-h\\d+"), "=w720-h720")

    /**
     * La URI es `aura://song/<videoId>`: la URL real de audio se resuelve justo antes de
     * reproducir (ver [com.aura.music.player.PlaybackService]), porque las de YouTube caducan.
     */
    fun toMediaItem(): MediaItem =
        MediaItem.Builder()
            .setMediaId(videoId)
            .setUri("$SCHEME://song/$videoId")
            .setCustomCacheKey(videoId)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(artist)
                    .setArtworkUri(artworkUrl?.toUri())
                    .setExtras(Bundle().apply { putString(KEY_DURATION, durationText) })
                    .build(),
            ).build()

    companion object {
        const val SCHEME = "aura"
        private const val KEY_DURATION = "duration_text"

        fun fromMediaItem(item: MediaItem): Song =
            Song(
                videoId = item.mediaId,
                title = item.mediaMetadata.title?.toString().orEmpty(),
                artist = item.mediaMetadata.artist?.toString().orEmpty(),
                thumbnailUrl = item.mediaMetadata.artworkUri?.toString(),
                durationText = item.mediaMetadata.extras?.getString(KEY_DURATION),
            )
    }
}
