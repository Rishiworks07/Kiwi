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

package org.spotube.spotube.core.newpipe

import com.yushosei.newpipe.extractor.ServiceList.YouTube
import com.yushosei.newpipe.extractor.stream.StreamInfoItem
import com.yushosei.newpipe.extractor.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import io.ktor.http.Url
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import org.spotube.plugin_interfaces.plugin_apis.audio.AudioStream
import org.spotube.plugin_interfaces.plugin_apis.audio.StreamProtocol

/** NewPipe reports durations in seconds (-1 when unknown). */
private fun secondsToMs(seconds: Long): Long = if (seconds > 0) seconds * 1000 else 0

private val iosYoutubeVideoIdRegex = Regex("^[a-zA-Z0-9_-]{11}$")

private fun extractVideoId(rawUrl: String): String? = runCatching {
    val parsed = Url(rawUrl)
    val host = parsed.host.lowercase()
    val segments = parsed.pathSegments.filter { it.isNotBlank() }
    val candidate = when {
        host == "youtu.be" -> segments.firstOrNull()
        host.endsWith("youtube.com") -> parsed.parameters["v"] ?: when (segments.firstOrNull()) {
            "shorts", "live", "embed", "v" -> segments.getOrNull(1)
            else -> null
        }
        else -> null
    }
    candidate?.takeIf { iosYoutubeVideoIdRegex.matches(it) }
}.getOrNull()

actual class NewPipeService {
    actual suspend fun searchVideos(query: String, kind: SearchKind): List<VideoSearchResult> {
        return withContext(Dispatchers.IO) {
            val extractor = YouTube.getSearchExtractor(
                query,
                mutableListOf(
                    when (kind) {
                        SearchKind.SONGS -> YoutubeSearchQueryHandlerFactory.MUSIC_SONGS
                        SearchKind.VIDEOS -> YoutubeSearchQueryHandlerFactory.VIDEOS
                    }),
                ""
            )
            extractor.fetchPage()
            val results = extractor.initialPage

            results.items.mapNotNull { item ->
                if (item is StreamInfoItem) {
                    val videoId = extractVideoId(item.url) ?: return@mapNotNull null
                    VideoSearchResult(
                        title = item.name,
                        url = item.url,
                        uploader = item.uploaderName ?: "Unknown",
                        durationMs = secondsToMs(item.duration),
                        thumbnailUrl = item.thumbnails.firstOrNull()?.url.orEmpty(),
                        id = videoId
                    )
                } else {
                    null
                }
            }
        }
    }

    actual suspend fun getVideoInfo(id: String): VideoInfo {
        return withContext(Dispatchers.IO) {
            val extractor = YouTube.getStreamExtractor("https://www.youtube.com/watch?v=$id")
            extractor.fetchPage()
            val allAudio = extractor.audioStreams()
            val originalOrUntyped = allAudio.filter { stream ->
                val type = stream.audioTrackType?.name
                type == null || type.equals("ORIGINAL", ignoreCase = true)
            }
            val audioCandidates = originalOrUntyped.ifEmpty { allAudio }
            val audioStreams = audioCandidates
                .mapNotNull { stream ->
                    val format = stream.format ?: return@mapNotNull null
                    if (!stream.isUrl() || stream.content.isBlank()) return@mapNotNull null
                    AudioStream.Lossy(
                        url = stream.content,
                        codec = normalizeCodec(stream.codec ?: "unknown"),
                        bitrate = stream.bitrate.coerceAtLeast(0),
                        container = normalizeContainer(format.suffix ?: "unknown")
                    )
                } + buildList {
                val dashUrl = extractor.dashMpdUrl
                if (!dashUrl.isNullOrBlank()) add(
                    AudioStream.Lossy(
                        url = dashUrl,
                        codec = "aac",
                        container = "mp4",
                        bitrate = 128_000,
                        protocol = StreamProtocol.DASH
                    )
                )
                val hlsUrl = extractor.hlsUrl
                if (!hlsUrl.isNullOrBlank()) add(
                    AudioStream.Lossy(
                        url = hlsUrl,
                        codec = "aac",
                        container = "mp4",
                        bitrate = 128_000,
                        protocol = StreamProtocol.HLS
                    )
                )
            }
            val videoStreams = extractor.videoStreams()
                .mapNotNull { stream ->
                    val format = stream.format ?: return@mapNotNull null
                    if (!stream.isUrl() || stream.content.isBlank()) return@mapNotNull null
                    AudioStream.Lossy(
                        url = stream.content,
                        codec = normalizeCodec(stream.codec ?: "unknown"),
                        bitrate = stream.bitrate.coerceAtLeast(0),
                        container = normalizeContainer(format.suffix ?: "unknown")
                    )
                }
            VideoInfo(
                title = extractor.name ?: "Unknown",
                url = extractor.url ?: "https://www.youtube.com/watch?v=$id",
                uploader = extractor.uploaderName,
                durationMs = secondsToMs(extractor.length),
                thumbnailUrl = extractor.thumbnails.firstOrNull()?.url.orEmpty(),
                audioStreams = audioStreams.ifEmpty { videoStreams },
                videoStreams = videoStreams,
                id = id
            )
        }
    }
}