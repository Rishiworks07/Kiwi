/*
 * Copyright (C) 2026 Kingkor Roy Tirtho and Spotube Contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package org.spotube.spotube.modules.podcast

import kotlinx.serialization.Serializable
import org.spotube.plugin_interfaces.plugin_apis.audio.StreamProtocol
import org.spotube.plugin_interfaces.plugin_apis.metadata.album.MetadataAlbum
import org.spotube.plugin_interfaces.plugin_apis.metadata.album.MetadataAlbumType
import org.spotube.plugin_interfaces.plugin_apis.metadata.artist.MetadataArtist
import org.spotube.plugin_interfaces.plugin_apis.metadata.common.Thumbnail
import org.spotube.plugin_interfaces.plugin_apis.metadata.track.MetadataTrack
import org.spotube.spotube.core.audioplayer.QueueEntry

/** Prefix on `MetadataTrack.id` identifying podcast episodes so scrobbling skips them. */
const val PODCAST_TRACK_ID_PREFIX = "podcast:"

fun isPodcastTrackId(id: String): Boolean = id.startsWith(PODCAST_TRACK_ID_PREFIX)

@Serializable
data class PodcastShow(
    val feedUrl: String,
    val title: String,
    val author: String = "",
    val description: String = "",
    val artworkUrl: String = "",
    val category: String = "",
    val subscribedAtEpochMs: Long = 0L,
)

@Serializable
data class PodcastEpisode(
    val id: String,
    val feedUrl: String,
    val showTitle: String,
    val showAuthor: String,
    val showArtworkUrl: String,
    val title: String,
    val description: String = "",
    val audioUrl: String,
    val publishedAt: String = "",
    val durationMs: Long = 0L,
)

data class PodcastFeed(
    val show: PodcastShow,
    val episodes: List<PodcastEpisode>,
)

fun isSafeHttpUrl(raw: String): Boolean {
    val trimmed = raw.trim()
    val rest = when {
        trimmed.startsWith("https://", ignoreCase = true) -> trimmed.substring(8)
        trimmed.startsWith("http://", ignoreCase = true) -> trimmed.substring(7)
        else -> return false
    }
    val host = rest.substringBefore('/').substringBefore('?').substringBefore('#')
    return host.isNotBlank() && !host.any { it.isWhitespace() }
}

fun PodcastEpisode.toMetadataTrack(): MetadataTrack {
    val artistName = showAuthor.ifBlank { showTitle }
    val thumbnails = showArtworkUrl
        .takeIf(::isSafeHttpUrl)
        ?.let { listOf(Thumbnail(url = it, width = 600, height = 600)) }
        .orEmpty()
    val artist = MetadataArtist.Basic(
        id = "$PODCAST_TRACK_ID_PREFIX$feedUrl",
        name = artistName,
        thumbnails = thumbnails,
        externalUri = feedUrl,
    )
    val album = MetadataAlbum.Detailed(
        releaseDate = publishedAt.ifBlank { null },
        genres = listOf("Podcast"),
        trackCount = 0,
        id = "$PODCAST_TRACK_ID_PREFIX$feedUrl",
        title = showTitle,
        description = null,
        thumbnails = thumbnails,
        albumType = MetadataAlbumType.Collection,
        artists = listOf(artist),
        externalUri = feedUrl,
    )
    return MetadataTrack(
        id = "$PODCAST_TRACK_ID_PREFIX$id",
        title = title,
        durationMs = durationMs,
        trackNumber = null,
        discNumber = null,
        artists = listOf(artist),
        album = album,
        thumbnails = thumbnails,
        explicit = null,
        popularity = null,
        isrcCode = null,
        externalUri = audioUrl,
    )
}

/**
 * Reuses [QueueEntry.StreamingTrack] with the direct RSS enclosure URL populated in `url`, so
 * desktop (libVLC), Android (ExoPlayer), and iOS (MobileVLCKit) stream it directly with full
 * seek/speed/EQ/notification controls and zero changes to plugin contracts or Jam protocol.
 */
fun PodcastEpisode.toQueueEntry(): QueueEntry.StreamingTrack = QueueEntry.StreamingTrack(
    track = toMetadataTrack(),
    url = audioUrl,
    protocol = StreamProtocol.PROGRESSIVE,
)

fun formatPodcastDuration(durationMs: Long): String {
    if (durationMs <= 0L) return ""
    val totalSeconds = durationMs / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return when {
        hours > 0L && minutes > 0L -> "${hours}h ${minutes}m"
        hours > 0L -> "${hours}h"
        minutes > 0L -> "$minutes min"
        else -> "0:${seconds.toString().padStart(2, '0')}"
    }
}
